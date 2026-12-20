package slaynash.lum.bot.discord.melonscanner;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.ResultSet;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import slaynash.lum.bot.ConfigManager;
import slaynash.lum.bot.DBConnectionManagerLum;
import slaynash.lum.bot.Main;
import slaynash.lum.bot.utils.ExceptionUtils;
import slaynash.lum.bot.utils.Utils;

public class FetchMelonLoaderVersions {
    public static void start() {
        // Fetch MelonLoader releases and nightly builds every 15 minutes
        Main.SCHEDULER.scheduleAtFixedRate(() -> {
            mlReleases();
            mlNightly();
            llReleases();
        }, 3, 15, TimeUnit.MINUTES);
    }

    public static void mlReleases() {
        System.out.println("Fetching MelonLoader releases from GitHub...");
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://api.github.com/repos/LavaGang/MelonLoader/releases"))
                .header("Authorization", "Bearer " + ConfigManager.gitHubApiKey)
                .method("GET", HttpRequest.BodyPublishers.noBody())
                .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                if (!reportForbidden(response.statusCode(), "fetch MelonLoader releases from GitHub"))
                    System.out.println("Failed to fetch MelonLoader versions from GH: " + response.statusCode());
                return;
            }
            JsonArray json = JsonParser.parseString(response.body()).getAsJsonArray();
            System.out.println("Found " + json.size() + " MelonLoader releases");
            for (JsonElement element : json) {
                JsonObject obj = element.getAsJsonObject();
                if (obj.get("draft").getAsBoolean()) continue;
                String version = obj.get("tag_name").getAsString().substring(1);
                String htmlURL = obj.get("html_url").getAsString();
                ResultSet rs = DBConnectionManagerLum.sendRequest("SELECT * FROM `MLhash` WHERE `Version` = ? AND `Nightly` = 0 AND `Android` = 0", version);
                try {
                    if (rs.next()) {
                        DBConnectionManagerLum.closeRequest(rs);
                        continue;
                    }
                }
                finally {
                    DBConnectionManagerLum.closeRequest(rs);
                }
                for (JsonElement asset : obj.get("assets").getAsJsonArray()) {
                    JsonObject assetObj = asset.getAsJsonObject();
                    if (assetObj.get("name").getAsString().equals("MelonLoader.x64.zip")) {
                        String downloadURL = assetObj.get("browser_download_url").getAsString();
                        downloadAndHash(downloadURL, version, htmlURL, false, false);
                        break;
                    }
                }
            }
        }
        catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static void llReleases() {
        System.out.println("Fetching LemonLoader releases from GitHub...");
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://api.github.com/repos/LemonLoader/MelonLoader/releases"))
                .header("Authorization", "Bearer " + ConfigManager.gitHubApiKey)
                .method("GET", HttpRequest.BodyPublishers.noBody())
                .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                if (!reportForbidden(response.statusCode(), "fetch LemonLoader releases from GitHub"))
                    System.out.println("Failed to fetch LemonLoader versions from GH: " + response.statusCode());
                return;
            }
            JsonArray json = JsonParser.parseString(response.body()).getAsJsonArray();
            System.out.println("Found " + json.size() + " LemonLoader releases");
            for (JsonElement element : json) {
                JsonObject obj = element.getAsJsonObject();
                if (obj.get("draft").getAsBoolean()) continue;
                String version = obj.get("tag_name").getAsString();
                String htmlURL = obj.get("html_url").getAsString();
                ResultSet rs = DBConnectionManagerLum.sendRequest("SELECT * FROM `MLhash` WHERE `Version` = ? AND `Nightly` = 0 AND `Android` = 1", version);
                try {
                    if (rs.next()) {
                        DBConnectionManagerLum.closeRequest(rs);
                        continue;
                    }
                }
                finally {
                    DBConnectionManagerLum.closeRequest(rs);
                }
                for (JsonElement asset : obj.get("assets").getAsJsonArray()) {
                    JsonObject assetObj = asset.getAsJsonObject();
                    if (assetObj.get("name").getAsString().equals("melon_data.zip")) {
                        String downloadURL = assetObj.get("browser_download_url").getAsString();
                        downloadAndHash(downloadURL, version, htmlURL, false, true);
                        break;
                    }
                }
            }
        }
        catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static void mlNightly() {
        // fetch builds from actions
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://api.github.com/repos/LavaGang/MelonLoader/actions/workflows/5411546/runs?status=success&exclude_pull_requests=true"))
                .header("Authorization", "Bearer " + ConfigManager.gitHubApiKey)
                .method("GET", HttpRequest.BodyPublishers.noBody())
                .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                if (!reportForbidden(response.statusCode(), "fetch MelonLoader nightly builds from GitHub Actions"))
                    System.out.println("Failed to fetch MelonLoader versions from Actions: " + response.statusCode());
                return;
            }
            JsonArray json = JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonArray("workflow_runs");
            System.out.println("Found " + json.size() + " MelonLoader nightly builds");
            for (JsonElement element : json) {
                JsonObject obj = element.getAsJsonObject();
                if (!obj.get("name").getAsString().contains("ci")) continue;
                String runID = obj.get("id").getAsString();
                String version = obj.get("name").getAsString().split(" ")[0];
                String htmlURL = obj.get("html_url").getAsString();
                ResultSet rs = DBConnectionManagerLum.sendRequest("SELECT * FROM `MLhash` WHERE `Version` = ? AND `Nightly` = 1 AND `Android` = 0", version);
                try {
                    if (!rs.next())
                        getArtifacts(runID, version, htmlURL);
                }
                finally {
                    DBConnectionManagerLum.closeRequest(rs);
                }
            }
        }
        catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static void getArtifacts(String runID, String version, String htmlURL) {
        // fetch artifacts from actions
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://api.github.com/repos/LavaGang/MelonLoader/actions/runs/" + runID + "/artifacts"))
                .header("Authorization", "Bearer " + ConfigManager.gitHubApiKey)
                .method("GET", HttpRequest.BodyPublishers.noBody())
                .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                if (!reportForbidden(response.statusCode(), "fetch MelonLoader artifacts from GitHub Actions"))
                    System.out.println("Failed to fetch MelonLoader versions from Actions: " + response.statusCode());
                return;
            }
            JsonArray json = JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonArray("artifacts");
            for (JsonElement element : json) {
                JsonObject obj = element.getAsJsonObject();
                if (obj.get("name").getAsString().equals("MelonLoader.Windows.x64.CI.Release")) {
                    String downloadURL = obj.get("archive_download_url").getAsString();
                    downloadAndHash(downloadURL, version, htmlURL, true, false);
                    break;
                }
            }
        }
        catch (Exception e) {
            e.printStackTrace();
        }
    }

    @SuppressWarnings("OptionalGetWithoutIsPresent")
    public static void downloadAndHash(String zipURL, String version, String htmlURL, boolean ci, boolean android) throws Exception {
        System.out.println("Downloading MelonLoader version " + version + " from " + zipURL);
        Path ml = Files.createTempFile("ML", ".zip");
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(zipURL))
                .header("Authorization", "Bearer " + ConfigManager.gitHubApiKey)
                .method("GET", HttpRequest.BodyPublishers.noBody())
                .build();
            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());

            // If downloading from Azure, you can't have the Authorization header
            if (response.statusCode() == 302) {
                request = HttpRequest.newBuilder()
                    .uri(URI.create(response.headers().firstValue("Location").get()))
                    .method("GET", HttpRequest.BodyPublishers.noBody())
                    .build();
                response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            }

            if (reportForbidden(response.statusCode(), "download MelonLoader or LemonLoader version " + version))
                return;

            String net35 = "NULL";
            String net6  = "NULL";
            Files.write(ml, response.body());
            ZipFile zipFile = new ZipFile(ml.toString());
            if (zipFile.getEntry("MelonLoader/MelonLoader.dll") != null) {
                net35 = Utils.bytesToHex(MessageDigest.getInstance("SHA-256").digest(zipFile.getInputStream(zipFile.getEntry("MelonLoader/MelonLoader.dll")).readAllBytes()));
            }
            else if (zipFile.getEntry("MelonLoader/net35/MelonLoader.dll") != null) {
                net35 = Utils.bytesToHex(MessageDigest.getInstance("SHA-256").digest(zipFile.getInputStream(zipFile.getEntry("MelonLoader/net35/MelonLoader.dll")).readAllBytes()));
            }
            if (zipFile.getEntry("MelonLoader/net6/MelonLoader.dll") != null) {
                net6 = Utils.bytesToHex(MessageDigest.getInstance("SHA-256").digest(zipFile.getInputStream(zipFile.getEntry("MelonLoader/net6/MelonLoader.dll")).readAllBytes()));
            }
            else if (zipFile.getEntry("MelonLoader/net8/MelonLoader.dll") != null) {
                net6 = Utils.bytesToHex(MessageDigest.getInstance("SHA-256").digest(zipFile.getInputStream(zipFile.getEntry("MelonLoader/net8/MelonLoader.dll")).readAllBytes()));
            }
            DBConnectionManagerLum.sendUpdate("INSERT INTO `MLhash` (`Version`, `Hash35`, `Hash6`, `Nightly`, `Android`, `DL`) VALUES (?, ?, ?, ?, ?, ?)", version, net35, net6, ci ? "1" : "0", android ? "1" : "0", htmlURL);
            System.out.println("Added MelonLoader version " + version + " to the database");
            zipFile.close();
        }
        catch (Exception e) {
            e.printStackTrace();
        }
        finally {
            ml.toFile().delete();
        }
    }

    private static boolean reportForbidden(int statusCode, String operation) {
        if (statusCode != 403)
            return false;
        ExceptionUtils.reportException("Failed to " + operation, "HTTP 403 Forbidden");
        return true;
    }
}
