package slaynash.lum.bot.discord.scamshield;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.unions.MessageChannelUnion;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.utils.FileUpload;
import net.gcardone.junidecode.Junidecode;
import slaynash.lum.bot.DBConnectionManagerLum;
import slaynash.lum.bot.discord.CommandManager;
import slaynash.lum.bot.discord.GuildConfiguration;
import slaynash.lum.bot.discord.JDAManager;
import slaynash.lum.bot.discord.ServerChannel;
import slaynash.lum.bot.discord.melonscanner.LogCounter;
import slaynash.lum.bot.discord.scamshield.ScamShield.ScamResults;
import slaynash.lum.bot.discord.utils.CrossServerUtils;
import slaynash.lum.bot.utils.ExceptionUtils;

final class ScamShieldModeration {
    private record ModerationKey(long guildId, long userId) {
    }

    private enum ModerationAction {
        NONE, KICK, BAN
    }

    private final ConcurrentLinkedQueue<HandledServerMessageContext> handledMessages;
    private final ConcurrentHashMap<Instant, ServerChannel> handledTriggers;
    private final ConcurrentHashMap<ModerationKey, Instant> moderationCooldowns = new ConcurrentHashMap<>();

    ScamShieldModeration(ConcurrentLinkedQueue<HandledServerMessageContext> handledMessages,
                        ConcurrentHashMap<Instant, ServerChannel> handledTriggers)
    {
        this.handledMessages = handledMessages;
        this.handledTriggers = handledTriggers;
    }

    boolean handleCrossBan(MessageReceivedEvent event, ScamResults suspiciousResults) {
        System.out.println(CrossServerUtils.getMutualGuilds(event.getAuthor()).stream().map(Guild::getName).collect(Collectors.toList()));
        if (event.getAuthor().getIdLong() == 761335833307119658L) return false; //please don't cross ban my alt account, it is annoying to rejoin after every test

        if (CrossServerUtils.checkIfStaff(event)) {
            System.out.println("Staff member detected: " + event.getAuthor().getId());
            if (event.getGuild().getSelfMember().hasPermission(event.getGuildChannel(), Permission.MESSAGE_MANAGE)) {
                event.getMessage().delete().queue();
            }
            return false; // Do not proceed with cross ban for staff members
        }

        List<Guild> mutualGuilds = new ArrayList<>(CrossServerUtils.getMutualGuilds(event.getAuthor()));
        mutualGuilds.removeIf(g -> {
            if (suspiciousResults.sameauthormessages != null && g == event.getGuild())
                return false;  // Do not remove current guild regardless of cross ban setting
            GuildConfiguration guildconfig = DBConnectionManagerLum.getGuildConfig(g.getIdLong());
            if (guildconfig != null) {
                if (event.getChannelType() == ChannelType.PRIVATE)
                    return !guildconfig.ScamShieldDm();
                else
                    return !guildconfig.ScamShieldCross();
            }
            return true;
        });
        Map<Guild, ModerationAction> affectedGuilds = new LinkedHashMap<>();
        for (Guild guild : mutualGuilds) {
            ModerationAction action = performModeration(event, guild.getIdLong(), suspiciousResults);
            if (action != ModerationAction.NONE)
                affectedGuilds.put(guild, action);
        }
        if (!affectedGuilds.isEmpty()) {
            String id;
            if (event.getChannelType() == ChannelType.PRIVATE) id = "Private";
            else id = event.getGuild().getId();

            LogCounter.addSSCounter(event.getAuthor().getId(), event.getMessage().getContentRaw(), id); // add to status counter

            reportCrossbanToDevs(event, suspiciousResults, affectedGuilds);
        }
        return !affectedGuilds.isEmpty();
    }

