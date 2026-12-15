package slaynash.lum.bot.discord;

import java.awt.Color;
import java.math.BigInteger;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.audit.ActionType;
import net.dv8tion.jda.api.audit.AuditLogEntry;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.IMentionable;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.unions.MessageChannelUnion;
import net.dv8tion.jda.api.events.guild.member.GuildMemberJoinEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRemoveEvent;
import net.dv8tion.jda.api.events.guild.member.update.GuildMemberUpdateNicknameEvent;
import net.dv8tion.jda.api.events.user.update.UserUpdateNameEvent;
import net.dv8tion.jda.api.exceptions.ErrorResponseException;
import net.dv8tion.jda.api.requests.Route;
import net.dv8tion.jda.api.utils.data.DataArray;
import net.dv8tion.jda.api.utils.data.DataObject;
import net.dv8tion.jda.internal.requests.RestActionImpl;
import net.gcardone.junidecode.Junidecode;
import slaynash.lum.bot.DBConnectionManagerLum;
import slaynash.lum.bot.discord.utils.CrossServerUtils;
import slaynash.lum.bot.utils.ExceptionUtils;
import slaynash.lum.bot.utils.Utils;

public class Members {

    private static final Route MEMBER_SEARCH = Route.post("guilds/{guild_id}/members-search");

    public static void logMemberJoin(GuildMemberJoinEvent event) {
        MessageChannelUnion report = CommandManager.getModReportChannels(event.getGuild(), "joins");
        if (report != null) {
            String displayName;
            if (event.getUser().getGlobalName() == null || event.getUser().getName().equals(event.getUser().getGlobalName()))
                displayName = event.getUser().getName();
            else
                displayName = event.getUser().getName() + " (" + event.getUser().getGlobalName() + ")";

            // Check if the user was in guild before
            int rejoinCount = 0;
            long time_left = 0;
            long time_joined = event.getMember().hasTimeJoined() ? event.getMember().getTimeJoined().toEpochSecond() : Instant.now().getEpochSecond();
            try {
                String sql = "SELECT * FROM Users WHERE user_id = ? AND guild_id = ?";
                ResultSet rs = DBConnectionManagerLum.sendRequest(sql, event.getUser().getId(), event.getGuild().getId());
                try {
                    if (rs.next()) {
                        time_left = rs.getLong("time_left");
                        rejoinCount = rs.getInt("rejoin_count") + 1;
                    }
                }
                finally {
                    DBConnectionManagerLum.closeRequest(rs);
                }
            }
            catch (Exception e) {
                ExceptionUtils.reportException("Failed to check if user is rejoining", e);
            }

            EmbedBuilder embed = new EmbedBuilder();
            embed.setTitle("User Join");
            embed.setColor(Color.green);
            embed.addField("User", event.getUser().getAsMention() + "\n" + displayName, false);
            embed.addField("Account created", "<t:" + event.getUser().getTimeCreated().toEpochSecond() + ":f>", false);
            embed.setThumbnail(event.getUser().getEffectiveAvatarUrl());
            embed.setTimestamp(Instant.now());
            String name = Junidecode.unidecode(event.getUser().getName() + event.getUser().getGlobalName()).toLowerCase().replaceAll("[^ a-z]", "");
            if (CrossServerUtils.testSlurs(name) || name.contains("discord") || name.contains("developer") || name.contains("hypesquad") || name.contains("academy recruitments")) {
                embed.addField("", "Sussy Username", false);
            }

            if (rejoinCount > 0) {
                embed.setTitle("User Rejoining");
                embed.setColor(Color.decode("42069"));
                if (time_left > 0) {
                    embed.addField("Last seen", Utils.secToTime(time_joined - time_left) + " ago\n<t:" + time_left + ":f>", false);
                }
                else {
                    embed.addField("Last seen", "Unknown", false);
                }
                embed.addField("Rejoin count", String.valueOf(rejoinCount), false);
            }

            sendJoinWithInvite(event, embed, report);
        }
        // Update user in the database
        try {
            long time_joined = event.getMember().hasTimeJoined() ? event.getMember().getTimeJoined().toEpochSecond() : Instant.now().getEpochSecond();
            String sql = "INSERT INTO Users (user_id, guild_id, time_joined) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE `time_joined`=?, `rejoin_count`=`rejoin_count`+1;";
            DBConnectionManagerLum.sendUpdate(sql, event.getUser().getId(), event.getGuild().getId(), time_joined, time_joined);
        }
        catch (Exception e) {
            ExceptionUtils.reportException("Failed to log user join", e);
        }
    }

