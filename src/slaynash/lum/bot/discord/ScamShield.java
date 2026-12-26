package slaynash.lum.bot.discord;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.IDN;
import java.net.MalformedURLException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.text.DecimalFormat;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.AbstractMap.SimpleEntry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.imageio.ImageIO;

import com.google.common.net.InternetDomainName;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Invite;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.unions.MessageChannelUnion;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageDeleteEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.events.message.MessageUpdateEvent;
import net.dv8tion.jda.api.utils.FileUpload;
import net.gcardone.junidecode.Junidecode;
import slaynash.lum.bot.DBConnectionManagerLum;
import slaynash.lum.bot.discord.melonscanner.LogCounter;
import slaynash.lum.bot.discord.utils.CrossServerUtils;
import slaynash.lum.bot.utils.ExceptionUtils;
import slaynash.lum.bot.utils.ImageUtilsPrevious;
import slaynash.lum.bot.utils.Utils;

public class ScamShield {
    public static final String LOG_IDENTIFIER = "ScamShield";
    private static final int instaKick = 7;
    private static final int instaKickDM = 4;

    private static final double SUSPICIOUS_IMAGE_THRESHOLD = 0.3;
    private static final double CONFIRMED_IMAGE_THRESHOLD = 0.75;

    private static final ConcurrentLinkedQueue<MessageReceivedEvent> allMessages = new ConcurrentLinkedQueue<>();
    private static final ConcurrentLinkedQueue<HandledServerMessageContext> handledMessages = new ConcurrentLinkedQueue<>();
    private static final ConcurrentHashMap<Instant, ServerChannel> handledTriggers = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ModerationKey, Instant> moderationCooldowns = new ConcurrentHashMap<>();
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
    private static final List<String> grabifylist = List.of(
            "account.beauty", // Additional domains from https://gist.github.com/JonasLong/82e98e4072ba592f130edc53cdaa386d
            "barefoot.pics",
            "bathtub.pics",
            "bmwforum.co", // pulled from https://gist.github.com/M-rcus/9af3207273bf5d30b28c2e3892f1a412
            "catsnthing.com",
            "catsnthings.fun",
            "cheapcinema.club",
            "clickthis.photo",
            "crabrave.pw",
            "crypto-o.click",
            "cryp-o.online",
            "curiouscat.club",
            "customer.autos",
            "customersupport.click",
            "datasig.io",
            "datauth.io",
            "dateing.club",
            "discörd.com",
            "disçordapp.com",
            "fortnight.space",
            "fortnitechat.site",
            "foot.wiki",
            "freegiftcards.co",
            "gamer.hair",
            "gamer.tattoo",
            "gamergirl.pro",
            "gaming-at-my.best",
            "gamingfun.me",
            "grabify.link",
            "headshot.monster",
            "imagehost.pics",
            "imagehub.fun",
            "imageshare.best",
            "imagestash.pics",
            "imagevault.cloud",
            "imghost.pics",
            "joinmy.site",
            "leancoding.co",
            "location.cyou",
            "locations.quest",
            "lovebird.guru",
            "map-s.online",
            "mapss.icu",
            "massive.boats",
            "massive.mom",
            "minecräft.com",
            "mymap.icu",
            "mymap.quest",
            "mymassive.pics",
            "mymassive.store",
            "mymassive.top",
            "mypic.icu",
            "mypicparade.pics",
            "myprivate.pics",
            "myprivate.yachts",
            "noodshare.pics",
            "otherhalf.life",
            "partpicker.shop",
            "photospace.life",
            "photovault.pics",
            "photovault.store",
            "pichost.pics",
            "picshare.hair",
            "picshare.mom",
            "picshost.pics",
            "picturestash.mom",
            "plz.life",
            "progaming.monster",
            "quickmessage.us",
            "screenshare.host",
            "screenshare.pics",
            "screensnaps.top",
            "screenshot.best",
            "sharevault.cloud",
            "shrekis.life",
            "sportshub.bar",
            "spottyfly.com",
            "stonks.boats",
            "stonks.fun",
            "stopify.co",
            "sugma.mom",
            "särahah.eu",
            "särahah.pl",
            "thisdomainislong.lol",
            "toes.beauty",
            "toldyouso.lol",
            "toldyouso.pics",
            "trulove.guru",
            "xda-developers.us",
            "xtube.chat",
            "yourmy.monster",
            "youshouldclick.us",
            "yoütu.be",
            "yum.mom"
        );

    // must be lowercase
    private static final List<String> badGuildNames = List.of("18+", "+18", "nude", "nsfw", "leak", "celeb", "family", "doll");

    private record ScamImageReference(String name, String hash, int width, int height, byte[] ssimData, byte[] ssimDataOld) {
    }

    private record SimilarityResult(double similarity, String scamImageName) {
    }

    private record ModerationKey(long guildId, long userId) {
    }

    private enum ModerationAction {
        NONE, KICK, BAN
    }

    private record SavedSuspiciousImage(SimilarityResult similarity, Path path) {
    }

    private static final List<ScamImageReference> scamImages = new ArrayList<>();
    private static final Path scamImagesFolder = Paths.get("scamImages/");
    private static final Path suspiciousImagesFolder = Paths.get("suspiciousImages/");
    private static final String PROMOTE_PHOTO_BUTTON = "scam-photo:";
    private static final long SUSPICIOUS_PHOTO_REPORT_CHANNEL = 1536358577868898324L;
    private static final long PHOTO_REPORT_CHANNEL = 1525606939613200545L;
    private static final int MAX_SAVED_SUSPICIOUS_IMAGES = 10_000;
    private static final Map<String, SavedSuspiciousImage> savedSuspiciousImages = new LinkedHashMap<>(16, 0.75f, true);
    private static long nextSuspiciousImageCleanup;

