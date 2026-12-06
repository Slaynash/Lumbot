package slaynash.lum.bot.discord;

import java.awt.Color;
import java.io.InputStream;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;

import com.github.difflib.text.DiffRow;
import com.github.difflib.text.DiffRowGenerator;
import com.google.gson.Gson;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Message.Attachment;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.entities.channel.unions.MessageChannelUnion;
import net.dv8tion.jda.api.events.message.MessageDeleteEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.events.message.MessageUpdateEvent;
import net.dv8tion.jda.api.utils.FileUpload;
import slaynash.lum.bot.DBConnectionManagerLum;
import slaynash.lum.bot.utils.ExceptionUtils;
import slaynash.lum.bot.utils.Utils;

public class MessageLogger {

    public static void logMessage(MessageReceivedEvent event) {
        String messageId = event.getMessage().getId();
        String messageContent = event.getMessage().getContentRaw();
        String author = event.getAuthor().getId();
        String channel = null;
        String guild = null;
        OffsetDateTime timestamp = event.getMessage().getTimeCreated();
        Gson gson = new Gson();
        String attachmentJson = gson.toJson(event.getMessage().getAttachments().stream().map(Attachment::getUrl).toList());
        if (event.isFromGuild()) {
            channel = event.getChannel().getId();
            guild = event.getGuild().getId();
        }

        if (messageContent.isEmpty() && event.getMessage().getAttachments().isEmpty()) {
            // Don't log empty messages
            return;
        }

        // Log the message details in SQL
        try {
            // The message may be redelivered by JDA, or already stored by an edit event, so update the existing row
            String sql = "INSERT INTO Messages (message_id, content, author_id, channel_id, guild_id, timestamp, attachments) VALUES (?, ?, ?, ?, ?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE content = VALUES(content), attachments = VALUES(attachments)";
            DBConnectionManagerLum.sendUpdate(sql, messageId, messageContent, author, channel, guild, timestamp, attachmentJson);
        }
        catch (Exception e) {
            ExceptionUtils.reportException("Failed to log message", e);
        }
    }

    public static void updateMessage(MessageUpdateEvent event) {
        String messageContent = event.getMessage().getContentRaw();
        String messageOldContent = null;
        long messageId = event.getMessage().getIdLong();
        long author = event.getAuthor().getIdLong();
        Long channel = null;
        Long guild = null;
        OffsetDateTime timestamp = event.getMessage().getTimeCreated();
        OffsetDateTime updateTS = event.getMessage().getTimeEdited();
        Gson gson = new Gson();
        String attachmentJson = gson.toJson(event.getMessage().getAttachments().stream().map(Attachment::getUrl).toList());
        if (event.isFromGuild()) {
            channel = event.getChannel().getIdLong();
            guild = event.getGuild().getIdLong();
        }

        if (updateTS == null) {
            // If the message hasn't been edited, no need to update
            return;
        }
        else if (updateTS.isBefore(OffsetDateTime.now().minusHours(1))) {
            // Ignore if edit is older then an hour
            return;
        }
        if (messageContent.isEmpty() && event.getMessage().getAttachments().isEmpty()) {
            // Don't log empty messages
            return;
        }

        try {
            ResultSet rs = DBConnectionManagerLum.sendRequest("SELECT * FROM Messages WHERE message_id = ?", messageId);
            try {
                if (rs.next()) {
                    messageOldContent = rs.getString("content");
                }
                else {
                    // Add the message to the database if it doesn't exist
                    try {
                        String sql = "INSERT INTO Messages (message_id, content, author_id, channel_id, guild_id, timestamp, attachments) VALUES (?, ?, ?, ?, ?, ?, ?)";
                        DBConnectionManagerLum.sendUpdate(sql, messageId, messageContent, author, channel, guild, timestamp, attachmentJson);
                    }
                    catch (Exception e) {
                        ExceptionUtils.reportException("Failed to log message", e);
                    }
                }
            }
            finally {
                DBConnectionManagerLum.closeRequest(rs);
            }

            MessageChannelUnion report = CommandManager.getModReportChannels(guild, "message");
            if (report != null) {
                User user = event.getJDA().getUserById(author);
                if (user == null) {
                    user = event.getJDA().retrieveUserById(author).complete();
                }
                EmbedBuilder embed = new EmbedBuilder();
                embed.setTitle("Message Updated");
                embed.setColor(Color.decode("#337fd5"));
                if (user == null) {
                    embed.setAuthor("<@" + author + ">", null, null);
                    embed.addField("User", "<@" + author + "> | Unknown User", false);
                }
                else {
                    embed.setAuthor(user.getEffectiveName(), null, user.getEffectiveAvatarUrl());
                    embed.addField("User", user.getAsMention() + " | " + user.getEffectiveName(), false);
                }
                if (messageOldContent == null) {
                    embed.addField("Content", "Message content was not cached.", false);
                }
                else if (messageOldContent.equals(messageContent)) {
                    // Likely embed updating, no need to report
                    return;
                }
                else {
                    String diff = getDiff(messageOldContent, messageContent);
                    if (diff.length() > MessageEmbed.DESCRIPTION_MAX_LENGTH) {
                        diff = diff.substring(0, MessageEmbed.DESCRIPTION_MAX_LENGTH - 3) + "...";
                    }
                    embed.setDescription(diff);
                }
                embed.addField("Date Posted", "<t:" + timestamp.toEpochSecond() + ":f>", false);
                embed.addField("Message Link", String.format("https://discord.com/channels/%d/%d/%d", guild, channel, messageId), false);
                embed.setTimestamp(Instant.now());
                if (event.getGuild().getSelfMember().hasPermission((GuildChannel) report, Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND, Permission.MESSAGE_EMBED_LINKS)) {
                    report.sendMessageEmbeds(embed.build()).queue();
                }
            }
        }
        catch (Exception e) {
            ExceptionUtils.reportException("Failed to check if message exists", e);
        }
        finally {
            System.out.println("Updating message: " + messageId + " | " + messageContent);
            // update the message log in SQL
            try {
                String sql = "UPDATE Messages SET content = ?, updateTS = ? WHERE message_id = ?";
                DBConnectionManagerLum.sendUpdate(sql, messageContent, updateTS, messageId);
            }
            catch (Exception e) {
                ExceptionUtils.reportException("Failed to update message", e);
            }
        }
    }

