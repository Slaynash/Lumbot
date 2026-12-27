package slaynash.lum.bot;

import java.awt.Color;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.OnlineStatus;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.events.ExceptionEvent;
import net.dv8tion.jda.api.events.guild.GuildJoinEvent;
import net.dv8tion.jda.api.events.guild.GuildLeaveEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberJoinEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRemoveEvent;
import net.dv8tion.jda.api.events.guild.member.update.GuildMemberUpdateNicknameEvent;
import net.dv8tion.jda.api.events.guild.member.update.GuildMemberUpdatePendingEvent;
import net.dv8tion.jda.api.events.guild.update.GuildUpdateOwnerEvent;
import net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageDeleteEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.events.message.MessageUpdateEvent;
import net.dv8tion.jda.api.events.message.react.MessageReactionAddEvent;
import net.dv8tion.jda.api.events.message.react.MessageReactionRemoveEvent;
import net.dv8tion.jda.api.events.session.ReadyEvent;
import net.dv8tion.jda.api.events.session.SessionRecreateEvent;
import net.dv8tion.jda.api.events.session.SessionResumeEvent;
import net.dv8tion.jda.api.events.user.UserTypingEvent;
import net.dv8tion.jda.api.events.user.update.UserUpdateNameEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.jetbrains.annotations.NotNull;
import slaynash.lum.bot.api.API;
import slaynash.lum.bot.discord.CommandManager;
import slaynash.lum.bot.discord.JDAManager;
import slaynash.lum.bot.discord.Members;
import slaynash.lum.bot.discord.Memes;
import slaynash.lum.bot.discord.MessageLogger;
import slaynash.lum.bot.discord.MessageProxy;
import slaynash.lum.bot.discord.Moderation;
import slaynash.lum.bot.discord.PrivateMessagesHandler;
import slaynash.lum.bot.discord.ReactionListener;
import slaynash.lum.bot.discord.scamshield.ScamShield;
import slaynash.lum.bot.discord.ServerMessagesHandler;
import slaynash.lum.bot.discord.VRCApiVersionScanner;
import slaynash.lum.bot.discord.VerifyPair;
import slaynash.lum.bot.discord.melonscanner.FetchMelonLoaderVersions;
import slaynash.lum.bot.discord.melonscanner.MelonScanner;
import slaynash.lum.bot.discord.slashs.SlashManager;
import slaynash.lum.bot.discord.utils.CrossServerUtils;
import slaynash.lum.bot.log.LogSystem;
import slaynash.lum.bot.steam.Steam;
import slaynash.lum.bot.timers.Anime;
import slaynash.lum.bot.timers.ClearDMs;
import slaynash.lum.bot.timers.Reminders;
import slaynash.lum.bot.timers.TemporaryBans;
import slaynash.lum.bot.utils.ExceptionUtils;
import slaynash.lum.bot.utils.Utils;
import slaynash.lum.bot.uvm.UnityVersionMonitor;


public class Main extends ListenerAdapter {
    private static final List<Thread> schedulerThreads = new CopyOnWriteArrayList<>();
    private static final ThreadFactory schedulerThreadFactory = runnable -> {
        Thread thread = new Thread(runnable, "Scheduler-" + schedulerThreads.size());
        schedulerThreads.add(thread);
        return thread;
    };
    public static final ScheduledExecutorService SCHEDULER = Executors.newScheduledThreadPool(15, schedulerThreadFactory);
    public static boolean isShuttingDown = false;

    static void main(String[] args) throws Exception {
        System.out.println("Starting Lum...");
        // Let the JVM download missing intermediate certificates (AIA), as browsers do
        System.setProperty("com.sun.security.enableAIAcaIssuers", "true");
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> ExceptionUtils.reportException("Exception in thread " + thread.getName() + ":", throwable));
        LogSystem.init();

        SCHEDULER.scheduleAtFixedRate(Main::logSchedulerState, 1, 15, TimeUnit.MINUTES);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            isShuttingDown = true;

            JDA jda = JDAManager.getJDA();
            if (jda != null && JDAManager.isMainBot()) // Lum (blue)
                jda.getTextChannelById(808076226064941086L)
                    .sendMessageEmbeds(Utils.wrapMessageInEmbed("Lum is shutting down", Color.orange))
                    .complete();

