package slaynash.lum.bot.discord.scamshield;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Invite;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageDeleteEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.events.message.MessageUpdateEvent;
import net.gcardone.junidecode.Junidecode;
import slaynash.lum.bot.DBConnectionManagerLum;
import slaynash.lum.bot.discord.GuildConfiguration;
import slaynash.lum.bot.discord.ServerChannel;
import slaynash.lum.bot.discord.utils.CrossServerUtils;
import slaynash.lum.bot.utils.Utils;

public class ScamShield {
    public static final String LOG_IDENTIFIER = "ScamShield";
    private static final int instaKick = 7;
    private static final int instaKickDM = 4;

    private static final ConcurrentLinkedQueue<MessageReceivedEvent> allMessages = new ConcurrentLinkedQueue<>();
    private static final ConcurrentLinkedQueue<HandledServerMessageContext> handledMessages = new ConcurrentLinkedQueue<>();
    private static final ConcurrentHashMap<Instant, ServerChannel> handledTriggers = new ConcurrentHashMap<>();
    private static final ScamShieldModeration moderation = new ScamShieldModeration(handledMessages, handledTriggers);

    public static void loadScamImages() {
        ScamShieldImages.loadScamImages();
    }

    public static boolean handlePhotoButton(ButtonInteractionEvent event) {
        return ScamShieldImages.handlePhotoButton(event);
    }

    public static String checkClosestScamImage(BufferedImage image) throws IOException, NoSuchAlgorithmException {
        return ScamShieldImages.checkClosestScamImage(image);
    }

    public static boolean handleBan(MessageReceivedEvent event, long guildID, ScamResults results) {
        return moderation.handleBan(event, guildID, results);
    }

    private static final Map<String, Integer> ssTerms = new HashMap<>() {{ //Keys must be all lowercase and no space, do test term with Junidecode because it can cause some weird results
            put("@everyone", 2);
            put("@here", 2);
            put("money", 1);
            put("loot", 1);
            put("csgo", 1);
            put("cs2", 1);
            put("trade", 1);
            put("knife", 1);
            put("offer", 1);
            put("btc", 1);
            put("bitcoin", 1);
            put("cryptocurrency", 1);
            put("cryptomarket", 2);
            put("$40000", 1);
            put("$100k", 1);
            put("nitro", 1);
            put("1month", 1);
            put("3month", 1);
            put("!!!", 1);
            put("steamgift", 1);
            put("redeemasteam", 1);
            put("giftactivation", 1);
            put("booster", 1);
            put("3dartist", 1);
            put("customavatars", 1);
            put("download", 1);
            put("whatsapp", 2);
            put("telegram", 2);
            put("/tme/", 2); //telegram link
            put("askme(how)", 1);
            put("asking(how)", 1);
            put("100%", 1);
            put("yobro", 1);
            put("joinnow", 1);
            put("invite", 1);
            put("betatest", 2);
            put("underage", 1);
            put("family-world", 3);
            put("hotteen", 1);
            put("onlyfans", 1);
            put("checkmybio", 2);
            put("checkthis", 1);
            put("linkforyou", 1);
            put("joinmyserver", 1);
            put("takeit)", 2);
            put("imagesdscom", 2);
            put("withdrawyourwinnings", 2);
            put("asubscription!", 2);
            put("10%ofyourprofits", 3);
            put("onlyinterestedpeople", 1);
            put("seeifitsthesameforyou", 1);
            put("itisalreadyrunningout", 2);
            put("pleasetryclaimthisquickly", 2);
            put("youhavebeenrandomlyselected", 2);
            put("gameicreatedtoday)", 2);
            put("hereisthegameitselfhttp", 2);
            put("passwordtest", 2);
            put("joinhttps//discordgg/", 2);
            put("direct-linknet/", 2);
            put("screenshareinhd", 2);
            put("friendhasgiftedyou", 2);
            put("standoutinyourfavoritediscord", 2);
            put("standoutinyourfavoritesdiscord", 2);
            put("ifinterestedsendmeadirectmessage", 2);
            put("dmmeif", 1);
            put("$2,500", 1);
            put("withdrawtocrypto", 1);
            put("dontmissyourchances", 1);
            put("cusewin", 3);
            put("launchofmyowncryptocurrencycasino", 3);
        }};
    private static final Map<String, Integer> ssTermsMatches = new HashMap<>() {{
            put(".*invest.*crypto.*", 1);
            put(".*left.*game.*", 2);
            put(".*free.*nitro.*(steam|epic).*", 2);
            put(".*nitro.*free.*(steam|epic).*", 2);
            put("@everyone(Hey,)?(join(((this|my)(friend's)?server)|now))?(https?//)?(discordgg|(discord(app|watchanimeattheoffice)?(com?|media)))(/invite)?/[\\w-_~$&+\\d]+(joinnow)?", 10);
        }};
    private static final Map<String, Integer> ssTermsPlus = new HashMap<>() {{
            put("ru/", 1);
            put("bitly", 2);
            put("cuttly", 2);
            put("hour", 1);
            put("$", 1);
            put("dollar", 1);
        }};
    private static final List<String> badGuildNames = List.of("18+", "+18", "nude", "nsfw", "leak", "celeb", "family", "doll");