    public static void deletedMessage(MessageDeleteEvent event) {
        // Fetching/refreshing attachment media does blocking HTTP calls (with retries),
        // so this is run off the JDA event thread to avoid blocking all other event processing
        // (e.g. heartbeats, other message handling) if Discord's CDN is slow/unresponsive.
        new Thread(() -> deletedMessageInternal(event), "MessageLogger-deletedMessage").start();
    }

    private static void deletedMessageInternal(MessageDeleteEvent event) {
        String messageId = event.getMessageId();

        ResultSet rs = null;
        try {
            rs = DBConnectionManagerLum.sendRequest("SELECT * FROM Messages WHERE message_id = ?", messageId);
            if (rs.next()) {
                String guild = rs.getString("guild_id");
                if (guild != null) {
                    // Send update to Report channels
                    MessageChannelUnion report = CommandManager.getModReportChannels(Long.parseLong(guild), "message");
                    if (report != null) {
                        if (!event.getGuild().getSelfMember().hasPermission((GuildChannel) report, Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND, Permission.MESSAGE_EMBED_LINKS)) {
                            System.out.println("Missing permissions to send message delete report in guild: " + guild);
                            return;
                        }
                        User user = event.getJDA().getUserById(rs.getString("author_id"));
                        if (user == null) {
                            user = event.getJDA().retrieveUserById(rs.getString("author_id")).complete();
                        }
                        if (user.isBot() || user.isSystem()) return; // Don't log bot or system messages
                        String channelId = rs.getString("channel_id");
                        String content = rs.getString("content");
                        String attachments = rs.getString("attachments");
                        EmbedBuilder embed = new EmbedBuilder();
                        embed.setTitle("Message Deleted");
                        embed.setColor(Color.decode("#ff470f"));
                        embed.setAuthor(user.getEffectiveName(), null, user.getEffectiveAvatarUrl());
                        embed.addField("User", user.getAsMention() + " | " + user.getEffectiveName(), false);
                        if (content == null) {
                            embed.addField("Content", "Message content was not cached.", false);
                        }
                        else if (content.isEmpty() && (attachments == null || attachments.length() <= 2)) {
                            embed.addField("Content", "Message content is Empty.", false);
                        }
                        else if (!content.isEmpty()) {
                            if (content.length() > MessageEmbed.DESCRIPTION_MAX_LENGTH) {
                                content = content.substring(0, MessageEmbed.DESCRIPTION_MAX_LENGTH - 3) + "...";
                            }
                            embed.setDescription(content);
                        }
                        embed.addField("Date Posted", "<t:" + rs.getTimestamp("timestamp").toInstant().getEpochSecond() + ":f>", false);
                        embed.addField("Message Link", String.format("https://discord.com/channels/%s/%s/%s", guild, channelId, messageId), false);
                        embed.setTimestamp(Instant.now());

                        if (attachments != null && attachments.length() > 2) {
                            long maxFileSize = event.getGuild().getBoostTier().getMaxFileSize();
                            List<FileUpload> mediaFiles = new java.util.ArrayList<>();
                            String[] attachmentList = new Gson().fromJson(attachments, String[].class);
                            for (String attachmentUrl : attachmentList) {
                                FileUpload media = fetchMedia(attachmentUrl, maxFileSize);
                                if (media != null) { // cdn is only available for a few seconds after deleted message
                                    mediaFiles.add(media);
                                }
                            }
                            // TODO: may look nicer to send the embed and files separately
                            report.sendMessageEmbeds(embed.build()).setFiles(mediaFiles).queue();
                        }
                        else {
                            report.sendMessageEmbeds(embed.build()).queue();
                        }
                    }
                }
                else {
                    System.out.println("Guild ID is null for message: " + messageId);
                }
            }
            else {
                // TODO: Maybe send log message for unknown message deletion
                System.out.println("Message not found in database: " + messageId);
            }
        }
        catch (Exception e) {
            ExceptionUtils.reportException("Failed to send message delete report", e);
        }
        finally {
            DBConnectionManagerLum.closeRequest(rs);
            // delete the message log in SQL
            try {
                DBConnectionManagerLum.sendUpdate("DELETE FROM Messages WHERE message_id = ?", messageId);
            }
            catch (SQLException e) {
                ExceptionUtils.reportException("Failed to delete message", e);
            }
        }
    }

