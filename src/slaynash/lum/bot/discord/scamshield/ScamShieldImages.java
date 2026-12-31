package slaynash.lum.bot.discord.scamshield;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.DecimalFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.util.AbstractMap.SimpleEntry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import javax.imageio.ImageIO;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.utils.FileProxy;
import slaynash.lum.bot.discord.JDAManager;
import slaynash.lum.bot.utils.ExceptionUtils;
import slaynash.lum.bot.utils.ImageUtilsPrevious;

final class ScamShieldImages {
    private static final double SUSPICIOUS_IMAGE_THRESHOLD = 0.3;
    private static final double CONFIRMED_IMAGE_THRESHOLD = 0.75;

    private record ScamImageReference(String name, String hash, String sourceHash, int width, int height, byte[] ssimData, byte[] ssimDataOld) {
    }

    private record SimilarityResult(double similarity, String scamImageName) {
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

    static void loadScamImages() {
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
                            if (!fileName.equals(hashPath.getFileName().toString()) && sourceHash(fileName, hash) == null) {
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
            BufferedImage img = ScamImageDecoder.read(is).image();
            if (img == null)
                throw new IOException("Unsupported or unreadable image: " + path);
            return new ScamImageReference(path.getFileName().toString(), hash, sourceHash(path.getFileName().toString(), hash), img.getWidth(), img.getHeight(),
                // ImageUtils.getSSIMData(img), ImageUtilsPrevious.getSSIMData(img));
                null, ImageUtilsPrevious.getSSIMData(img));
        }
    }

    private static final long MAX_SCAN_IMAGE_PIXELS = 25_000_000L;
    private static final DecimalFormat df = new DecimalFormat("#.##");
    static Map<String, Integer> photoCheck(MessageReceivedEvent event) {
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
            ScamImageDecoder.Image decodedImage;
            try {
                decodedImage = ScamImageDecoder.read(imgIS);
            }
            catch (ScamImageDecoder.AnimationLimitException e) {
                System.out.println("Skipping animation in photoCheck: " + attachment.getUrl() + " (" + e.getMessage() + ")");
                return null;
            }
            catch (javax.imageio.IIOException e) {
                // Corrupt or truncated image data sent by a user, nothing we can scan
                System.out.println("Corrupt image in attachment: " + attachment.getUrl() + " (" + e.getMessage() + ")");
                return null;
            }
            BufferedImage attachmentImage = decodedImage.image();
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
                    knownScamImage = scamImages.stream().anyMatch(image -> image.hash.equals(hash) || hash.equals(image.sourceHash));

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
                    imageAvailable |= prepareSuspiciousImage(hash, decodedImage, imgIS, attachment.getFileName(), similarityResultOld, result != null);
                }
                catch (IOException | NoSuchAlgorithmException e) {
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

    private static boolean prepareSuspiciousImage(String hash, ScamImageDecoder.Image image, InputStream input,
        String attachmentName, SimilarityResult similarity, boolean confirmed) throws IOException, NoSuchAlgorithmException
    {
        synchronized (savedSuspiciousImages) {
            if (getSavedSuspiciousImage(hash) != null)
                return true;
            Path path = findSuspiciousImage(hash);
            if (path != null)
                verifySuspiciousImage(path, hash, image);
            else if (similarity.similarity < 0.85) {
                long now = System.currentTimeMillis();
                if (now >= nextSuspiciousImageCleanup) {
                    cleanSuspiciousImages();
                    nextSuspiciousImageCleanup = now + TimeUnit.HOURS.toMillis(1);
                }
                Files.createDirectories(suspiciousImagesFolder);
                String fileName = image.animated() ? attachmentName + ".png" : attachmentName;
                path = suspiciousImagesFolder.resolve(suspiciousImageFileName(df.format(similarity.similarity), hash, fileName));
                saveSuspiciousImage(path, hash, image, input);
            }
            if (path == null)
                return false;
            SimilarityResult cachedResult = confirmed ? similarity : new SimilarityResult(0.0, "none");
            cacheSuspiciousImage(hash, new SavedSuspiciousImage(cachedResult, path));
            return true;
        }
    }

    private static void saveSuspiciousImage(Path path, String hash, ScamImageDecoder.Image image, InputStream input)
        throws IOException, NoSuchAlgorithmException
    {
        byte[] png = image.animated() ? encodePng(image.image()) : null;
        try {
            if (png != null)
                Files.write(path, png, StandardOpenOption.CREATE_NEW);
            else {
                input.reset();
                Files.copy(input, path);
            }
        }
        catch (FileAlreadyExistsException e) {
            verifySuspiciousImage(path, hash, image);
        }
    }

    private static void verifySuspiciousImage(Path path, String hash, ScamImageDecoder.Image image)
        throws IOException, NoSuchAlgorithmException
    {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Suspicious image is not a regular file: " + path);
        String fileHash;
        try (InputStream existing = Files.newInputStream(path)) {
            fileHash = getISHash(existing);
        }
        if (!hash.equals(fileHash)
            && (!image.animated() || !fileHash.equals(getISHash(new ByteArrayInputStream(encodePng(image.image()))))))
            throw new IOException("Existing suspicious image does not match: " + path);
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

    static String checkClosestScamImage(BufferedImage attachmentImage) throws IOException, NoSuchAlgorithmException {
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
                return new FileProxy(attachment.getUrl()).download().get();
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

    static boolean handlePhotoButton(ButtonInteractionEvent event) {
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
                    String fileHash = getISHash(input);
                    if (hash.equals(fileHash) || hash.equals(sourceHash(path.getFileName().toString(), fileHash)))
                        return true;
                }
            }
        }
        return false;
    }

