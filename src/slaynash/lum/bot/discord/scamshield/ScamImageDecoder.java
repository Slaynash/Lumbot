package slaynash.lum.bot.discord.scamshield;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;

import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import dev.matrixlab.webp4j.WebPCodec;
import dev.matrixlab.webp4j.internal.NativeWebP;

final class ScamImageDecoder {
    private static final long MAX_PIXELS = 25_000_000L;
    private static final long MAX_ANIMATION_PIXELS = 100_000_000L;
    private static final int MAX_FRAMES = 200;
    private static final int MAX_BYTES = 32 * 1024 * 1024;

    record Image(BufferedImage image, boolean animated) {}

    static final class AnimationLimitException extends IOException {
        AnimationLimitException(String message) {
            super(message);
        }
    }

    private ScamImageDecoder() {}

    static Image read(InputStream input) throws IOException {
        BufferedInputStream buffered = new BufferedInputStream(input);
        buffered.mark(21);
        byte[] header = buffered.readNBytes(21);
        buffered.reset();
        if (header.length >= 21 && matches(header, 0, "RIFF") && matches(header, 8, "WEBP")
            && matches(header, 12, "VP8X") && (header[20] & 2) != 0)
            return readWebp(readBounded(buffered));
        if (header.length >= 6 && (matches(header, 0, "GIF87a") || matches(header, 0, "GIF89a")))
            return readGif(readBounded(buffered));
        return new Image(ImageIO.read(buffered), false);
    }