    private static void sendJoinWithInvite(GuildMemberJoinEvent event, EmbedBuilder embed, MessageChannelUnion report) {
        try {
            new RestActionImpl<String>(event.getJDA(), MEMBER_SEARCH.compile(event.getGuild().getId()),
                    memberSearchBody(event.getUser().getId()), (response, request) -> response.getString())
                .timeout(15, TimeUnit.SECONDS)
                .queue(response -> {
                    try {
                        String invite = memberInviteInfo(DataObject.fromJson(response), event.getUser().getId());
                        if (invite != null)
                            embed.addField("Invite", invite, false);
                    }
                    catch (RuntimeException e) {
                        ExceptionUtils.reportException("Failed to parse member join source", e);
                    }
                    finally {
                        Utils.sendEmbed(embed.build(), report);
                    }
                }, error -> {
                    Utils.sendEmbed(embed.build(), report);
                    if (error instanceof ErrorResponseException responseError && responseError.getResponse().code == 403)
                        System.out.println("Member join source unavailable in guild " + event.getGuild().getId() + ": missing access or permissions");
                    else
                        ExceptionUtils.reportException("Failed to retrieve member join source", error);
                });
        }
        catch (RuntimeException e) {
            Utils.sendEmbed(embed.build(), report);
            ExceptionUtils.reportException("Failed to start member join source lookup", e);
        }
    }

    static DataObject memberSearchBody(String memberId) {
        return DataObject.empty()
            .put("or_query", DataObject.empty().put("user_id",
                DataObject.empty().put("or_query", DataArray.empty().add(new BigInteger(memberId)))))
            .put("and_query", DataObject.empty())
            .put("limit", 250);
    }

    static String memberInviteInfo(DataObject response, String memberId) {
        DataArray members = response.getArray("members");
        for (int i = 0; i < members.length(); i++) {
            DataObject result = members.getObject(i);
            if (!memberId.equals(result.getObject("member").getObject("user").getString("id")))
                continue;

            List<String> details = new ArrayList<>();
            if (!result.isNull("source_invite_code")) {
                String code = result.getString("source_invite_code");
                if (!code.matches("[A-Za-z0-9_-]{1,100}"))
                    throw new IllegalStateException("Invalid member invite code");
                details.add("Invite code: `" + code + "`");
            }
            if (!result.isNull("inviter_id")) {
                String inviterId = result.getString("inviter_id");
                if (!inviterId.matches("[0-9]{1,20}"))
                    throw new IllegalStateException("Invalid member inviter ID");
                details.add("Created by: <@" + inviterId + ">");
            }
            return details.isEmpty() ? null : String.join("\n", details);
        }
        return null;
    }

    public static void logMemberLeave(GuildMemberRemoveEvent event) {
        MessageChannelUnion report = CommandManager.getModReportChannels(event.getGuild(), "joins");
        if (report != null) {
            long time_joined = 0;
            // get time_joined
            try {
                String sql = "SELECT * FROM Users WHERE user_id = ? AND guild_id = ?";
                ResultSet rs = DBConnectionManagerLum.sendRequest(sql, event.getUser().getId(), event.getGuild().getId());
                try {
                    if (rs.next()) {
                        time_joined = rs.getLong("time_joined");
                    }
                }
                finally {
                    DBConnectionManagerLum.closeRequest(rs);
                }
            }
            catch (Exception e) {
                ExceptionUtils.reportException("Failed to check if user is rejoining", e);
            }

            String displayName;
            if (event.getUser().getGlobalName() == null || event.getUser().getName().equals(event.getUser().getGlobalName()))
                displayName = event.getUser().getName();
            else
                displayName = event.getUser().getName() + " (" + event.getUser().getGlobalName() + ")";

            EmbedBuilder embed = new EmbedBuilder();
            embed.setTitle("User Left");
            embed.setColor(Color.red);
            embed.addField("User", event.getUser().getAsMention() + "\n" + displayName, false);
            Member member = event.getMember();
            if (member != null && !member.getRoles().isEmpty()) {
                embed.addField("Roles", member.getRoles().stream().map(IMentionable::getAsMention).collect(Collectors.joining()), false);
            }
            if (time_joined > 0) {
                embed.addField("Stay duration", Utils.secToTime(Instant.now().getEpochSecond() - time_joined), false);
            }
            embed.setThumbnail(event.getUser().getEffectiveAvatarUrl());
            embed.setTimestamp(Instant.now());
            Utils.sendEmbed(embed.build(), report);
        }
        // Update user from the database
        try {
            String sql = "UPDATE Users SET time_left = ? WHERE user_id = ? AND guild_id = ?";
            DBConnectionManagerLum.sendUpdate(sql, Instant.now().getEpochSecond(), event.getUser().getId(), event.getGuild().getId());
        }
        catch (SQLException e) {
            System.out.println("Failed to update user leave time Guild: " + event.getGuild().getId() + " User: " + event.getUser().getId());
        }
        catch (Exception e) {
            ExceptionUtils.reportException("Failed to log user leave", e);
        }
    }