    public static void loadScamImages() {
        synchronized (scamImages) {
            try {
                Files.createDirectories(scamImagesFolder);
                List<Path> imagePaths;
                try (var paths = Files.list(scamImagesFolder)) {
                    imagePaths = paths.toList();
                }
                int scamImagesCount = imagePaths.size();
                if (scamImagesCount == scamImages.size()) return; //no need to reload if the count is the same

                System.out.println("Loading scam images from scamImages/ folder, found " + scamImagesCount + " images");
                List<ScamImageReference> newScamImages = new ArrayList<>();
                synchronized (savedSuspiciousImages) {
                    savedSuspiciousImages.clear();
                }
                for (Path path : imagePaths) {
                    // Load each image file
                    if (Files.isRegularFile(path)) {
                        try {
                            String hash;
                            try (InputStream is = Files.newInputStream(path)) {
                                hash = getISHash(is);
                            }

                            Path imagePath = path;
                            String fileName = path.getFileName().toString();
                            int extensionIndex = fileName.lastIndexOf('.');
                            String extension = extensionIndex > 0 ? fileName.substring(extensionIndex) : "";
                            Path hashPath = path.resolveSibling(hash + extension);
                            if (!fileName.equals(hashPath.getFileName().toString())) {
                                try {
                                    imagePath = Files.move(path, hashPath);
                                }
                                catch (FileAlreadyExistsException e) {
                                    ExceptionUtils.reportException("Failed to rename scam image to " + hashPath + " because it already exists", e);
                                }
                            }

                            newScamImages.add(readScamImage(imagePath, hash));
                        }
                        catch (Exception e) {
                            ExceptionUtils.reportException("Failed to load scam image: " + path, e);
                        }
                    }
                }

                scamImages.clear();
                scamImages.addAll(newScamImages);
            }
            catch (IOException e) {
                ExceptionUtils.reportException("Failed to list scam images in scamImages/ directory", e);
            }
        }
    }

    private static ScamImageReference readScamImage(Path path, String hash) throws IOException {
        try (InputStream is = new BufferedInputStream(Files.newInputStream(path))) {
            BufferedImage img = ImageIO.read(is);
            if (img == null)
                throw new IOException("Unsupported or unreadable image: " + path);
            return new ScamImageReference(path.getFileName().toString(), hash, img.getWidth(), img.getHeight(),
                // ImageUtils.getSSIMData(img), ImageUtilsPrevious.getSSIMData(img));
                null, ImageUtilsPrevious.getSSIMData(img));
        }
    }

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

        final int domainAge = domainAgeCheck(event.getMessage().getContentStripped());
        if (domainAge > 0)
            ssFoundTerms.put("domainAge", domainAge);

        for (String url : Utils.extractUrls(message.toString())) {
            if (isGrabifyRedirect(url))
                ssFoundTerms.put("GrabifyLink", instaKick + 1);
        }
        if (ssFoundTerms.values().stream().reduce(0, Integer::sum) > 1) {
            if (event.getMessage().getInvites().size() > 1)
                ssFoundTerms.put("Discord Invite", 1);
        }