    void handleMassPings(MessageReceivedEvent event, ScamResults suspiciousResults) {
        if (CrossServerUtils.checkIfStaff(event))
            return;
        int massPingCount = (int) handledMessages.stream()
            .filter(e -> e.suspiciousResults.massPing)
            .filter(e -> e.messageReceivedEvent.getGuild().getIdLong() == event.getGuild().getIdLong())
            .filter(e -> e.messageReceivedEvent.getAuthor().getIdLong() == event.getAuthor().getIdLong()).count();
        if (massPingCount <= 1 && suspiciousResults.massPing) { // maybe TODO: send log to Admins
            event.getMessage().reply(event.getAuthor().getAsMention() + " Please do not mass ping users or you will be removed from this server!").delay(Duration.ofSeconds(10)).flatMap(Message::delete).queue();
        }
        else if (suspiciousResults.massPing) {
            handleBan(event, event.getGuild().getIdLong(), suspiciousResults);
        }
    }

    boolean handleBan(MessageReceivedEvent event, long guildID, ScamResults suspiciousResults) {
        return performModeration(event, guildID, suspiciousResults) != ModerationAction.NONE;
    }

    private ModerationAction performModeration(MessageReceivedEvent event, long guildID, ScamResults suspiciousResults) {
        ModerationAction action = ModerationAction.NONE;
        ModerationKey key = new ModerationKey(guildID, event.getAuthor().getIdLong());
        if (!beginModeration(key, Instant.now()))
            return action;
        try {
            Guild guild = event.getJDA().getGuildById(guildID);
            if (guild == null) {
                System.out.println("Guild " + guildID + " is no longer available for Scam Shield moderation");
                return action;
            }
            Member member = guild.getMember(event.getAuthor());
            if (member == null) {
                System.out.println(event.getAuthor().getEffectiveName() + " is no longer in " + guild.getName());
                return action;
            }
            String sourceName;
            boolean cross;
            boolean dm = false;
            if (event.getChannelType() == ChannelType.PRIVATE) {
                sourceName = "DMs";
                cross = true;
                dm = true;
            }
            else {
                sourceName = event.getGuild().getName();
                cross = !guild.equals(event.getGuild());
            }
            String usernameWithTag = event.getAuthor().getEffectiveName();
            String userId = event.getAuthor().getAsMention();
            MessageChannelUnion reportChannel = CommandManager.getModReportChannels(guild, "scam");
            System.out.println("Report channel: " + guildID + " " + reportChannel);
            boolean ssBan;
            GuildConfiguration guildconfig = DBConnectionManagerLum.getGuildConfig(guildID);
            if (guildconfig != null) {
                ssBan = guildconfig.ScamShieldBan();
            }
            else {
                ssBan = false;
            }
            System.out.println("Now " + (ssBan ? "Banning " : "Kicking ") + usernameWithTag + " from " + guild.getName());
            EmbedBuilder embedBuilder = new EmbedBuilder()
                .setTimestamp(Instant.now())
                .setFooter("Received " + suspiciousResults.totalSuspicionCount + " naughty points.");
            if (cross)
                embedBuilder.setAuthor("Cross " + (ssBan ? "Ban" : "Kick") + " from " + sourceName, null, "https://cdn.discordapp.com/avatars/275759980752273418/05d2f38ca37928426f7c49b191b8b552.webp");
            else
                embedBuilder.setAuthor(ssBan ? "Ban" : "Kick" + " Report", null, "https://cdn.discordapp.com/avatars/275759980752273418/05d2f38ca37928426f7c49b191b8b552.webp");

            if (suspiciousResults.sameauthormessages != null && !suspiciousResults.sameauthormessages.isEmpty())
                suspiciousResults.sameauthormessages.stream().filter(m -> m.messageReceivedEvent.getGuild().getSelfMember().hasPermission(m.messageReceivedEvent.getChannel().asGuildMessageChannel(), Permission.MESSAGE_MANAGE)).forEach(m -> m.messageReceivedEvent.getMessage().delete().reason("Lum's Scam Shield").queue());

            if (!guild.getSelfMember().canInteract(member)) {
                embedBuilder.setDescription("Unable to " + (ssBan ? "Ban" : "Kick") + " user **" + usernameWithTag + "** (*" + userId + "*) because they are a higher role than my role");
                if (!dm && guild.equals(event.getGuild()) && event.getGuild().getSelfMember().hasPermission(event.getChannel().asGuildMessageChannel(), Permission.MESSAGE_SEND, Permission.MESSAGE_EMBED_LINKS))
                    event.getChannel().asGuildMessageChannel().sendMessageEmbeds(embedBuilder.build()).queue();
                else if (guild.getOwner() != null)
                    guild.getOwner().getUser().openPrivateChannel().flatMap(channel -> channel.sendMessageEmbeds(embedBuilder.build())).queue(null, m -> System.out.println("Failed to open dms with guild owner to send SS is higher role then Mine."));
            }
            else if (ssBan && guild.getSelfMember().hasPermission(Permission.BAN_MEMBERS)
                || guild.getSelfMember().hasPermission(Permission.KICK_MEMBERS))
            {
                ModerationAction requestedAction = ssBan && guild.getSelfMember().hasPermission(Permission.BAN_MEMBERS)
                    ? ModerationAction.BAN : ModerationAction.KICK;
                try {
                    action = executeModeration(member, requestedAction);
                }
                catch (RuntimeException e) {
                    ExceptionUtils.reportException("Failed to " + requestedAction + " member in guild " + guildID, e);
                    embedBuilder.setDescription("Lum failed to " + requestedAction.toString().toLowerCase(Locale.ROOT) + " **" + usernameWithTag + "** (*" + userId + "*). Check the bot logs.");
                }

                if (action != ModerationAction.NONE) {
                    String actionName = action == ModerationAction.BAN ? "Banned" : "Kicked";
                    event.getAuthor().openPrivateChannel().flatMap(channel -> channel.sendMessage("You have been automatically been " + actionName + " from " + guild.getName() +
                        " by Scam Shield. We highly recommend that you change your password immediately.")).queue(null, m -> System.out.println("Failed to open dms with scammer"));
                    if (!dm)
                        handledTriggers.put(Instant.now(), new ServerChannel(guild.getId(), event.getAuthor().getId()));
                    embedBuilder.setAuthor((cross ? "Cross " : "") + (action == ModerationAction.BAN ? "Ban" : "Kick")
                        + (cross ? " from " + sourceName : " Report"), null, "https://cdn.discordapp.com/avatars/275759980752273418/05d2f38ca37928426f7c49b191b8b552.webp");
                    embedBuilder.setDescription("User **" + usernameWithTag + "** (*" + userId + "*) was " + (cross ? "cross " : "") + actionName + " by the Scam Shield");
                }

                if (action == ModerationAction.KICK && guild.getSelfMember().hasPermission(Permission.MESSAGE_MANAGE) && !dm) { // there are no messages in guild if scam came from dm
                    List<Message> messagelist = new ArrayList<>();
                    suspiciousResults.sameauthormessages.forEach(m -> {
                        if (m.messageReceivedEvent.getGuild().getSelfMember().hasPermission(m.messageReceivedEvent.getChannel().asGuildMessageChannel(), Permission.VIEW_CHANNEL, Permission.MESSAGE_MANAGE)) {
                            messagelist.add(m.messageReceivedEvent.getMessage());
                        }
                        else if (!m.messageReceivedEvent.getGuild().getSelfMember().hasPermission(m.messageReceivedEvent.getChannel().asGuildMessageChannel(), Permission.MESSAGE_MANAGE)) {
                            System.out.println("Lum does not have MESSAGE_MANAGE perm in " + m.messageReceivedEvent.getChannel().getName());
                            String temp = "";
                            if (!embedBuilder.getDescriptionBuilder().toString().isBlank())
                                temp = embedBuilder.getDescriptionBuilder() + "\n";
                            embedBuilder.setDescription(temp + "Lum failed to remove messages from **" + usernameWithTag + "** (*" + userId + "*) because I don't have manage message perms for the channel " + m.messageReceivedEvent.getChannel().getName());
                        }
                        else {
                            System.out.println("Lum does not have VIEW_CHANNEL perm in " + m.messageReceivedEvent.getChannel().getName());
                            String temp = "";
                            if (!embedBuilder.getDescriptionBuilder().toString().isBlank())
                                temp = embedBuilder.getDescriptionBuilder() + "\n";
                            embedBuilder.setDescription(temp + "Lum failed to remove messages from **" + usernameWithTag + "** (*" + userId + "*) because I don't have view channel perms.");
                        }
                    });
                    System.out.println("Removing " + messagelist.size() + " messages");
                }
                else if (action == ModerationAction.KICK && !dm) {
                    System.out.println("Lum does not have MESSAGE_MANAGE perm");
                    String temp = "";
                    if (!embedBuilder.getDescriptionBuilder().toString().isBlank())
                        temp = embedBuilder.getDescriptionBuilder() + "\n";
                    embedBuilder.setDescription(temp + "Lum failed to remove messages from **" + usernameWithTag + "** (*" + userId + "*) because I don't have manage message perms.");
                }
            }
            else
                embedBuilder.setDescription("Lum failed to " + (ssBan ? "ban or kick" : "kick") + " **" + usernameWithTag + "** (*" + userId + "*) for scam because I don't have the required permissions.");

            if (reportChannel != null) {
                StringBuilder sb;
                if (dm) {
                    sb = new StringBuilder(usernameWithTag + " " + userId + " DMed me a likely scam\n");
                    sb.append(event.getMessage().getContentRaw());
                    sb.append("\n").append(suspiciousResults.ssFoundTerms);
                }
                else {
                    sb = new StringBuilder(usernameWithTag + " " + userId + " was flagged by Scam Shield in " + sourceName);
                    suspiciousResults.sameauthormessages.forEach(a -> sb
                        .append("\n")
                        .append(Junidecode.unidecode(a.messageReceivedEvent.getMessage().getContentRaw()))
                        .append("\n")
                        .append(a.messageReceivedEvent.getMessage().getAttachments().stream().map(Message.Attachment::getUrl).collect(Collectors.joining("\n")))
                        .append(a.messageReceivedEvent.getMessage().getAttachments().isEmpty() ? "" : "\n")
                        .append(a.suspiciousResults.suspiciousValue)
                        .append(" point")
                        .append(a.suspiciousResults.suspiciousValue > 1 ? "s in " : " in ")
                        .append(a.messageReceivedEvent.getChannel().getName())
                        .append(" for ")
                        .append(a.suspiciousResults.ssFoundTerms)
                        .append("\n"));
                }
                if (guild.getSelfMember().hasPermission(reportChannel.asGuildMessageChannel(), Permission.MESSAGE_EMBED_LINKS))
                    reportChannel.sendMessageEmbeds(embedBuilder.build()).addFiles(FileUpload.fromData(sb.toString().getBytes(), usernameWithTag + ".txt")).queueAfter(4, TimeUnit.SECONDS);
                else if (guild.getSelfMember().hasPermission(reportChannel.asGuildMessageChannel(), Permission.MESSAGE_SEND))
                    reportChannel.sendMessage(embedBuilder.getDescriptionBuilder().toString()).addFiles(FileUpload.fromData(sb.toString().getBytes(), usernameWithTag + ".txt")).queueAfter(4, TimeUnit.SECONDS);
            }
            else if (!dm && event.getGuild() == guild) {
                embedBuilder.getDescriptionBuilder().append("\nTo admins: Use the command `/log` to set the report channel.");
                if (guild.getSelfMember().hasPermission(event.getChannel().asGuildMessageChannel(), Permission.MESSAGE_EMBED_LINKS, Permission.MESSAGE_SEND))
                    event.getChannel().asGuildMessageChannel().sendMessageEmbeds(embedBuilder.build()).queue();
                else if (guild.getSelfMember().hasPermission(event.getChannel().asGuildMessageChannel(), Permission.MESSAGE_SEND))
                    event.getChannel().asGuildMessageChannel().sendMessage(embedBuilder.getDescriptionBuilder().toString()).queue();
            }
        }
        catch (Exception e) {
            ExceptionUtils.reportException("Failed handleBan in SS", e);
        }
        finally {
            moderationCooldowns.replace(key, Instant.MAX, Instant.now().plusSeconds(4));
        }
        return action;
    }