    public static void logUpdateNickname(GuildMemberUpdateNicknameEvent event) {
        // TODO: Old Nickname is based on cache, save it to the database
        System.out.println("User " + event.getMember().getId() + " changed nickname from " + event.getOldNickname() + " to " + event.getNewNickname());
        MessageChannelUnion report = CommandManager.getModReportChannels(event.getGuild(), "users");
        if (report == null) return;

        EmbedBuilder embed = new EmbedBuilder();
        embed.setTitle("User Nickname Change");
        embed.setColor(Color.yellow);
        embed.addField("User", event.getMember().getAsMention(), false);
        embed.addField("Old Nickname", event.getOldNickname() == null ? "None" : event.getOldNickname(), false);
        embed.addField("New Nickname", event.getNewNickname() == null ? "None" : event.getNewNickname(), false);
        embed.setThumbnail(event.getMember().getEffectiveAvatarUrl());
        embed.setTimestamp(Instant.now());
        if (event.getNewNickname() != null) {
            String name = Junidecode.unidecode(event.getNewNickname()).toLowerCase().replaceAll("[^ a-z]", "");
            if (CrossServerUtils.testSlurs(name) || name.contains("discord") || name.contains("developer") || name.contains("hypesquad") || name.contains("academy recruitments")) {
                embed.addField("", "Sussy Username", false);
            }
        }
        if (event.getGuild().getSelfMember().hasPermission(Permission.VIEW_AUDIT_LOGS)) {
            event.getGuild().retrieveAuditLogs().queue(auditLogs -> {
                AuditLogEntry auditLog = auditLogs.getFirst(); // Get the most recent audit log entry, may not work for larger guilds
                if (auditLog.getType().equals(ActionType.MEMBER_UPDATE) && auditLog.getTargetIdLong() == event.getMember().getIdLong() && auditLog.getUser() != event.getUser()) {
                    embed.addField("Changed by staff", auditLog.getUser().getAsMention(), false);
                }
                Utils.sendEmbed(embed.build(), report);
            });
        }
    }

    public static void logUsernameChange(UserUpdateNameEvent event) {
        List<Guild> mutualGuilds = new ArrayList<>(event.getUser().getMutualGuilds());

        EmbedBuilder embed = new EmbedBuilder();
        embed.setTitle("User Name Change");
        embed.setColor(Color.yellow);
        embed.addField("User", event.getUser().getAsMention(), false);
        embed.addField("Before", event.getOldName(), false);
        embed.addField("After", event.getNewName(), false);
        embed.setThumbnail(event.getUser().getEffectiveAvatarUrl());
        embed.setTimestamp(Instant.now());
        String name = Junidecode.unidecode(event.getUser().getName()).toLowerCase().replaceAll("[^ a-z]", "");
        if (CrossServerUtils.testSlurs(name) || name.contains("discord") || name.contains("developer") || name.contains("hypesquad") || name.contains("academy recruitments")) {
            embed.addField("", "Sussy Username", false);
        }

        for (Guild guild : mutualGuilds) {
            MessageChannelUnion report = CommandManager.getModReportChannels(guild, "users");
            if (report == null) return;
            Utils.sendEmbed(embed.build(), report);
        }
    }

    // load all users when Lum joins a server
    public static void loadAllUsers(Guild guild) {
        guild.loadMembers().onSuccess(members -> {
            for (Member member : members) {
                String sql = "INSERT INTO Users (user_id, guild_id, time_joined) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE `time_joined`=?;";
                String time_joined = member.hasTimeJoined() ? String.valueOf(member.getTimeJoined().toEpochSecond()) : "NULL";
                try {
                    DBConnectionManagerLum.sendUpdate(sql, member.getId(), guild.getId(), time_joined, time_joined);
                }
                catch (Exception e) {
                    ExceptionUtils.reportException("Failed to load all users", e);
                }
            }
        }).onError(error -> ExceptionUtils.reportException("Failed to load all users", error));
    }
}