        //check if the message has a known scam photo
        ssFoundTerms.putAll(photoCheck(event));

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
            handleMassPings(event, suspiciousResults);
            return true;
        }
        else if (suspiciousResults.totalSuspicionCount > 6) {
            System.out.println("suspiciousResults.sameauthormessages.size: " + suspiciousResults.sameauthormessages.size());
            handleCrossBan(event, suspiciousResults);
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
            return handleCrossBan(event, suspiciousResults);
        else
            return false;
    }

    private static boolean handleCrossBan(MessageReceivedEvent event, ScamResults suspiciousResults) {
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

    private static void handleMassPings(MessageReceivedEvent event, ScamResults suspiciousResults) {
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

    public static boolean handleBan(MessageReceivedEvent event, long guildID, ScamResults suspiciousResults) {
        return performModeration(event, guildID, suspiciousResults) != ModerationAction.NONE;
    }

    private static ModerationAction performModeration(MessageReceivedEvent event, long guildID, ScamResults suspiciousResults) {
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

    private static boolean beginModeration(ModerationKey key, Instant now) {
        moderationCooldowns.entrySet().removeIf(entry -> !entry.getValue().isAfter(now));
        return moderationCooldowns.putIfAbsent(key, Instant.MAX) == null;
    }

    private static ModerationAction executeModeration(Member member, ModerationAction action) {
        if (action == ModerationAction.BAN)
            member.ban(1, TimeUnit.DAYS).reason("Banned by Lum's Scam Shield").complete();
        else if (action == ModerationAction.KICK)
            member.kick().reason("Kicked by Lum's Scam Shield").complete();
        else
            throw new IllegalArgumentException("No moderation action requested");
        return action;
    }

    private static void reportCrossbanToDevs(MessageReceivedEvent event, ScamResults suspiciousResults, Map<Guild, ModerationAction> affectedGuilds) {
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

    private static int domainAgeCheck(String message) {
        final int age = 14; //in days
        int count = 0;
        try {
            List<String> urls = Utils.extractUrls(message);
            Set<String> checkedDomains = new HashSet<>();

            for (String url : urls) {
                String host;
                try {
                    host = URI.create(url).getHost();
                }
                catch (IllegalArgumentException e) {
                    JDAManager.getJDA().getTextChannelById(927044970278453300L).sendMessage("Malformed URL: " + url).queue();
                    continue;
                }
                if (host == null || !InternetDomainName.isValid(host))
                    continue;
                InternetDomainName internetDomain = InternetDomainName.from(host);
                if (!internetDomain.hasPublicSuffix() || !internetDomain.isUnderPublicSuffix() || !internetDomain.isUnderRegistrySuffix())
                    continue;
                String publicSuffix = internetDomain.publicSuffix().toString();
                if (publicSuffix.length() == 1 || publicSuffix.matches("\\d+"))
                    continue;
                String domainLowerCase = internetDomain.topPrivateDomain().toString().toLowerCase(Locale.ROOT);
                if (!checkedDomains.add(domainLowerCase))
                    continue;
                // Private suffixes can identify hosted sites rather than domains registered with a registry.
                String registeredDomain = internetDomain.topDomainUnderRegistrySuffix().toString().toLowerCase(Locale.ROOT);

                // whitelist entries starting with * match any host containing the rest of the entry
                String hostLowerCase = host.toLowerCase(Locale.ROOT);
                String wildcardMatch = null;
                ResultSet wrs = DBConnectionManagerLum.sendRequest("SELECT `domain` FROM `Domain` WHERE `domain` LIKE '*%' AND `registration` IS NULL");
                try {
                    while (wrs.next()) {
                        String pattern = wrs.getString("domain").substring(1).toLowerCase(Locale.ROOT);
                        if (!pattern.isEmpty() && hostLowerCase.contains(pattern)) {
                            wildcardMatch = wrs.getString("domain");
                            break;
                        }
                    }
                }
                finally {
                    DBConnectionManagerLum.closeRequest(wrs);
                }
                if (wildcardMatch != null) {
                    DBConnectionManagerLum.sendUpdate("UPDATE `Domain` SET `counter` = `counter` + 1 WHERE `domain` = ?", wildcardMatch);
                    continue;
                }

                Timestamp cachedRegistration = null;
                Timestamp lastRdapCheck = null;
                ResultSet rs = DBConnectionManagerLum.sendRequest("SELECT `registration`, `ts` FROM `Domain` WHERE `domain` = ?", domainLowerCase);
                try {
                    if (rs.next()) {
                        cachedRegistration = rs.getTimestamp("registration");
                        lastRdapCheck = rs.getTimestamp("ts");
                    }
                }
                finally {
                    DBConnectionManagerLum.closeRequest(rs);
                }

                if (cachedRegistration == null && lastRdapCheck != null) { // whitelisted domain
                    DBConnectionManagerLum.sendUpdate("UPDATE `Domain` SET `counter` = `counter` + 1 WHERE `domain` = ?", domainLowerCase);
                    continue;
                }

                ZonedDateTime registrationDate;
                boolean cacheIsFresh = cachedRegistration != null && lastRdapCheck != null && lastRdapCheck.toInstant().isAfter(ZonedDateTime.now().minusMonths(1).toInstant());
                if (cacheIsFresh) {
                    registrationDate = cachedRegistration.toInstant().atZone(ZoneId.systemDefault());
                    DBConnectionManagerLum.sendUpdate("UPDATE `Domain` SET `counter` = `counter` + 1 WHERE `domain` = ?", domainLowerCase);
                }
                else {
                    try {
                        registrationDate = getRdapRegistrationDate(registeredDomain);
                    }
                    catch (IOException e) {
                        JDAManager.getJDA().getTextChannelById(927044970278453300L).sendMessageEmbeds(Utils.wrapMessageInEmbed("Failed to check domain age for " + registeredDomain + "\n" + e.getMessage(), Color.RED)).queue();
                        e.printStackTrace();
                        continue;
                    }
                    if (registrationDate == null) {
                        JDAManager.getJDA().getTextChannelById(927044970278453300L).sendMessageEmbeds(Utils.wrapMessageInEmbed("Failed to get registration date for domain: " + domainLowerCase, Color.LIGHT_GRAY)).queue();
                        continue;
                    }

                    DBConnectionManagerLum.sendUpdate(
                        "INSERT INTO `Domain` (`domain`, `registration`, `counter`, `ts`) "
                            + "VALUES (?, ?, 1, CURRENT_TIMESTAMP) "
                            + "ON DUPLICATE KEY UPDATE `registration` = VALUES(`registration`), "
                            + "`counter` = `counter` + 1, `ts` = CURRENT_TIMESTAMP",
                        domainLowerCase,
                        Timestamp.from(registrationDate.toInstant())
                    );
                }

                if (registrationDate.isAfter(ZonedDateTime.now().minusDays(age))) {
                    count++;
                    JDAManager.getJDA().getTextChannelById(927044970278453300L).sendMessageEmbeds(Utils.wrapMessageInEmbed("Young domain found: " + domainLowerCase + "\nRegistered: " + registrationDate.toLocalDate(), Color.ORANGE)).queue();
                }
            }
        }
        catch (Exception e) {
            JDAManager.getJDA().getTextChannelById(927044970278453300L).sendMessageEmbeds(Utils.wrapMessageInEmbed("Failed to check domain age\n" + e.getMessage(), Color.RED)).queue();
            e.printStackTrace();
        }
        return count;
    }

    private static ZonedDateTime getRdapRegistrationDate(String domain) throws IOException {
        IOException rdapFailure;
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) URI.create("https://rdap.org/domain/" + domain).toURL().openConnection();
            connection.setRequestProperty("Accept", "application/rdap+json");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK)
                throw new IOException("RDAP returned HTTP " + responseCode);

            try (InputStream input = connection.getInputStream();
                 InputStreamReader inputReader = new InputStreamReader(input, StandardCharsets.UTF_8))
            {
                JsonObject response = JsonParser.parseReader(inputReader).getAsJsonObject();
                if (response.has("events") && response.get("events").isJsonArray()) {
                    for (JsonElement event : response.getAsJsonArray("events")) {
                        JsonObject eventObject = event.getAsJsonObject();
                        if (eventObject.has("eventAction")
                                && "registration".equalsIgnoreCase(eventObject.get("eventAction").getAsString())
                                && eventObject.has("eventDate"))
                        {
                            return ZonedDateTime.parse(eventObject.get("eventDate").getAsString());
                        }
                    }
                }
            }

            throw new IOException("RDAP response did not include a registration date");
        }
        catch (IOException | JsonParseException | DateTimeParseException e) {
            rdapFailure = e instanceof IOException ioException
                ? ioException
                : new IOException("Failed to parse RDAP response for " + domain, e);
        }
        finally {
            if (connection != null)
                connection.disconnect();
        }

        try {
            return getWhoisRegistrationDate(domain);
        }
        catch (IOException whoisFailure) {
            whoisFailure.addSuppressed(rdapFailure);
            throw whoisFailure;
        }
    }

    private static ZonedDateTime getWhoisRegistrationDate(String domain) throws IOException {
        return getWhoisRegistrationDate(domain, null);
    }

    private static ZonedDateTime getWhoisRegistrationDate(String domain, String referral) throws IOException {
        Process p = (referral == null
            ? new ProcessBuilder("whois", domain)
            : new ProcessBuilder("whois", "-h", referral.split(":")[0], "-p", referral.contains(":") ? referral.split(":")[1] : "4321", domain)).start();
        StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null)
                output.append(line).append("\n");
        }
        String whois = output.toString().replace("+0000", "Z");
        if (whois.startsWith("No match for domain")) {
            System.err.println("No match for domain: " + domain);
            System.err.println("Whois output: " + whois);
            return null;
        }
        whois = whois.replaceFirst("(?m)Last update of WHOIS.*$", ""); //for no matches eg. twitch.tv

        ArrayList<ZonedDateTime> list = new ArrayList<>();
        Matcher matcher1 = Pattern.compile(" [\\d-]+T[\\d-:.]+(Z|\\+[\\d:]+)").matcher(whois);
        while (matcher1.find())
            list.add(ZonedDateTime.parse(matcher1.group().strip(), DateTimeFormatter.ISO_DATE_TIME));

        Matcher matcher2 = Pattern.compile(" \\d{4}-?\\d{2}-?\\d{2} \\d{2}:\\d{2}:\\d{2}").matcher(whois);
        while (matcher2.find()) {
            DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyyMMdd HH:mm:ss").withZone(ZoneId.systemDefault()); //example is chng.it and pimaker.at
            list.add(ZonedDateTime.parse(matcher2.group().strip().replace("-", ""), f));
        }

        Matcher matcher3 = Pattern.compile("\\b\\d{2}/\\d{2}/\\d{4} \\d{2}:\\d{2}:\\d{2}\\b").matcher(whois);
        while (matcher3.find()) {
            DateTimeFormatter f = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"); //example is amplify.pt
            list.add(LocalDateTime.parse(matcher3.group(), f).atZone(ZoneId.systemDefault()));
        }

        Matcher matcher4 = Pattern.compile("\\b\\d{4}/\\d{2}/\\d{2}\\b").matcher(whois);
        while (matcher4.find()) {
            DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyy/MM/dd"); //example is mi-journey.jp
            list.add(LocalDate.parse(matcher4.group(), f).atStartOfDay(ZoneId.systemDefault()));
        }

        Matcher matcher5 = Pattern.compile(" \\d{2}-[\\da-zA-Z]{3}-\\d{4}").matcher(whois.replace(".", "-"));
        while (matcher5.find()) {
            DateTimeFormatter f = DateTimeFormatter.ofPattern("dd-MMM-yyyy"); //example is uillinois.edu
            list.add(LocalDate.parse(matcher5.group().strip(), f).atStartOfDay(ZoneId.systemDefault()));
        }

        Matcher matcher6 = Pattern.compile("\\b\\d{4}-\\d{2}-\\d{2}\\b").matcher(whois);
        while (matcher6.find())
            list.add(LocalDate.parse(matcher6.group()).atStartOfDay(ZoneId.systemDefault()));

        Matcher matcher7 = Pattern.compile("\\b(\\d{1,2})(?:st|nd|rd|th) ([A-Za-z]+) (\\d{4}) at (\\d{2}:\\d{2}:\\d{2})(?:\\.\\d+)?").matcher(whois);
        while (matcher7.find()) {
            DateTimeFormatter f = DateTimeFormatter.ofPattern("d MMMM yyyy HH:mm:ss", Locale.ENGLISH); //example is allstar.gg
            try {
                list.add(LocalDateTime.parse(matcher7.group(1) + " " + matcher7.group(2) + " " + matcher7.group(3) + " " + matcher7.group(4), f).atZone(ZoneId.systemDefault()));
            }
            catch (DateTimeParseException ignored) {
                // not a date
            }
        }

        Matcher matcher8 = Pattern.compile("\\b\\d{2}\\.\\d{2}\\.\\d{4} \\d{2}:\\d{2}:\\d{2}\\b").matcher(whois);
        while (matcher8.find()) {
            DateTimeFormatter f = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"); //example is nullpt.rs
            list.add(LocalDateTime.parse(matcher8.group(), f).atZone(ZoneId.systemDefault()));
        }

        Matcher matcher9 = Pattern.compile("(?<![\\d-])(\\d{2}-\\d{2}-\\d{4})(?![\\d-])").matcher(whois);
        while (matcher9.find()) {
            DateTimeFormatter f = DateTimeFormatter.ofPattern("dd-MM-yyyy"); //example is hkeaa.edu.hk
            list.add(LocalDate.parse(matcher9.group(1), f).atStartOfDay(ZoneId.systemDefault()));
        }

        if (list.isEmpty() && referral == null) {
            Matcher ref = Pattern.compile("ReferralServer:\\s*r?whois://([\\w.-]+(?::\\d+)?)").matcher(whois);
            if (ref.find())
                return getWhoisRegistrationDate(domain, ref.group(1));
        }

        if (list.isEmpty())
            throw new IOException("Can not find any dates\n" + whois);
        return Collections.min(list);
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

    private static boolean isGrabifyRedirect(String url) {
        Set<String> visited = new HashSet<>();
        int redirects = 0;
        while (url != null && visited.add(url)) {
            if (isGrabifyHost(url))
                return true;
            if (redirects++ >= 10) {
                System.out.println("Stopped following a URL after 10 redirects");
                return false;
            }
            url = getRedirect(url);
        }
        if (url != null)
            System.out.println("Stopped following a cyclic redirect");
        return false;
    }

    private static boolean isGrabifyHost(String url) {
        try {
            URI uri = URI.create(url);
            if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme()))
                return false;
            String host = IDN.toUnicode(IDN.toASCII(uri.toURL().getHost(), IDN.USE_STD3_ASCII_RULES)).toLowerCase(Locale.ROOT);
            if (host.endsWith("."))
                host = host.substring(0, host.length() - 1);
            String normalizedHost = host;
            return grabifylist.stream().anyMatch(domain -> normalizedHost.equals(domain) || normalizedHost.endsWith("." + domain));
        }
        catch (IllegalArgumentException | MalformedURLException e) {
            System.out.println("Invalid URL in Grabify check: " + url);
            return false;
        }
    }

    private static String getRedirect(String url) {
        HttpURLConnection con = null;
        try {
            URI uri = URI.create(url);
            if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme()))
                return null;
            con = (HttpURLConnection) uri.toURL().openConnection();
            con.setInstanceFollowRedirects(false);
            con.setConnectTimeout(5000);
            con.setReadTimeout(5000);
            String location = con.getHeaderField("Location");
            return location == null ? null : uri.resolve(location).toString();
        }
        catch (Exception e) {
            return null;
        }
        finally {
            if (con != null)
                con.disconnect();
        }
    }

    private static final long MAX_SCAN_IMAGE_PIXELS = 25_000_000L;
    private static final DecimalFormat df = new DecimalFormat("#.##");
    private static Map<String, Integer> photoCheck(MessageReceivedEvent event) {
        event.getMessage().getAttachments().stream().filter(Message.Attachment::isImage).findFirst().ifPresent(a -> loadScamImages());
        return event.getMessage().getAttachments().stream().parallel()
            .map(attachment -> scanPhoto(attachment, event))
            .filter(Objects::nonNull)
            .collect(Collectors.toMap(SimpleEntry::getKey, SimpleEntry::getValue, Integer::max));
    }

    private static SimpleEntry<String, Integer> scanPhoto(Message.Attachment attachment, MessageReceivedEvent event) {
        if (!attachment.isImage())
            return null;
        if ((long) attachment.getWidth() * attachment.getHeight() > MAX_SCAN_IMAGE_PIXELS) {
            // Decoding and converting huge images exhausts the heap
            System.out.println("Skipping oversized image: " + attachment.getUrl() + " (" + attachment.getWidth() + "x" + attachment.getHeight() + ")");
            return null;
        }
        String hash;
        SimpleEntry<String, Integer> result = null;
        SimilarityResult similarityResultOld = new SimilarityResult(0.0, "none");
        SimilarityResult similarityResult = new SimilarityResult(0.0, "none");
        boolean failedToReadImage = false;
        double elapsedTimeOld = 0, elapsedTime = 0, blackCompare = 0;
        try (InputStream imgIS = downloadWithRetry(attachment)) {
            if (imgIS == null)
                return null;
            imgIS.mark(Integer.MAX_VALUE); // Mark the current position in the stream
            hash = getISHash(imgIS);

            // Directly returns if already flagged
            SavedSuspiciousImage savedSuspiciousImage;
            synchronized (savedSuspiciousImages) {
                savedSuspiciousImage = getSavedSuspiciousImage(hash);
            }
            if (savedSuspiciousImage != null) {
                if (savedSuspiciousImage.similarity.similarity >= CONFIRMED_IMAGE_THRESHOLD)
                    return new SimpleEntry<>("[ScamImage " + savedSuspiciousImage.similarity.scamImageName + "]", 3);
            }

            imgIS.reset(); // Reset the stream to the marked position
            BufferedImage attachmentImage;
            try {
                attachmentImage = ImageIO.read(imgIS);
            }
            catch (javax.imageio.IIOException e) {
                // Corrupt or truncated image data sent by a user, nothing we can scan
                System.out.println("Corrupt image in attachment: " + attachment.getUrl() + " (" + e.getMessage() + ")");
                return null;
            }
            if (attachmentImage == null) {
                System.out.println("Failed to read image from attachment: " + attachment.getUrl());
                System.out.println("Image format may be unsupported or file may be corrupted. Hash: " + hash);
                failedToReadImage = true;
                try {
                    //save to disk for manual review
                    File outputfile = new File("failed_to_read_images/" + hash.substring(0, 8) + "_" + attachment.getFileName());
                    outputfile.getParentFile().mkdirs(); // Create directories if they don't exist
                    imgIS.reset();
                    Files.copy(imgIS, outputfile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    System.out.println("Saved unreadable image to disk for manual review: " + outputfile.getAbsolutePath());
                }
                catch (Exception saveEx) {
                    System.out.println("Failed to save unreadable image to disk: " + saveEx.getMessage());
                    // Don't report this as an exception - it's not critical to the bot's operation
                }
                return null;
            }
            else {
                // Check for similarity against all known images and keep the one with the highest similarity score
                ImageUtilsPrevious.PreparedComparison comparisonImage = ImageUtilsPrevious.prepareComparison(attachmentImage);
                boolean knownScamImage;
                synchronized (scamImages) {
                    double startTime = System.nanoTime();
                    similarityResultOld = findClosestScamImage(comparisonImage, scamImages);
                    elapsedTimeOld = (System.nanoTime() - startTime) / 1_000_000.0; // Convert to milliseconds
                    knownScamImage = scamImages.stream().anyMatch(image -> image.hash.equals(hash));

                    // startTime = System.nanoTime();
                    // similarityResult = scamImages.stream().parallel()
                    //         .map(scamImage -> new SimilarityResult(ImageUtils.ssimCompare(scamImage.ssimData, scamImage.width, scamImage.height, attachmentImage), scamImage.name))
                    //         .max(Comparator.comparingDouble(value -> value.similarity))
                    //         .orElse(new SimilarityResult(0.0, "none"));
                    // elapsedTime = (System.nanoTime() - startTime) / 1_000_000.0; // Convert to milliseconds
                }

                //compare with all black image
                byte[] blackImageData = new byte[attachmentImage.getWidth() * attachmentImage.getHeight()];
                blackCompare = comparisonImage.ssimCompare(blackImageData, attachmentImage.getWidth(), attachmentImage.getHeight());

                if (isConfirmedImage(similarityResultOld, blackCompare))
                    result = new SimpleEntry<>("[ScamImage " + similarityResultOld.scamImageName + "]", 3);

                boolean imageAvailable = knownScamImage;
                try {
                    synchronized (savedSuspiciousImages) {
                        SavedSuspiciousImage cachedImage = getSavedSuspiciousImage(hash);
                        if (cachedImage != null)
                            imageAvailable = true;
                        else if (similarityResultOld.similarity < 0.85) {
                            long now = System.currentTimeMillis();
                            if (now >= nextSuspiciousImageCleanup) {
                                cleanSuspiciousImages();
                                nextSuspiciousImageCleanup = now + TimeUnit.HOURS.toMillis(1);
                            }
                            Files.createDirectories(suspiciousImagesFolder);
                            Path outputfile = suspiciousImagesFolder.resolve(suspiciousImageFileName(df.format(similarityResultOld.similarity), hash, attachment.getFileName()));
                            imgIS.reset();
                            Files.copy(imgIS, outputfile, StandardCopyOption.REPLACE_EXISTING);
                            SimilarityResult cachedResult = result == null ? new SimilarityResult(0.0, "none") : similarityResultOld;
                            cacheSuspiciousImage(hash, new SavedSuspiciousImage(cachedResult, outputfile));
                            imageAvailable = true;
                        }
                    }
                }
                catch (IOException e) {
                    ExceptionUtils.reportException("Failed to save suspicious image with hash " + hash, e);
                }
                reportPhoto(attachment, hash, similarityResult, similarityResultOld, failedToReadImage, blackCompare, elapsedTimeOld, elapsedTime, event, imageAvailable);
            }
        }
        catch (OutOfMemoryError e) {
            System.out.println("Out of memory scanning image: " + attachment.getUrl());
            return null;
        }
        catch (Exception e) {
            if (e.getMessage() != null && e.getMessage().contains("404"))
                return null; //ignore 404 errors, they are usually temporary
            for (Throwable t = e; t != null; t = t.getCause()) {
                if (t instanceof okhttp3.internal.http2.StreamResetException || t instanceof java.net.SocketTimeoutException) {
                    // Discord CDN reset the stream mid-download; transient, nothing to scan
                    System.out.println("Attachment download interrupted for photoCheck: " + attachment.getUrl() + " (" + t.getMessage() + ")");
                    return null;
                }
            }
            ExceptionUtils.reportException("Failed photoCheck in SS", e);
        }
        return result;
    }

    private static String suspiciousImageFileName(String similarity, String hash, String attachmentName) {
        String safeName = attachmentName.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        int extensionIndex = safeName.lastIndexOf('.');
        String extension = extensionIndex > 0 ? safeName.substring(extensionIndex) : "";
        if (extension.getBytes(StandardCharsets.UTF_8).length > 20)
            extension = "";
        String baseName = extension.isEmpty() ? safeName : safeName.substring(0, extensionIndex);
        int remainingBytes = 150 - extension.getBytes(StandardCharsets.UTF_8).length;
        StringBuilder truncatedName = new StringBuilder();
        for (int i = 0; i < baseName.length();) {
            int codePoint = baseName.codePointAt(i);
            String character = new String(Character.toChars(codePoint));
            int bytes = character.getBytes(StandardCharsets.UTF_8).length;
            if (bytes > remainingBytes)
                break;
            truncatedName.append(character);
            remainingBytes -= bytes;
            i += Character.charCount(codePoint);
        }
        return similarity + "_" + hash + "_" + truncatedName + extension;
    }

    private static SavedSuspiciousImage getSavedSuspiciousImage(String hash) {
        SavedSuspiciousImage image = savedSuspiciousImages.get(hash);
        if (image != null && !Files.isRegularFile(image.path, LinkOption.NOFOLLOW_LINKS)) {
            savedSuspiciousImages.remove(hash);
            return null;
        }
        return image;
    }

    private static void cacheSuspiciousImage(String hash, SavedSuspiciousImage image) {
        savedSuspiciousImages.put(hash, image);
        if (savedSuspiciousImages.size() > MAX_SAVED_SUSPICIOUS_IMAGES)
            savedSuspiciousImages.remove(savedSuspiciousImages.keySet().iterator().next());
    }

    private static SimilarityResult findClosestScamImage(ImageUtilsPrevious.PreparedComparison comparisonImage, List<ScamImageReference> images) {
        return images.stream().parallel()
            .map(scamImage -> new SimilarityResult(comparisonImage.ssimCompare(scamImage.ssimDataOld, scamImage.width, scamImage.height), scamImage.name))
            .max(Comparator.comparingDouble(value -> value.similarity))
            .orElse(new SimilarityResult(0.0, "none"));
    }

    private static boolean isConfirmedImage(SimilarityResult similarity, double blackCompare) {
        return similarity.similarity >= CONFIRMED_IMAGE_THRESHOLD && similarity.similarity > blackCompare;
    }

    public static String checkClosestScamImage(BufferedImage attachmentImage) throws IOException, NoSuchAlgorithmException {
        Objects.requireNonNull(attachmentImage, "attachmentImage");
        long startTime = System.nanoTime();
        List<ScamImageReference> references = new ArrayList<>();
        try (var paths = Files.list(scamImagesFolder)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                String hash;
                try (InputStream is = Files.newInputStream(path)) {
                    hash = getISHash(is);
                }
                references.add(readScamImage(path, hash));
            }
        }
        if (references.isEmpty())
            throw new IOException("No scam images found in " + scamImagesFolder);

        double loadMillis = (System.nanoTime() - startTime) / 1_000_000.0;
        startTime = System.nanoTime();
        ImageUtilsPrevious.PreparedComparison comparisonImage = ImageUtilsPrevious.prepareComparison(attachmentImage);
        SimilarityResult closest = findClosestScamImage(comparisonImage, references);
        double comparisonMillis = (System.nanoTime() - startTime) / 1_000_000.0;
        startTime = System.nanoTime();
        byte[] blackImageData = new byte[attachmentImage.getWidth() * attachmentImage.getHeight()];
        double blackCompare = comparisonImage.ssimCompare(blackImageData, attachmentImage.getWidth(), attachmentImage.getHeight());
        double blackCompareMillis = (System.nanoTime() - startTime) / 1_000_000.0;
        boolean confirmed = isConfirmedImage(closest, blackCompare);
        return String.format(Locale.ROOT, "Closest image: %s%nSimilarity: %.2f%%%nBlack image similarity: %.2f%%%nConfirmed scam image: %s%nReference loading: %.2f ms%nReference comparison: %.2f ms%nBlack image comparison: %.2f ms",
            closest.scamImageName, closest.similarity * 100, blackCompare * 100, confirmed, loadMillis, comparisonMillis, blackCompareMillis);
    }

    /** Downloads an attachment, retrying once on network timeout. Returns null if the download times out twice. */
    private static InputStream downloadWithRetry(Message.Attachment attachment) throws Exception {
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                return attachment.getProxy().download().get();
            }
            catch (InterruptedException e) {
                // Scan was canceled (e.g. message handling interrupted); not an error
                Thread.currentThread().interrupt();
                return null;
            }
            catch (java.util.concurrent.ExecutionException e) {
                boolean timeout = false;
                for (Throwable t = e; t != null; t = t.getCause()) {
                    if (t instanceof java.net.SocketTimeoutException) {
                        timeout = true;
                        break;
                    }
                }
                if (!timeout)
                    throw e;
            }
        }
        System.out.println("Timed out downloading attachment for photoCheck: " + attachment.getUrl());
        return null;
    }

    private static String getISHash(InputStream is) throws NoSuchAlgorithmException, IOException {
        // Initialize the SHA-256 MessageDigest instance
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        // Stream the file through a DigestInputStream to automatically update the digest
        new DigestInputStream(is, md).transferTo(OutputStream.nullOutputStream());
        // Get the final byte array and format it into a hexadecimal string
        return HexFormat.of().formatHex(md.digest());
    }

    private static void reportPhoto(Message.Attachment attachment, String hash, SimilarityResult similarityResult, SimilarityResult similarityResultOld, boolean failedToReadImage, double blackCompare, double elapsedTimeOld, double elapsedTime, MessageReceivedEvent event, boolean imageAvailable) {
        try {
            //embed for reporting the photo
            EmbedBuilder embedBuilder = new EmbedBuilder()
                .setTitle("Photo Hash Report")
                .setUrl(event.getJumpUrl())
                .setTimestamp(Instant.now())
                .addField("Author", event.getAuthor().getAsMention(), true)
                .addField("Guild", event.isFromGuild() ? event.getGuild().getName() : "DM", true)
                .addField("Channel", event.getChannel().getName(), true);
            embedBuilder.addField("Hash", hash, false);
            if (similarityResult.similarity > 0 || similarityResultOld.similarity > 0) {
                // if (similarityResult.similarity > 0)
                //     embedBuilder.addField("Closest Similarity", df.format(similarityResult.similarity * 100), true)
                //                 .addField("Time: ", df.format(elapsedTime) + " ms", true)
                //                 .addField("Closest Similarity Image", similarityResult.scamImageName, true);
                // else
                //     embedBuilder.addField("Closest Similarity", "0", true)
                //                 .addField("Time: ", df.format(elapsedTime) + " ms", true)
                //                 .addField("Closest Similarity Image", "none", true);

                if (similarityResultOld.similarity > 0)
                    embedBuilder.addField("Closest Similarity (Previous)", df.format(similarityResultOld.similarity * 100), true)
                                .addField("Time: ", df.format(elapsedTimeOld) + " ms", true)
                                .addField("Closest Similarity Image (Previous)", similarityResultOld.scamImageName, true);
                else
                    embedBuilder.addField("Closest Similarity (Previous)", "0", true)
                                .addField("Time: ", df.format(elapsedTimeOld) + " ms", true)
                                .addField("Closest Similarity Image (Previous)", "none", true);
            }

            if (event.getMessage().getTimeCreated().toLocalDate().isBefore(LocalDate.now().minusDays(1))) {
                Instant startOfDay = event.getMessage().getTimeCreated().toInstant();
                embedBuilder.addField("Old Message", "<t:" + startOfDay.getEpochSecond() + ":f>", true);
            }

            if (blackCompare > similarityResultOld.similarity)
                embedBuilder.addField("Similarity to Black Image", df.format(blackCompare * 100), false);

            embedBuilder.setImage(attachment.getUrl());
            if (failedToReadImage)
                embedBuilder.setColor(Color.MAGENTA);
            else if (similarityResult.similarity > CONFIRMED_IMAGE_THRESHOLD || similarityResultOld.similarity > CONFIRMED_IMAGE_THRESHOLD)
                embedBuilder.setColor(Color.RED);
            else if (similarityResult.similarity > SUSPICIOUS_IMAGE_THRESHOLD || similarityResultOld.similarity > SUSPICIOUS_IMAGE_THRESHOLD)
                embedBuilder.setColor(Color.ORANGE);
            // send the embed to the appropriate channel
            // event.getChannel().sendMessageEmbeds(embedBuilder.build()).queue();
            Button button = Button.danger(PROMOTE_PHOTO_BUTTON + hash, "Mark as scam image").withDisabled(!imageAvailable);
            if (similarityResult.similarity > SUSPICIOUS_IMAGE_THRESHOLD || similarityResultOld.similarity > SUSPICIOUS_IMAGE_THRESHOLD)
                JDAManager.getJDA().getTextChannelById(SUSPICIOUS_PHOTO_REPORT_CHANNEL).sendMessageEmbeds(embedBuilder.build())
                    .setComponents(ActionRow.of(button)).queue();
            else
                JDAManager.getJDA().getTextChannelById(PHOTO_REPORT_CHANNEL).sendMessageEmbeds(embedBuilder.build())
                    .setComponents(ActionRow.of(button)).queue();
        }
        catch (Exception e) {
            ExceptionUtils.reportException("Failed reportPhoto in SS", e);
        }
    }

    public static boolean handlePhotoButton(ButtonInteractionEvent event) {
        String id = event.getComponentId();
        if (!id.startsWith(PROMOTE_PHOTO_BUTTON))
            return false;
        String hash = id.substring(PROMOTE_PHOTO_BUTTON.length());
        if (!hash.matches("[0-9a-f]{64}")) {
            event.reply("Invalid photo hash.").setEphemeral(true).queue();
            return true;
        }
        event.deferReply(true).queue(hook -> {
            try {
                boolean alreadyKnown;
                boolean moved;
                synchronized (scamImages) {
                    synchronized (savedSuspiciousImages) {
                        alreadyKnown = isKnownScamImage(hash, scamImagesFolder);
                        moved = !alreadyKnown && moveSuspiciousImage(hash);
                    }
                }
                if (!alreadyKnown && !moved) {
                    hook.sendMessage("The suspicious image is no longer available on disk.").queue();
                    return;
                }
                event.getMessage().editMessageComponents(ActionRow.of(event.getButton().asDisabled())).queue(null,
                    error -> ExceptionUtils.reportException("Failed to disable photo report button", error));
                hook.sendMessage(alreadyKnown
                    ? "This image is already in scamImages."
                    : "Moved the image to scamImages. It will be used in future scans.").queue();
            }
            catch (FileAlreadyExistsException e) {
                hook.sendMessage("A destination file or folder already exists; the suspicious copy was not moved.").queue();
            }
            catch (IOException | NoSuchAlgorithmException e) {
                ExceptionUtils.reportException("Failed to check or move suspicious image " + hash, e);
                hook.sendMessage("Failed to check or move the image. Please check the bot logs.").queue();
            }
        });
        return true;
    }

    private static boolean isKnownScamImage(String hash, Path folder) throws IOException, NoSuchAlgorithmException {
        Files.createDirectories(folder);
        try (var paths = Files.list(folder)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                try (InputStream input = new BufferedInputStream(Files.newInputStream(path))) {
                    if (hash.equals(getISHash(input)))
                        return true;
                }
            }
        }
        return false;
    }

    private static boolean moveSuspiciousImage(String hash) throws IOException {
        try (var paths = Files.list(suspiciousImagesFolder)) {
            Path source = paths.filter(path -> {
                String name = path.getFileName().toString();
                int separator = name.indexOf('_');
                return separator >= 0 && name.startsWith(hash + "_", separator + 1)
                    && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS);
            }).findFirst().orElse(null);
            if (source == null)
                return false;
            String name = source.getFileName().toString();
            int extensionIndex = name.lastIndexOf('.');
            String extension = extensionIndex > name.indexOf('_') + hash.length() + 1 ? name.substring(extensionIndex) : "";
            Files.createDirectories(scamImagesFolder);
            Files.move(source, scamImagesFolder.resolve(hash + extension));
            return true;
        }
        catch (NoSuchFileException e) {
            if (!Files.exists(suspiciousImagesFolder))
                return false;
            throw e;
        }
    }

    private static void cleanSuspiciousImages() {
        File[] files = suspiciousImagesFolder.toFile().listFiles();
        if (files == null)
            return;
        long cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7);
        for (File file : files) {
            if (file.isFile() && file.lastModified() < cutoff && !file.delete())
                System.out.println("Failed to delete old suspicious image: " + file.getName());
        }
    }
}