    private boolean beginModeration(ModerationKey key, Instant now) {
        moderationCooldowns.entrySet().removeIf(entry -> !entry.getValue().isAfter(now));
        return moderationCooldowns.putIfAbsent(key, Instant.MAX) == null;
    }

    private ModerationAction executeModeration(Member member, ModerationAction action) {
        if (action == ModerationAction.BAN)
            member.ban(1, TimeUnit.DAYS).reason("Banned by Lum's Scam Shield").complete();
        else if (action == ModerationAction.KICK)
            member.kick().reason("Kicked by Lum's Scam Shield").complete();
        else
            throw new IllegalArgumentException("No moderation action requested");
        return action;
    }

    private void reportCrossbanToDevs(MessageReceivedEvent event, ScamResults suspiciousResults, Map<Guild, ModerationAction> affectedGuilds) {
        String usernameWithTag = event.getAuthor().getEffectiveName();
        String userId = event.getAuthor().getAsMention();
        StringBuilder sb = new StringBuilder(usernameWithTag + " " + userId + " got flagged as scammer");

        EmbedBuilder embedBuilder = new EmbedBuilder()
            .setDescription(usernameWithTag + " " + userId + "\n" + suspiciousResults.ssFoundTerms)
            .setTimestamp(Instant.now())
            .setFooter("Received " + suspiciousResults.totalSuspicionCount + " naughty points.");
        embedBuilder.setAuthor("Shield Report", null, "https://cdn.discordapp.com/avatars/275759980752273418/05d2f38ca37928426f7c49b191b8b552.webp");

        sb.append("\nImpacted guilds:\n");
        affectedGuilds.forEach((guild, action) -> sb.append("\n").append(guild.getName()).append(": ").append(action));

        sb.append("\n\n").append("Messages that got flagged as scammer:");

        if (suspiciousResults.sameauthormessages == null) {
            sb.append("\nDM: ").append(Junidecode.unidecode(event.getMessage().getContentRaw()))
                .append("\n").append(event.getMessage().getAttachments().stream().map(Message.Attachment::getUrl).collect(Collectors.joining("\n")))
                .append("\n").append(suspiciousResults.ssFoundTerms);
        }
        else {
            suspiciousResults.sameauthormessages.forEach(a -> sb
                .append("\n")
                .append(Junidecode.unidecode(a.messageReceivedEvent.getMessage().getContentRaw()))
                .append("\n")
                .append(a.messageReceivedEvent.getMessage().getAttachments().stream().map(Message.Attachment::getUrl).collect(Collectors.joining("\n")))
                .append(a.messageReceivedEvent.getMessage().getAttachments().isEmpty() ? "" : "\n")
                .append(a.suspiciousResults.suspiciousValue)
                .append(" point")
                .append(a.suspiciousResults.suspiciousValue > 1 ? "s in " : " in ")
                .append(a.messageReceivedEvent.getChannel().getName())
                .append(" for ")
                .append(a.suspiciousResults.ssFoundTerms)
                .append("\n"));
        }

        JDAManager.getJDA().getTextChannelById(1536358720118849608L).sendMessageEmbeds(embedBuilder.build()).addFiles(FileUpload.fromData(sb.toString().getBytes(), usernameWithTag + ".txt")).queue();
    }
}