    private static String sourceHash(String name, String fileHash) {
        String prefix = fileHash + "_";
        if (!name.startsWith(prefix) || !name.endsWith(".png"))
            return null;
        String source = name.substring(prefix.length(), name.length() - 4);
        return source.matches("[0-9a-f]{64}") ? source : null;
    }

    private static byte[] encodePng(BufferedImage image) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", output))
            throw new IOException("No PNG writer available");
        return output.toByteArray();
    }

    private static Path findSuspiciousImage(String hash) throws IOException {
        try (var paths = Files.list(suspiciousImagesFolder)) {
            return paths.filter(path -> {
                String name = path.getFileName().toString();
                int separator = name.indexOf('_');
                return separator >= 0 && name.startsWith(hash + "_", separator + 1)
                    && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS);
            }).findFirst().orElse(null);
        }
        catch (NoSuchFileException e) {
            if (Files.notExists(suspiciousImagesFolder))
                return null;
            throw e;
        }
    }

    private static boolean moveSuspiciousImage(String hash) throws IOException, NoSuchAlgorithmException {
        try {
            Path source = findSuspiciousImage(hash);
            if (source == null)
                return false;
            Files.createDirectories(scamImagesFolder);
            ScamImageDecoder.Image image;
            try (InputStream input = Files.newInputStream(source)) {
                image = ScamImageDecoder.read(input);
            }
            if (image.image() == null)
                throw new IOException("Unsupported or unreadable image: " + source);
            if (image.animated()) {
                byte[] png = encodePng(image.image());
                String pngHash = getISHash(new ByteArrayInputStream(png));
                Files.write(scamImagesFolder.resolve(pngHash + "_" + hash + ".png"), png, StandardOpenOption.CREATE_NEW);
                Files.delete(source);
            }
            else {
                String fileHash;
                try (InputStream input = Files.newInputStream(source)) {
                    fileHash = getISHash(input);
                }
                String name = source.getFileName().toString();
                int extensionIndex = name.lastIndexOf('.');
                String extension = extensionIndex > name.indexOf('_') + hash.length() + 1 ? name.substring(extensionIndex) : "";
                String destination = fileHash.equals(hash) ? hash + extension : fileHash + "_" + hash + ".png";
                if (!fileHash.equals(hash) && !extension.equalsIgnoreCase(".png"))
                    throw new IOException("Suspicious image does not match its original hash: " + source);
                Files.move(source, scamImagesFolder.resolve(destination));
            }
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