    private static String getDiff(String oldContent, String newContent) {
        DiffRowGenerator generator = DiffRowGenerator.create()
                .showInlineDiffs(true)
                .inlineDiffByWord(true)
                .mergeOriginalRevised(true)
                .oldTag(f -> "~~")
                .newTag(f -> "**")
                .build();
        List<DiffRow> rows = generator.generateDiffRows(
                        Arrays.asList(oldContent.split("\n")),
                        Arrays.asList(newContent.split("\n")));

        //combine all rows into one string
        StringBuilder sb = new StringBuilder();
        for (DiffRow row : rows) sb.append(row.getOldLine()).append("\n");

        return sb.toString();
    }

    private static FileUpload fetchMedia(String url, long maxSize) {
        int maxRetries = 3;
        long initialBackoffMs = 100;

        for (int attempt = 0; attempt < maxRetries; attempt++) {
            try {
                String refreshedURL = Utils.refreshMediaURL(url);
                InputStream response = Utils.downloadRequestIS(refreshedURL);

                byte[] bytes = response.readAllBytes();
                response.close();

                if (bytes.length > maxSize) {
                    System.err.println("File size exceeds the maximum allowed size of " + maxSize + " bytes. File size: " + bytes.length + " bytes");
                    return null;
                }

                String fileName = Utils.extractFileName(url);
                return FileUpload.fromData(bytes, fileName).asSpoiler();
            }
            catch (Exception e) {
                for (Throwable t = e; t != null; t = t.getCause()) {
                    if (t.getMessage() != null && t.getMessage().contains("status code: 404")) {
                        System.out.println("Media no longer available (404): " + url);
                        return null;
                    }
                }

                boolean isTimeout = false;
                for (Throwable t = e; t != null; t = t.getCause()) {
                    String msg = t.getClass().getSimpleName();
                    if (msg.contains("TimeoutException") || msg.contains("SocketTimeoutException") ||
                        t.getMessage() != null && t.getMessage().contains("timed out"))
                    {
                        isTimeout = true;
                        break;
                    }
                }

                if (isTimeout && attempt < maxRetries - 1) {
                    long backoffMs = initialBackoffMs * (long) Math.pow(2, attempt);
                    System.out.println("Timeout fetching media (attempt " + (attempt + 1) + "/" + maxRetries + "), retrying in " + backoffMs + "ms: " + url);
                    try {
                        Thread.sleep(backoffMs);
                    }
                    catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        ExceptionUtils.reportException("Failed to fetch media for Log", e);
                        return null;
                    }
                    continue;
                }

                if (attempt < maxRetries - 1) {
                    System.out.println("Failed to fetch media (attempt " + (attempt + 1) + "/" + maxRetries + "), retrying: " + url);
                    continue;
                }

                ExceptionUtils.reportException("Failed to fetch media for Log", e);
                return null;
            }
        }

        return null;
    }
}