    public static ScamResults ssValue(MessageReceivedEvent event) {
        Map<String, Integer> ssFoundTerms = new HashMap<>();
        String msg = event.getMessage().getContentStripped();
        if (event.isFromGuild()) {
            for (Member member : event.getMessage().getMentions().getMembers()) {
                msg = msg.replace("@" + member.getEffectiveName(), "");
            }
        }
        StringBuilder message = new StringBuilder(msg);
        for (MessageEmbed embed : event.getMessage().getEmbeds()) {
            if (embed.getTitle() != null)
                message.append(embed.getTitle());
            if (embed.getUrl() != null)
                message.append(embed.getUrl());
        }

        final String finalMessage = Junidecode.unidecode(message.toString()).toLowerCase().replaceAll("[':,. \n\t\\p{Cf}]", "");

        long crossPost = 0;
        if (!event.isFromType(ChannelType.PRIVATE)) {
            Set<String> nameSet = new HashSet<>(); //used to filter one message per channel
            crossPost = allMessages.stream()
                .filter(m -> m.getAuthor().getIdLong() == event.getAuthor().getIdLong())
                .filter(m -> m.getChannel().getIdLong() != event.getChannel().getIdLong() /* Counts all messages in other channels  */)
                .filter(m ->
                        m.getMessage().getAttachments().isEmpty()
                        && Junidecode.unidecode(m.getMessage().getContentDisplay()).equalsIgnoreCase(Junidecode.unidecode(event.getMessage().getContentDisplay()))
                    ||
                        !event.getMessage().getAttachments().isEmpty()
                        && !m.getMessage().getAttachments().isEmpty()
                        && event.getMessage().getAttachments().getFirst().getFileName().equalsIgnoreCase(m.getMessage().getAttachments().getFirst().getFileName())) //count crossposted files
                .filter(e -> nameSet.add(e.getChannel().getId())) //filter one per channel
                .count();
        }

        if (crossPost > 0) {
            ssFoundTerms.put("Crossposted", 1);
        }

        int spamCount = (int) allMessages.stream()
            .filter(m -> m.getAuthor().getIdLong() == event.getAuthor().getIdLong())
            .filter(m -> m.getChannel().getIdLong() == event.getChannel().getIdLong())
            .filter(m -> Junidecode.unidecode(m.getMessage().getContentDisplay()).equalsIgnoreCase(Junidecode.unidecode(event.getMessage().getContentDisplay())))
            .count();

        if (spamCount > 0) {
            ssFoundTerms.put("Spam", 1);
        }

        if (msg.contains("](")) {
            Pattern p = Pattern.compile("\\[(https?://|)(?<shownDomain>[^]]*?\\.[a-zA-Z]{2,5})(|/.*?)]\\((https?://|)(?<hiddenDomain>.*?\\.\\w{2,5}).*?\\)");
            Matcher m = p.matcher(msg);
            while (m.find()) {
                if (!m.group("shownDomain").equalsIgnoreCase(m.group("hiddenDomain")))
                    ssFoundTerms.put("HiddenEmbed", 4);
            }
        }

        ssFoundTerms.putAll(ssTerms.entrySet().stream().filter(f -> finalMessage.contains(f.getKey())).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
        ssFoundTerms.putAll(ssTermsMatches.entrySet().stream().filter(f -> finalMessage.matches(f.getKey())).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));

        if (ssFoundTerms.values().stream().reduce(0, Integer::sum) > 1) {
            ssFoundTerms.putAll(ssTermsPlus.entrySet().stream().filter(f -> finalMessage.contains(f.getKey())).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
        }
        if (!event.getMessage().getInvites().isEmpty()) {
            ssFoundTerms.put("Invite", 1);
            for (String invcode : event.getMessage().getInvites()) {
                try {
                    Invite inv = Invite.resolve(event.getJDA(), invcode).complete();
                    if (inv.getGuild() == null || inv.getGuild().getName() == null) {
                        System.out.println("Invite guild is null or has no name");
                        continue;
                    }
                    if (isBadGuildName(inv.getGuild().getName())) {
                        ssFoundTerms.put("InviteBadGuild", 2);
                    }
                }
                catch (Exception ignored) { }
            }
        }

        final int domainAge = ScamShieldDomains.domainAgeCheck(event.getMessage().getContentStripped());
        if (domainAge > 0)
            ssFoundTerms.put("domainAge", domainAge);

        for (String url : Utils.extractUrls(message.toString())) {
            if (ScamShieldDomains.isGrabifyRedirect(url))
                ssFoundTerms.put("GrabifyLink", instaKick + 1);
        }
        if (ssFoundTerms.values().stream().reduce(0, Integer::sum) > 1) {
            if (event.getMessage().getInvites().size() > 1)
                ssFoundTerms.put("Discord Invite", 1);
        }

        //check if the message has a known scam photo
        ssFoundTerms.putAll(ScamShieldImages.photoCheck(event));

        int suspiciousValue = ssFoundTerms.values().stream().reduce(0, Integer::sum);

        if (suspiciousValue > 0) {
            System.out.println("Scam Shield points for this message: " + suspiciousValue + (crossPost > 0 ? " Crossposted " : " ") + ssFoundTerms);
            System.out.println("Final message: " + finalMessage);
        }
        boolean massPing = event.getMessage().getMentions().getUsers().size() > 3; //kick mass ping selfbots
        if (!event.getMessage().getMentions().mentionsEveryone() && (event.getMessage().getContentRaw().contains("@everyone") || event.getMessage().getContentRaw().contains("@here"))) {
            massPing = true;
        }

        return new ScamResults(suspiciousValue, ssFoundTerms, massPing, spamCount);
    }

    private static boolean isBadGuildName(String name) {
        String normalized = Junidecode.unidecode(Normalizer.normalize(name, Normalizer.Form.NFKC).replaceAll("\\p{Cf}", ""))
            .toLowerCase(Locale.ROOT);
        return badGuildNames.stream().anyMatch(normalized::contains);
    }

    public static boolean checkForFishing(MessageUpdateEvent event) {
        if (!event.getMessage().isEdited()) return false;
        return checkForFishing(new MessageReceivedEvent(event.getJDA(), event.getResponseNumber(), event.getMessage()));
    }

    public static boolean checkForFishing(MessageReceivedEvent event) {
        if (event.getAuthor().isBot())
            return false;
        if (event.getAuthor().isSystem())
            return false;
        if (event.getMember() == null) {
            System.out.println("Member is null, skipping SS");
            return false;
        }

        long guildID = event.getGuild().getIdLong();
        GuildConfiguration guildconfig = DBConnectionManagerLum.getGuildConfig(guildID);
        if (guildconfig != null && !guildconfig.ScamShield()) {
            return false;
        }
        pruneMessageHistory(Instant.now(), event.getMessageIdLong());
        handledTriggers.entrySet().removeIf(entry -> entry.getKey().until(Instant.now(), ChronoUnit.SECONDS) > 30); //remove all triggers older than 1 minute

        if (handledTriggers.containsValue(new ServerChannel(event.getGuild().getId(), event.getAuthor().getId()))) {
            if (event.getGuild().getSelfMember().hasPermission(event.getGuildChannel(), Permission.VIEW_CHANNEL, Permission.MESSAGE_MANAGE))
                event.getMessage().delete().reason("Lum's Scam Shield: sent by a recently kicked member").queue(null, e -> { });
            return true;
        }

        ScamResults suspiciousResults = ssValue(event);

        allMessages.add(event);
        if (suspiciousResults.suspiciousValue == 0 && !suspiciousResults.massPing)
            return false;

        suspiciousResults.calulatedValue = suspiciousResults.suspiciousValue;
        if (suspiciousResults.calulatedValue <= 3 && suspiciousResults.calulatedValue > 0)
            suspiciousResults.calulatedValue--;
        else if (suspiciousResults.calulatedValue > 3 && suspiciousResults.calulatedValue < instaKick) { //if one message gets instaKick+ then it is an instant kick on first message
            suspiciousResults.calulatedValue = 3;
            if (suspiciousResults.spamCount > 1) {
                event.getMessage().reply(event.getAuthor().getAsMention() + " Do not spam or you will be removed from this server!").delay(Duration.ofSeconds(10)).flatMap(Message::delete).queue();
            }
        }
        handledMessages.add(new HandledServerMessageContext(event, suspiciousResults, guildID)); // saves a copy of message and point, should avoid false-positives, force 2 messages

        suspiciousResults.sameauthormessages = handledMessages.stream()
            .filter(m -> m.messageReceivedEvent.getMember().getIdLong() == event.getMember().getIdLong() && m.guildId == guildID)
            .collect(Collectors.toList());

        suspiciousResults.totalSuspicionCount = suspiciousResults.sameauthormessages.stream().map(m -> m.suspiciousResults.calulatedValue).reduce(0, Integer::sum); //this adds all points that one user collected

        if (suspiciousResults.massPing) {
            moderation.handleMassPings(event, suspiciousResults);
            return true;
        }
        else if (suspiciousResults.totalSuspicionCount > 6) {
            System.out.println("suspiciousResults.sameauthormessages.size: " + suspiciousResults.sameauthormessages.size());
            moderation.handleCrossBan(event, suspiciousResults);
            return true;
        }

        return false;
    }

    private static void pruneMessageHistory(Instant now, long messageId) {
        allMessages.removeIf(m -> messageId == m.getMessageIdLong()
            || !m.getMessage().getTimeCreated().toInstant().isAfter(now.minus(7, ChronoUnit.MINUTES)));
        LocalDateTime handledCutoff = LocalDateTime.ofInstant(now, ZoneOffset.UTC).minusMinutes(4);
        handledMessages.removeIf(m -> !m.creationTime.isAfter(handledCutoff)
            || messageId == m.messageReceivedEvent.getMessageIdLong());
    }

    public static boolean checkForFishingPrivate(MessageReceivedEvent event) {
        String message = event.getMessage().getContentDisplay().toLowerCase();

        if (CrossServerUtils.checkIfStaff(event))
            return false;

        ScamResults suspiciousResults = ssValue(event);
        suspiciousResults.totalSuspicionCount = suspiciousResults.calulatedValue = suspiciousResults.suspiciousValue;
        if (suspiciousResults.suspiciousValue > 0)
            event.getJDA().getTextChannelById(896839871543525417L).sendMessage("DM from " + event.getAuthor().getEffectiveName() + " " + event.getAuthor().getId() + " gotten " + suspiciousResults.suspiciousValue + " sus points\nMutual Servers: "
                + CrossServerUtils.getMutualGuilds(event.getAuthor()).stream().map(Guild::getName).toList() + "\n" + suspiciousResults.ssFoundTerms + "\n\n" + message).queue();
        if (suspiciousResults.suspiciousValue >= instaKickDM)
            return moderation.handleCrossBan(event, suspiciousResults);
        else
            return false;
    }

    public static void checkDeleted(MessageDeleteEvent event) { //doesn't do BulkDelete
        long mID = event.getMessageIdLong();
        handledMessages.forEach(m -> {
            if (m.messageReceivedEvent.getMessage().getIdLong() == mID) {
                m.suspiciousResults.ssFoundTerms.put("Deleted Message", -1);
                m.suspiciousResults.suspiciousValue = m.suspiciousResults.ssFoundTerms.values().stream().reduce(0, Integer::sum);
            }
        });
    }

    public static class ScamResults {
        public ScamResults(int suspiciousValue, Map<String, Integer> ssFoundTerms, boolean massPing, int spamCount) {
            this.ssFoundTerms = ssFoundTerms;
            this.suspiciousValue = suspiciousValue;
            this.massPing = massPing;
            this.spamCount = spamCount;
        }
        public int suspiciousValue;
        public int calulatedValue;
        public int totalSuspicionCount;
        public final Map<String, Integer> ssFoundTerms;
        public final boolean massPing;
        public final int spamCount;
        public List<HandledServerMessageContext> sameauthormessages;
    }
}
