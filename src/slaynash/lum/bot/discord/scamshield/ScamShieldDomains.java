package slaynash.lum.bot.discord.scamshield;

import java.awt.Color;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.IDN;
import java.net.MalformedURLException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.google.common.net.InternetDomainName;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import slaynash.lum.bot.DBConnectionManagerLum;
import slaynash.lum.bot.utils.Utils;
import slaynash.lum.bot.discord.JDAManager;

final class ScamShieldDomains {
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
    static int domainAgeCheck(String message) {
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

    static boolean isGrabifyRedirect(String url) {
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
}
