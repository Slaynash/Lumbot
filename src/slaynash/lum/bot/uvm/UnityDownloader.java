package slaynash.lum.bot.uvm;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Redirect;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.ReadableByteChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import slaynash.lum.bot.ConfigManager;
import slaynash.lum.bot.discord.JDAManager;
import slaynash.lum.bot.utils.ExceptionUtils;

public class UnityDownloader {

    private static final HttpClient httpClient = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_2)
        .followRedirects(Redirect.ALWAYS)
        .connectTimeout(Duration.ofSeconds(30))
        .build();

    private static final int maxVersions = 100;
    private static final int maxAnnouncementLength = 1900;
    private static final String announcementHeader = "New Unity version published:";
    private static final Path installCachePath = Paths.get("unityversionsmonitor/unityInstallCache.json");
    private static final Path releaseCachePath = Paths.get("unityversionsmonitor/unityReleaseCache.json");
    private static final String getReleaseQuery = """
        query GetRelease($limit:Int!,$skip:Int!){
          getUnityReleases(limit:$limit,skip:$skip,entitlements:[XLTS]){
            pageInfo{hasNextPage}
            edges{node{version,shortRevision,releaseDate,unityHubDeepLink,stream}}
          }
        }
        """;
    private static final HttpRequest request = createReleaseRequest();

    private static final Map<String, List<String>> installedVersions = new HashMap<>();
    private static final Set<String> announcedHotfixes = new HashSet<>();


    public static void loadInstalledVersionCache() {
        installedVersions.clear();
        try {
            System.out.println("Loading versions cache");
            Map<String, ArrayList<String>> cachedVersions = UnityUtils.gson.fromJson(
                Files.readString(installCachePath),
                new TypeToken<HashMap<String, ArrayList<String>>>(){}.getType());
            if (cachedVersions != null)
                installedVersions.putAll(cachedVersions);
            System.out.println("Done loading versions cache");
        }
        catch (NoSuchFileException e) {
            System.out.println("Unity installation cache not found at " + installCachePath.toAbsolutePath()
                + "; current releases will be announced as new.");
        }
        catch (Exception e) {
            ExceptionUtils.reportException("Failed to load unity installation cache", e);
        }
        loadAnnouncedHotfixCache();
    }

    public static void saveInstalledVersionCache(String unityVersion, String architecture) {
        List<String> installedArchitectures = installedVersions.computeIfAbsent(unityVersion, k -> new ArrayList<>());
        if (architecture != null && !installedArchitectures.contains(architecture))
            installedArchitectures.add(architecture);

        saveInstalledVersionCache();
    }

    public static void saveInstalledVersionCache() {
        try {
            Files.write(Paths.get("unityversionsmonitor/unityInstallCache.json"), UnityUtils.gson.toJson(installedVersions).getBytes());
        }
        catch (Exception e) {
            ExceptionUtils.reportException("Failed to save unity installation cache", e);
        }
    }



    public static List<UnityVersion> fetchUnityVersions() throws InterruptedException {
        JsonArray releases;

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            releases = JsonParser.parseString(response.body())
                .getAsJsonObject()
                .getAsJsonObject("data")
                .getAsJsonObject("getUnityReleases")
                .getAsJsonArray("edges");
        }
        catch (IOException e) {
            ExceptionUtils.reportException("Failed to fetch Unity versions", e);
            return null;
        }

        List<UnityVersion> unityVersions = new ArrayList<>();
        Set<String> seenVersions = new HashSet<>();
        for (JsonElement release : releases) {
            JsonObject node = release.getAsJsonObject().getAsJsonObject("node");
            Optional<UnityVersion> version = parseUnityRelease(node);
            version.ifPresent(unityVersion -> {
                if (seenVersions.add(unityVersion.version()))
                    unityVersions.add(unityVersion);
            });
        }
        return unityVersions;
    }

    static Optional<UnityVersion> parseUnityRelease(JsonObject release) {
        String fullVersion = release.get("version").getAsString();
        String version = fullVersion.replaceFirst("f\\d+$", "");
        if (!isSupportedEditorVersion(version) || version.startsWith("2017.1"))
            return Optional.empty();

        String revision = release.get("shortRevision").getAsString();
        String stream = release.get("stream").getAsString();
        String downloadBase = version.startsWith("2017.2")
            ? "https://beta.unity3d.com/download/"
            : "https://download.unity3d.com/download_unity/";

        String installerPath = version.startsWith("2017")
            ? "/MacEditorTargetInstaller/UnitySetup-Windows-Support-for-Editor-"
            : "/MacEditorTargetInstaller/UnitySetup-Windows-Mono-Support-for-Editor-";
        String downloadUrl = downloadBase + revision + installerPath + fullVersion + ".pkg";
        String downloadUrlIl2CppWin = version.startsWith("2017")
            ? null
            : "https://download.unity3d.com/download_unity/" + revision
                + "/TargetSupportInstaller/UnitySetup-Windows-IL2CPP-Support-for-Editor-" + fullVersion + ".exe";

        return Optional.of(new UnityVersion(stream, version, fullVersion, downloadUrl, downloadUrlIl2CppWin));
    }

    static boolean isSupportedEditorVersion(String version) {
        return version.startsWith("20") || version.matches("^(?:[6-9]\\d{3}|[1-9]\\d{4,})\\..*");
    }

    private static HttpRequest createReleaseRequest() {
        JsonObject variables = new JsonObject();
        variables.addProperty("limit", maxVersions);
        variables.addProperty("skip", 0);

        JsonObject body = new JsonObject();
        body.addProperty("query", getReleaseQuery);
        body.addProperty("operationName", "GetRelease");
        body.add("variables", variables);

        return HttpRequest.newBuilder()
            .uri(URI.create("https://services.unity.com/api/live-platform/v1/graphql"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(UnityUtils.gson.toJson(body)))
            .header("User-Agent", "LUM Bot " + ConfigManager.commitHash)
            .timeout(Duration.ofSeconds(30))
            .build();
    }

    private static void loadAnnouncedHotfixCache() {
        announcedHotfixes.clear();
        if (!Files.exists(releaseCachePath))
            return;

        try {
            Set<String> cachedHotfixes = UnityUtils.gson.fromJson(
                Files.readString(releaseCachePath),
                new TypeToken<HashSet<String>>(){}.getType());
            if (cachedHotfixes != null)
                announcedHotfixes.addAll(cachedHotfixes);
        }
        catch (IOException | JsonParseException e) {
            ExceptionUtils.reportException("Failed to load Unity release cache", e);
        }
    }

    public static void filterNewVersionsAndLog(List<UnityVersion> versions) {
        boolean foundUnannouncedHotfix = false;
        for (int i = versions.size() - 1; i >= 0; i--) {
            UnityVersion version = versions.get(i);
            if (!shouldAnnounceVersion(version, installedVersions, announcedHotfixes)) {
                versions.remove(i);
            }
            else if (installedVersions.containsKey(version.version()) && isHotfixRevision(version)) {
                announcedHotfixes.add(version.fullVersion());
                foundUnannouncedHotfix = true;
            }
        }

        System.out.println("unity3d.com returned " + versions.size() + " new versions");

        if (!versions.isEmpty()) {
            if (foundUnannouncedHotfix)
                saveAnnouncedHotfixCache();

            for (String message : buildAnnouncementMessages(versions)) {
                JDAManager.getJDA().getTextChannelById(876466104036393060L /* #lum-status */).sendMessage(message).queue();  // may want to move this over to just #unity-version-updates
                JDAManager.getJDA().getNewsChannelById(979786573010833418L /* #unity-version-updates */).sendMessage(message).queue(s -> s.crosspost().queue());
            }
        }
    }

    static boolean shouldAnnounceVersion(UnityVersion version, Map<String, List<String>> cachedVersions, Set<String> cachedHotfixes) {
        if (!cachedVersions.containsKey(version.version()))
            return true;
        if (!isHotfixRevision(version))
            return false;
        return !cachedHotfixes.contains(version.fullVersion());
    }

    private static boolean isHotfixRevision(UnityVersion version) {
        if (!version.fullVersion().startsWith(version.version()))
            return false;
        String suffix = version.fullVersion().substring(version.version().length());
        if (!suffix.matches("f\\d+"))
            return false;
        return Integer.parseInt(suffix.substring(1)) > 1;
    }

    static List<String> buildAnnouncementMessages(List<UnityVersion> versions) {
        List<String> messages = new ArrayList<>();
        StringBuilder message = new StringBuilder(announcementHeader);
        for (UnityVersion version : versions) {
            String type = "whats-new/";
            if (version.fullVersion().contains("a")) type = "alpha/";
            if (version.fullVersion().contains("b")) type = "beta/";
            String line = "\n- " + version.fullVersion() + " " + version.stream() + " [Release Notes](<https://unity.com/releases/editor/" + type + version.version() + "#notes>)";
            if (message.length() + line.length() > maxAnnouncementLength && message.length() > announcementHeader.length()) {
                messages.add(message.toString());
                message = new StringBuilder(announcementHeader);
            }
            message.append(line);
        }
        if (message.length() > announcementHeader.length())
            messages.add(message.toString());
        return messages;
    }

    private static void saveAnnouncedHotfixCache() {
        try {
            Files.writeString(releaseCachePath, UnityUtils.gson.toJson(announcedHotfixes));
        }
        catch (IOException e) {
            ExceptionUtils.reportException("Failed to save Unity release cache", e);
        }
    }

    public static void downloadUnity(UnityVersion version) throws InterruptedException {
        String versionName = version.version();
        File targetDirectory = new File(UnityUtils.downloadPath + "/" + versionName);
        File temporaryDirectory = new File(UnityUtils.downloadPath + "/" + versionName + "_tmp");
        boolean hadTargetDirectory = targetDirectory.exists();
        installedVersions.remove(versionName);

        if (!deleteDirectory(targetDirectory, "Failed to delete unity folder " + versionName))
            return;
        if (hadTargetDirectory)
            saveInstalledVersionCache();
        if (!deleteDirectory(temporaryDirectory, "Failed to delete unity temp folder " + versionName))
            return;

        List<String> installedArchitectures = installedVersions.get(versionName);
        if (installedArchitectures == null || !installedArchitectures.contains("windows mono")) {
            if (!downloadAndExtract(version, version.downloadUrl(), false))
                return;
        }

        if ((installedArchitectures == null || !installedArchitectures.contains("windows il2cpp")) &&
            version.downloadUrlIl2CppWin() != null)
        {
            if (!downloadAndExtract(version, version.downloadUrlIl2CppWin(), true))
                return;
        }

        try {
            deleteDirectory(temporaryDirectory, "Failed to delete unity temp folder " + versionName);
        }
        finally {
            new File("unityversionsmonitor/unitydownload_" + versionName + ".dat").delete();
            new File("unityversionsmonitor/Payload~").delete();
        }
    }

    private static boolean downloadAndExtract(UnityVersion version, String downloadUrl, boolean isIl2Cpp) throws InterruptedException {
        String architecture = isIl2Cpp ? "windows il2cpp" : "windows mono";
        String versionName = version.version();
        System.out.println("Downloading " + downloadUrl);

        try (
            FileOutputStream output = new FileOutputStream("unityversionsmonitor/unitydownload_" + versionName + ".dat");
            FileChannel outputChannel = output.getChannel();
            ReadableByteChannel inputChannel = Channels.newChannel(URI.create(downloadUrl).toURL().openStream()))
        {
            outputChannel.transferFrom(inputChannel, 0, Long.MAX_VALUE);
        }
        catch (IOException e) {
            ExceptionUtils.reportException("Failed to download unity version " + versionName + " (" + architecture + ")", e);
            return false;
        }

        boolean useNsisExtractor = isIl2Cpp && versionName.startsWith("202") && !versionName.startsWith("2020.1");
        extractFilesFromArchive(version, isIl2Cpp, useNsisExtractor);
        saveInstalledVersionCache(versionName, architecture);
        return true;
    }

    private static boolean deleteDirectory(File directory, String errorMessage) {
        if (!directory.exists())
            return true;

        try (Stream<Path> paths = Files.walk(directory.toPath())) {
            paths.sorted(Comparator.reverseOrder())
                .map(Path::toFile)
                .forEach(File::delete);
            return true;
        }
        catch (IOException e) {
            ExceptionUtils.reportException(errorMessage, e);
            return false;
        }
    }

    public static void extractFilesFromArchive(UnityVersion version, boolean isIl2Cpp, boolean useNsisExtractor) throws InterruptedException {
        String versionName = version.version();
        String internalPath = getInternalPath(versionName);
        String monoManagedSubpath = UnityUtils.getMonoManagedSubpath(versionName);
        String archivePath = getArchivePath(versionName, internalPath, monoManagedSubpath, isIl2Cpp, useNsisExtractor);
        String outputPath = UnityUtils.downloadPath + "/" + versionName + "_tmp";
        String archiveFile = "unityversionsmonitor/unitydownload_" + versionName + ".dat";
        String architecture = isIl2Cpp ? "il2cpp" : "mono";

        System.out.println("Extracting DLLs from Archive");
        if (!new File(UnityUtils.downloadPath).exists() && !new File(UnityUtils.downloadPath).mkdir()) {
            ExceptionUtils.reportException("Failed to create UVM directory");
            return;
        }

        try {
            boolean isPkg = !isIl2Cpp && versionName.startsWith("20");
            if (!extractFiles(outputPath, archiveFile, archivePath, isPkg, useNsisExtractor, true)) {
                ExceptionUtils.reportException("Failed to extract Unity version " + versionName + " (" + architecture + ")");
                return;
            }
        }
        catch (IOException e) {
            ExceptionUtils.reportException("Failed to extract Unity version " + versionName + " (" + architecture + ")", e);
            return;
        }

        File temporaryDirectory = new File(outputPath);
        File[] extractedFiles = temporaryDirectory.listFiles();
        if (extractedFiles == null || extractedFiles.length == 0) {
            ExceptionUtils.reportException("Unity version " + versionName + " Extraction is empty (" + architecture + ")");
            return;
        }

        File extractedDirectory = temporaryDirectory;
        if (isIl2Cpp) {
            File[] directories = temporaryDirectory.listFiles(File::isDirectory);
            if (directories == null || directories.length == 0) {
                ExceptionUtils.reportException("Unity version " + versionName + " Extraction has no directories (" + architecture + ")");
                return;
            }
            extractedDirectory = directories[0];
        }

        System.out.println("Moving " + new File(extractedDirectory, internalPath).getPath() + " to " + UnityUtils.downloadPath + "/" + versionName);
        moveDirectory(temporaryDirectory, new File(UnityUtils.downloadPath + "/" + versionName));
    }

    private static String getInternalPath(String version) {
        if (version.startsWith("3."))
            return "Data/PlaybackEngines/";
        if (version.startsWith("4.")) {
            if (version.startsWith("4.5") || version.startsWith("4.6") || version.startsWith("4.7"))
                return "Data/PlaybackEngines/windowsstandalonesupport/Variations";
            return "Data/PlaybackEngines/";
        }
        if (version.startsWith("5.")) {
            if (version.startsWith("5.3"))
                return "Editor/Data/PlaybackEngines/WebPlayer/";
            return "Editor/Data/PlaybackEngines/windowsstandalonesupport/Variations";
        }
        return "Variations";
    }

    private static String getArchivePath(String version, String internalPath, String monoManagedSubpath,
                                         boolean isIl2Cpp, boolean useNsisExtractor)
    {
        if (useNsisExtractor)
            return "\\\\$_OUTDIR/Variations/(.*_il2cpp/UnityPlayer.*(dll|pdb)|" + monoManagedSubpath + "/.*dll)";

        boolean isModernEditor = version.startsWith("20") && !version.startsWith("2017.1");
        String prefix = version.startsWith("20")
            ? version.startsWith("2017.1") ? "./" : isIl2Cpp ? "\\$INSTDIR\\$*/" : "./"
            : "";
        String playerFile = isModernEditor ? "/*/UnityPlayer.dll" : "/*/*.exe";

        return "\"" + prefix + internalPath + playerFile
            + "\" \"" + prefix + internalPath + "/*/UnityPlayer*.pdb\""
            + " \"" + prefix + internalPath + "/" + monoManagedSubpath + "/*.dll\"";
    }

    private static boolean extractFiles(String outputPath, String zipPath, String internalPath, boolean isPkg,
                                        boolean useNsisExtractor, boolean preserveFilePaths) throws IOException, InterruptedException
    {
        if (useNsisExtractor)
            return runProgram("UnityNSISReader", "sh", "-c", "mono unityversionsmonitor/UnityNSISReader.exe \"-f" + zipPath + "\" \"-o" + outputPath + "\" \"-r" + internalPath + "\"") == 0;

        if (isPkg) {
            if (runProgram("7z", "sh", "-c", "7z " + (preserveFilePaths ? "x" : "e") + " \"" + zipPath + "\" -ounityversionsmonitor \"Payload~\" -y") != 0)
                return false;

            return runProgram("7z", "sh", "-c", "7z " + (preserveFilePaths ? "x" : "e") + " \"unityversionsmonitor/Payload~\" -o\"" + outputPath + "\" " + internalPath + " -y") == 0;
        }

        return runProgram("7z", "sh", "-c", "7z " + (preserveFilePaths ? "x" : "e") + " \"" + zipPath + "\" -o\"" + outputPath + "\" " + internalPath + " -y") == 0;
    }

    private static int runProgram(String name, String... command) throws IOException, InterruptedException {
        StringBuilder printCmd = new StringBuilder();
        for (String param : command)
            printCmd.append("\"").append(param.replace("\"", "\\\"")).append("\" ");
        System.out.println("Running command: " + printCmd);
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = br.readLine()) != null)
                System.out.println("[" + name + "] " + line);
        }

        return p.waitFor();
    }

    private static void moveDirectory(File src, File dest) {
        if (!dest.exists())
            dest.mkdirs();
        String targetDirPath = dest.getAbsolutePath();
        File[] files = src.listFiles();
        if (files == null)
            return;
        for (File file : files)
            file.renameTo(new File(targetDirPath + File.separator + file.getName()));
    }
}