            SCHEDULER.shutdownNow();
        }));

        ConfigManager.init();
        Localization.init();

        DBConnectionManagerLum.init();
        DBConnectionManagerShortUrls.init();

        loadVerifychannelList();
        loadReactionsList();
        loadScreeningRolesList();
        loadAPChannels();
        CrossServerUtils.loadGuildCount();

        API.start();

        MelonScanner.init();

        CommandManager.init();
        JDAManager.init(ConfigManager.discordToken);

        System.out.println("Connected to " + JDAManager.getJDA().getGuilds().size() + " Guilds!");

        SlashManager.registerCommands();
        Memes.startup();

        if (JDAManager.isProductionBot()) { // Lum (blue)
            if (ConfigManager.mainBot) {
                JDAManager.getJDA().getPresence().setStatus(OnlineStatus.ONLINE);
                JDAManager.getJDA().getPresence().setActivity(Activity.watching("melons getting loaded"));
                JDAManager.enableEvents();
                UnityVersionMonitor.start();
                VRCApiVersionScanner.init();
                FetchMelonLoaderVersions.start();
                ClearDMs.start();
                Steam.start();
                Reminders.start();
                TemporaryBans.start();
                Anime.start();
            }
            else
                System.out.println("Starting Lum as a backup bot, monitoring main bot...");
        }
        else
            JDAManager.enableEvents();

        if (JDAManager.isProductionBot()) { // Lum (blue)
            Moderation.voiceStartup();
            if (ConfigManager.mainBot) {
                JDAManager.getJDA()
                        .getTextChannelById(808076226064941086L)
                        .sendMessageEmbeds(Utils.wrapMessageInEmbed("Lum restarted successfully!", Color.green))
                        .queue();
            }
        }
        System.out.println("LUM Started!");

        if (!ConfigManager.mainBot) { // If not the main bot, ping the main bot to see if it is online and if not, take over
            SCHEDULER.scheduleAtFixedRate(Main::backupCheckMain, 15, 9, TimeUnit.SECONDS);
        }
    }

    static boolean mainBotOnline = true;
    static boolean lastPoll = true;
    static final OkHttpClient client = new OkHttpClient();
    private static void backupCheckMain() {
        HttpRequest pingCheckRequest = HttpRequest.newBuilder().GET().uri(URI.create(ConfigManager.pingURL)).setHeader("User-Agent", "LUM Bot (https://discord.gg/akFkAG2)").timeout(Duration.ofSeconds(20)).build();
        if (JDAManager.getJDA().getStatus() != JDA.Status.CONNECTED) {
            System.out.println("Not Connected to Discord...");
            return;
        }
        int statusCode;
        try {
            statusCode = Utils.downloadRequest(pingCheckRequest, "PingChecker").statusCode();
        }
        catch (Exception e) {
            statusCode = 0;
        }
        if (statusCode == 200) {
            System.out.println("PingChecker: Ping successful to main bot, everything is fine");
            lastPoll = true;
            if (JDAManager.isEventsEnabled())
                JDAManager.disableEvents();
            if (!mainBotOnline) {
                JDAManager.getJDA().getGuildById(633588473433030666L).getTextChannelById(1184560349039575152L).sendMessage("Backup is shutting down").queue();
                mainBotOnline = true;
            }
        }
        else {
            //check if internet is available
            try {
                URL url = URI.create("http://www.google.com").toURL();
                Request request = new Request.Builder().url(url).build();
                try (Response response = client.newCall(request).execute()) {
                    if (!response.isSuccessful()) throw new IOException("Unexpected code " + response);
                    System.out.println("Internet is available so can not reach main bot");
                }
            }
            catch (Exception e) {
                System.out.println("Internet is not available");
                return;
            }

            if (lastPoll) {
                System.out.println("PingChecker: Ping failed, main bot is not responding");
                lastPoll = false;
                return;
            }

            if (mainBotOnline) {
                System.out.println("PingChecker: Ping failed, starting backup...");
                JDAManager.getJDA().getGuildById(633588473433030666L).getTextChannelById(1184560349039575152L).sendMessage("Backup can't contact Lum and starting up").queue();
                mainBotOnline = false;
            }
            if (!JDAManager.isEventsEnabled())
                JDAManager.enableEvents();
        }
    }

    private static void loadReactionsList() {
        BufferedReader reader;
        try {
            reader = new BufferedReader(new FileReader("storage/rolereactions.txt"));
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.split(" ", 4);
                if (parts.length == 3 && parts[0].matches("^\\d+$") && parts[2].matches("^\\d+$")) {
                    CommandManager.reactionListeners.add(new ReactionListener(parts[0], parts[1], parts[2]));
                }
            }
            reader.close();
        }
        catch (IOException e) {
            ExceptionUtils.reportException("Failed to load RoleReactions", e);
        }
    }

    private static void loadScreeningRolesList() {
        BufferedReader reader;
        try {
            reader = new BufferedReader(new FileReader("storage/rolescreening.txt"));
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.split(" ");
                if (parts.length == 2 && parts[0].matches("^\\d+$") && parts[1].matches("^\\d+$")) {
                    CommandManager.autoScreeningRoles.put(Long.parseLong(parts[0]), Long.parseLong(parts[1]));
                }
                else System.err.println("loadScreeningRolesList is formated badly");
            }
            reader.close();
        }
        catch (IOException e) {
            ExceptionUtils.reportException("Failed to load ScreeningRoles", e);
        }
    }

    private static void loadVerifychannelList() {
        BufferedReader reader;
        try {
            reader = new BufferedReader(new FileReader("storage/verifychannels.txt"));
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.split(" ", 5);
                if (parts.length == 3 && parts[0].matches("^\\d+$") && parts[1].matches("^\\d+$") && parts[2].matches("^\\d+$")) {
                    CommandManager.verifyChannels.put(Long.parseLong(parts[0]), new VerifyPair(parts[1], parts[2]));
                }
            }
            reader.close();
        }
        catch (IOException e) {
            ExceptionUtils.reportException("Failed to load Verify Channels", e);
        }
    }

    private static void loadAPChannels() {
        BufferedReader reader;
        try {
            reader = new BufferedReader(new FileReader("storage/autopublishchannels.txt"));
            String line;
            while ((line = reader.readLine()) != null) {
                CommandManager.apChannels.add(Long.parseLong(line));
            }
            reader.close();
        }
        catch (IOException e) {
            ExceptionUtils.reportException("Failed to load Auto Publish Channels", e);
        }
    }

    @Override
    public void onMessageReceived(MessageReceivedEvent event) {
        if (!event.getAuthor().isBot()) MessageLogger.logMessage(event);
        if (event.isFromType(ChannelType.PRIVATE)) {
            Thread.ofVirtual().start(() -> PrivateMessagesHandler.handle(event));
        }
        else {
            ServerMessagesHandler.handle(event);
        }
    }

    @Override
    public void onMessageUpdate(@NotNull MessageUpdateEvent event) {
        if (event.getAuthor().isBot()) return;
        if (!MessageProxy.edits(event) && !event.isFromType(ChannelType.PRIVATE)) {
            Thread.ofVirtual().start(() -> {
                ScamShield.checkForFishing(event);
                MessageLogger.updateMessage(event);
            });
        }
        else
            MessageLogger.updateMessage(event);
    }

    @Override
    public void onMessageDelete(@NotNull MessageDeleteEvent event) {
        MessageProxy.deletes(event);
        ScamShield.checkDeleted(event);

        MessageLogger.deletedMessage(event);
    }

    @Override
    public void onMessageReactionAdd(@NotNull MessageReactionAddEvent event) {
        // Don't react to self roles
        if (event.getMessageAuthorIdLong() == JDAManager.getJDA().getSelfUser().getIdLong())
            return;

        if (MessageProxy.reactions(event)) return;
        Memes.memeReaction(event);

        // System.out.println("[" + event.getGuild().getName() + "] [#" + event.getChannel().getName() + "] " + event.getUser().getName() + " reacted with " + event.getReactionEmote().getName() + (event.getReactionEmote().isEmote() ? "isEmote id:" + event.getReactionEmote().getId() : "") + (EmojiUtils.containsEmoji(event.getReactionEmote().getName()) ? " is Emoji" : ""));
        for (ReactionListener rl : CommandManager.reactionListeners) {
            if (event.getMessageId().equals(rl.messageId()) && (event.getEmoji().getType() == Emoji.Type.CUSTOM ? event.getEmoji().asCustom().getId().equals(rl.emoteId()) : event.getEmoji().asUnicode().getAsReactionCode().equals(rl.emoteId()))) {
                Role role = event.getGuild().getRoleById(rl.roleId());
                if (role != null) {
                    event.getGuild().addRoleToMember(event.getMember(), role).reason("User clicked role reaction").queue();
                    writeLogMessage(event.getGuild(), "Added role `" + role.getName() + "` to " + event.getUser().getAsMention());
                }
                else
                    writeLogMessage(event.getGuild(), "Role `" + rl.roleId() + "` not found");
                return;
            }
        }
    }

    private static void writeLogMessage(Guild guild, String message) {
        System.out.println("[" + guild.getName() + "] " + message);
        Utils.sendEmbed(Utils.wrapMessageInEmbed(message, Color.gray), CommandManager.getModReportChannels(guild, "role"));
    }

    @Override
    public void onMessageReactionRemove(@NotNull MessageReactionRemoveEvent event) {
        if (MessageProxy.reactions(event)) return;
        for (ReactionListener rl : CommandManager.reactionListeners) {
            if (event.getMessageId().equals(rl.messageId()) && (event.getEmoji().getType() == Emoji.Type.CUSTOM ? event.getEmoji().asCustom().getId().equals(rl.emoteId()) : event.getEmoji().asUnicode().getAsReactionCode().equals(rl.emoteId()))) {
                Role role = event.getGuild().getRoleById(rl.roleId());
                if (role != null && event.getUser() != null) {
                    event.getGuild().removeRoleFromMember(event.getUser(), role).reason("User removed role reaction").queue();
                    writeLogMessage(event.getGuild(), "Removed role `" + role.getName() + "` from " + event.getUser().getAsMention());
                }
                else
                    writeLogMessage(event.getGuild(), "Role `" + rl.roleId() + "` not found");
                return;
            }
        }
    }

    @Override
    public void onGuildMemberUpdatePending(GuildMemberUpdatePendingEvent event) {
        long targetRoleId = CommandManager.autoScreeningRoles.getOrDefault(event.getGuild().getIdLong(), 0L);
        if (targetRoleId > 0L) {
            Role role = event.getGuild().getRoleById(targetRoleId);
            if (role != null && event.getMember() != null)
                event.getGuild().addRoleToMember(event.getMember(), role).reason("User has agreed to Membership Screening requirements").queue(null, e -> { });
        }
    }

    @Override
    public void onGuildVoiceUpdate(@NotNull GuildVoiceUpdateEvent event) {
        try {
            Moderation.voiceEvent(event);
        }
        catch (Exception e) {
            ExceptionUtils.reportException("Exception while handling GuildVoiceUpdate event:", e);
        }
    }

    @Override
    public void onGuildJoin(@NotNull GuildJoinEvent event) {
        Members.loadAllUsers(event.getGuild());
        CrossServerUtils.checkGuildCount(event);
        try {
            String thankyou = "Thank you for using Lum!\nLum has a few features that can be enabled like the Scam Shield.\nIf you would like any of these enabled, use the command `/config` or contact us in Slaynash's Workbench <https://discord.gg/akFkAG2>\nUse the command `" + ConfigManager.discordPrefix + "help` to see the list of commands.";
            if (event.getGuild().getSystemChannel() != null && event.getGuild().getSystemChannel().canTalk()) {
                event.getGuild().getSystemChannel().sendMessage(thankyou).queue(null, m -> System.out.println("Failed to send message in System channel"));
            }
            else {
                event.getGuild().retrieveOwner().queue(owner -> owner.getUser().openPrivateChannel().flatMap(channel -> channel.sendMessage(thankyou)).queue(null, m -> System.out.println("Failed to open dms with guild owner to send thank you")));
            }
        }
        catch (Exception e) {
            ExceptionUtils.reportException("An error has occurred on guild join:", e);
        }
    }

    @Override
    public void onGuildLeave(GuildLeaveEvent event) {
        System.out.println("Left " + event.getGuild().getName() + ", now connected to " + JDAManager.getJDA().getGuilds().size() + " guilds");
    }

    @Override
    public void onSlashCommandInteraction(@NotNull SlashCommandInteractionEvent event) {
        try {
            SlashManager.slashRun(event);
        }
        catch (Exception e) {
            ExceptionUtils.reportException("Exception while handling SlashCommandInteraction event:", e);
        }
    }

    @Override
    public void onButtonInteraction(@NotNull ButtonInteractionEvent event) {
        try {
            SlashManager.buttonClicked(event);
        }
        catch (Exception e) {
            ExceptionUtils.reportException("Exception while handling ButtonInteraction event:", e);
        }
    }

    @Override
    public void onModalInteraction(@NotNull ModalInteractionEvent event) {
        try {
            SlashManager.modalSubmitted(event);
        }
        catch (Exception e) {
            ExceptionUtils.reportException("Exception while handling ModalInteraction event:", e);
        }
    }

    @Override
    public void onReady(@NotNull ReadyEvent event) {
        ExceptionUtils.processExceptionQueue();
    }

    @Override
    public void onSessionRecreate(@NotNull SessionRecreateEvent event) {
        ExceptionUtils.processExceptionQueue();
    }

    @Override
    public void onSessionResume(@NotNull SessionResumeEvent event) {
        ExceptionUtils.processExceptionQueue();
    }

    @Override
    public void onException(@NotNull ExceptionEvent event) {
        try {
            ExceptionUtils.reportException(
                "Exception while handling JDA event:", event.getCause());
        }
        catch (Exception e) {
            System.err.println("[ERROR] Failed to report exception:");
            e.printStackTrace();
        }
    }

    @Override
    public void onGuildMemberJoin(@NotNull GuildMemberJoinEvent event) {
        Members.logMemberJoin(event);
    }

    @Override
    public void onGuildMemberRemove(@NotNull GuildMemberRemoveEvent event) {
        Members.logMemberLeave(event);
    }

    @Override
    public void onGuildMemberUpdateNickname(@NotNull GuildMemberUpdateNicknameEvent event) {
        Members.logUpdateNickname(event);
    }

    @Override
    public void onUserUpdateName(@NotNull UserUpdateNameEvent event) {
        Members.logUsernameChange(event);
    }

    @Override
    public void onGuildUpdateOwner(GuildUpdateOwnerEvent event) {
        if (event.getGuild().getSystemChannel().canTalk()) {
            event.getGuild().getSystemChannel().sendMessage(event.getNewOwner().getEffectiveName() + " is the new owner of " + event.getGuild().getName()).queue();
        }
    }

    @Override
    public void onUserTyping(@NotNull UserTypingEvent event) {
        MessageProxy.proxyTyping(event);
    }

    /**
     * Logs the current state of {@link #SCHEDULER}, including its pool/queue stats
     * and the stack trace of every scheduler worker thread. This helps diagnose
     * scheduled tasks that block a worker thread (e.g. hanging network calls),
     * which can starve the pool and prevent other tasks from running on time.
     */
    private static void logSchedulerState() {
        StringBuilder sb = new StringBuilder();
        sb.append("=== Scheduler state ===\n");
        if (SCHEDULER instanceof ScheduledThreadPoolExecutor pool) {
            sb.append("Pool size: ").append(pool.getPoolSize())
                .append(", Active: ").append(pool.getActiveCount())
                .append(", Queued: ").append(pool.getQueue().size())
                .append(", Completed: ").append(pool.getCompletedTaskCount())
                .append("\n");
        }
        for (Thread thread : schedulerThreads) {
            sb.append("--- ").append(thread.getName()).append(" [").append(thread.getState()).append("] ---\n");
            for (StackTraceElement element : thread.getStackTrace())
                sb.append("\tat ").append(element).append('\n');
        }
        System.out.println(sb);
    }
}