    private static byte[] readBounded(InputStream input) throws IOException {
        byte[] bytes = input.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES)
            throw new AnimationLimitException("Animation exceeds the compressed size limit");
        return bytes;
    }

    private static Image readWebp(byte[] data) throws IOException {
        long end = 8L + uint32(data, 4);
        if (end > data.length || end < 12)
            throw new IOException("Invalid WebP container size");
        int canvasWidth = 0, canvasHeight = 0, count = 0, selected = -1;
        long bestArea = -1;
        int bestDuration = -1;
        for (long offset = 12; offset + 8 <= end;) {
            int position = (int) offset;
            long size = uint32(data, position + 4);
            long next = offset + 8 + size + (size & 1);
            if (next > end || next > data.length)
                throw new IOException("Invalid WebP chunk size");
            if (matches(data, position, "VP8X")) {
                if (size < 10)
                    throw new IOException("Invalid WebP canvas");
                canvasWidth = uint24(data, position + 12) + 1;
                canvasHeight = uint24(data, position + 15) + 1;
            }
            else if (matches(data, position, "ANMF")) {
                if (size < 16)
                    throw new IOException("Invalid WebP animation frame");
                if (++count > MAX_FRAMES)
                    throw new AnimationLimitException("Animation exceeds the frame limit");
                int width = uint24(data, position + 14) + 1;
                int height = uint24(data, position + 17) + 1;
                int duration = uint24(data, position + 20);
                long area = (long) width * height;
                if (area > bestArea || area == bestArea && duration > bestDuration) {
                    selected = count - 1;
                    bestArea = area;
                    bestDuration = duration;
                }
            }
            offset = next;
        }
        checkAnimationSize(canvasWidth, canvasHeight, count);
        if (selected < 0)
            throw new IOException("WebP animation has no frames");
        if (!WebpNativeSupport.AVAILABLE)
            return new Image(readWebpFrames(data, (int) end, canvasWidth, canvasHeight, selected), true);
        var animation = WebPCodec.decodeAnimatedWebP(data);
        if (animation.getFrameCount() != count || animation.getFrames().size() != count)
            throw new IOException("WebP frame count does not match container");
        return new Image(animation.getFrames().get(selected).getImage(), true);
    }

    private static final class WebpNativeSupport {
        private static final boolean AVAILABLE = isAvailable();

        private static boolean isAvailable() {
            if (NativeWebP.isAvailable())
                return true;
            System.out.println("Native animated WebP decoder unavailable; using ImageIO frame decoder: " + NativeWebP.unavailabilityCause());
            return false;
        }
    }

    private static BufferedImage readWebpFrames(byte[] data, int end, int canvasWidth, int canvasHeight, int selected) throws IOException {
        BufferedImage canvas = new BufferedImage(canvasWidth, canvasHeight, BufferedImage.TYPE_INT_ARGB);
        int frame = 0;
        for (int position = 12; position + 8 <= end;) {
            int size = (int) uint32(data, position + 4);
            if (matches(data, position, "ANMF")) {
                int x = 2 * uint24(data, position + 8);
                int y = 2 * uint24(data, position + 11);
                int width = uint24(data, position + 14) + 1;
                int height = uint24(data, position + 17) + 1;
                if ((long) x + width > canvasWidth || (long) y + height > canvasHeight)
                    throw new IOException("WebP frame exceeds its canvas");
                int flags = data[position + 23] & 255;
                BufferedImage image = readWebpFrame(data, position + 24, size - 16, width, height);
                Graphics2D graphics = canvas.createGraphics();
                try {
                    graphics.setComposite((flags & 2) != 0 ? AlphaComposite.Src : AlphaComposite.SrcOver);
                    graphics.drawImage(image, x, y, null);
                }
                finally {
                    graphics.dispose();
                }
                if (frame++ == selected)
                    return canvas;
                if ((flags & 1) != 0)
                    fillBackground(canvas, x, y, width, height, null);
            }
            position += 8 + size + (size & 1);
        }
        throw new IOException("Selected WebP frame was not found");
    }

    private static BufferedImage readWebpFrame(byte[] data, int offset, int length, int width, int height) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream(length + 30);
        output.write("RIFF".getBytes(StandardCharsets.US_ASCII));
        writeLittleEndian(output, 22 + length, 4);
        output.write("WEBPVP8X".getBytes(StandardCharsets.US_ASCII));
        writeLittleEndian(output, 10, 4);
        output.write(data[20] & 0x10);
        writeLittleEndian(output, 0, 3);
        writeLittleEndian(output, width - 1, 3);
        writeLittleEndian(output, height - 1, 3);
        output.write(data, offset, length);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(output.toByteArray()));
        if (image == null || image.getWidth() != width || image.getHeight() != height)
            throw new IOException("Unsupported or invalid WebP animation frame");
        return image;
    }

    private static void writeLittleEndian(ByteArrayOutputStream output, int value, int bytes) {
        for (int i = 0; i < bytes; i++)
            output.write((value >>> (i * 8)) & 255);
    }

    private static Image readGif(byte[] data) throws IOException {
        try (ImageInputStream stream = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext())
                throw new IOException("No GIF reader available");
            ImageReader reader = readers.next();
            try {
                reader.setInput(stream);
                int count = reader.getNumImages(true);
                Node streamMetadata = reader.getStreamMetadata().getAsTree("javax_imageio_gif_stream_1.0");
                Node screen = child(streamMetadata, "LogicalScreenDescriptor");
                int width = attribute(screen, "logicalScreenWidth");
                int height = attribute(screen, "logicalScreenHeight");
                checkAnimationSize(width, height, count);
                BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                BufferedImage selected = null;
                long bestArea = -1;
                int bestDuration = -1;
                for (int i = 0; i < count; i++) {
                    IIOMetadata metadata = reader.getImageMetadata(i);
                    Node root = metadata.getAsTree("javax_imageio_gif_image_1.0");
                    Node descriptor = child(root, "ImageDescriptor");
                    Node control = child(root, "GraphicControlExtension");
                    int x = attribute(descriptor, "imageLeftPosition");
                    int y = attribute(descriptor, "imageTopPosition");
                    int frameWidth = attribute(descriptor, "imageWidth");
                    int frameHeight = attribute(descriptor, "imageHeight");
                    int duration = attribute(control, "delayTime");
                    if (frameWidth <= 0 || frameHeight <= 0 || x < 0 || y < 0
                        || (long) x + frameWidth > width || (long) y + frameHeight > height)
                        throw new IOException("GIF frame exceeds its canvas");
                    String disposal = control.getAttributes().getNamedItem("disposalMethod").getNodeValue();
                    Color background = gifBackground(streamMetadata, control);
                    if (i == 0)
                        fillBackground(canvas, 0, 0, width, height, background);
                    BufferedImage before = disposal.equals("restoreToPrevious") ? copy(canvas) : null;
                    Graphics2D graphics = canvas.createGraphics();
                    try {
                        graphics.drawImage(reader.read(i), x, y, null);
                    }
                    finally {
                        graphics.dispose();
                    }
                    long area = (long) frameWidth * frameHeight;
                    if (area > bestArea || area == bestArea && duration > bestDuration) {
                        selected = copy(canvas);
                        bestArea = area;
                        bestDuration = duration;
                    }
                    if (disposal.equals("restoreToPrevious"))
                        canvas = before;
                    else if (disposal.equals("restoreToBackgroundColor"))
                        fillBackground(canvas, x, y, frameWidth, frameHeight, background);
                }
                if (selected == null)
                    throw new IOException("GIF has no frames");
                return new Image(selected, count > 1);
            }
            finally {
                reader.dispose();
            }
        }
    }

    private static Color gifBackground(Node streamMetadata, Node control) throws IOException {
        Node table = optionalChild(streamMetadata, "GlobalColorTable");
        if (table == null)
            return null;
        int index = attribute(table, "backgroundColorIndex");
        Node transparent = control.getAttributes().getNamedItem("transparentColorFlag");
        if (transparent != null && transparent.getNodeValue().equalsIgnoreCase("TRUE")
            && attribute(control, "transparentColorIndex") == index)
            return null;
        for (Node entry = table.getFirstChild(); entry != null; entry = entry.getNextSibling()) {
            if (entry.getNodeName().equals("ColorTableEntry") && attribute(entry, "index") == index)
                return new Color(attribute(entry, "red"), attribute(entry, "green"), attribute(entry, "blue"));
        }
        throw new IOException("Missing GIF background color");
    }

    private static void fillBackground(BufferedImage image, int x, int y, int width, int height, Color color) {
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setComposite(color == null ? AlphaComposite.Clear : AlphaComposite.Src);
            if (color != null)
                graphics.setColor(color);
            graphics.fillRect(x, y, width, height);
        }
        finally {
            graphics.dispose();
        }
    }

    private static BufferedImage copy(BufferedImage image) {
        BufferedImage copy = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = copy.createGraphics();
        try {
            graphics.drawImage(image, 0, 0, null);
        }
        finally {
            graphics.dispose();
        }
        return copy;
    }

    private static void checkAnimationSize(int width, int height, int count) throws IOException {
        long pixels = (long) width * height;
        if (width <= 0 || height <= 0 || count <= 0)
            throw new IOException("Invalid animation dimensions or frame count");
        if (count > MAX_FRAMES || pixels > MAX_PIXELS || pixels * count > MAX_ANIMATION_PIXELS)
            throw new AnimationLimitException("Animation exceeds the frame or pixel limit (" + width + "x" + height + ", " + count + " frames)");
    }

    private static Node child(Node parent, String name) throws IOException {
        Node result = optionalChild(parent, name);
        if (result != null)
            return result;
        throw new IOException("Missing GIF metadata: " + name);
    }

    private static Node optionalChild(Node parent, String name) {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling())
            if (node.getNodeName().equals(name))
                return node;
        return null;
    }

    private static int attribute(Node node, String name) throws IOException {
        NamedNodeMap attributes = node.getAttributes();
        Node value = attributes.getNamedItem(name);
        if (value == null)
            throw new IOException("Missing GIF attribute: " + name);
        try {
            return Integer.parseInt(value.getNodeValue());
        }
        catch (NumberFormatException e) {
            throw new IOException("Invalid GIF attribute: " + name, e);
        }
    }

    private static boolean matches(byte[] bytes, int offset, String value) {
        if (offset < 0 || offset + value.length() > bytes.length)
            return false;
        for (int i = 0; i < value.length(); i++)
            if (bytes[offset + i] != value.charAt(i))
                return false;
        return true;
    }

    private static int uint24(byte[] data, int offset) {
        return (data[offset] & 255) | ((data[offset + 1] & 255) << 8) | ((data[offset + 2] & 255) << 16);
    }

    private static long uint32(byte[] data, int offset) {
        return (long) uint24(data, offset) | ((long) (data[offset + 3] & 255) << 24);
    }
}
