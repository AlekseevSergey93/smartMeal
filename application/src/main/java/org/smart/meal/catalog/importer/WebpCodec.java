package org.smart.meal.catalog.importer;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Platform;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Locale;

/** Still recipe photos only. Never let ImageIO spool input to disk. */
final class WebpCodec {
    static final int MAX_BYTES = 16 * 1024 * 1024;
    private static final int MAX_PIXELS = 20_000_000;
    private static final float QUALITY = 80;

    record Size(int width, int height) {}
    record Photo(byte[] bytes, Size size) {}

    static Photo convert(byte[] bytes) throws IOException {
        if (bytes.length > MAX_BYTES) {
            throw new IOException("Image exceeds byte limit");
        }
        if (bytes.length >= 4 && ByteBuffer.wrap(bytes).getInt() == 0x52494646) { // RIFF
            return new Photo(bytes, verify(bytes));
        }
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) {
                throw new IOException("Invalid image data");
            }
            var reader = readers.next();
            try {
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!format.equals("jpeg") && !format.equals("png") && !format.equals("gif")) {
                    throw new IOException("Unsupported image format");
                }
                if (format.equals("jpeg") && (bytes[bytes.length - 2] != (byte) 0xff
                        || bytes[bytes.length - 1] != (byte) 0xd9)) {
                    throw new IOException("Missing JPEG end marker");
                }
                reader.setInput(stream);
                Size size = checked(reader.getWidth(0), reader.getHeight(0));
                if (format.equals("gif") && reader.getNumImages(true) != 1) {
                    throw new IOException("Animated GIF");
                }
                return new Photo(encode(reader.read(0)), size);
            } finally {
                reader.dispose();
            }
        }
    }

    private static Size checked(int width, int height) throws IOException {
        if (width <= 0 || height <= 0 || width > 16383 || height > 16383 || (long) width * height > MAX_PIXELS) {
            throw new IOException("Invalid image dimensions " + width + "x" + height);
        }
        return new Size(width, height);
    }

    /** Header checks bound the native allocation. Also decode the whole payload before publishing. */
    static Size verify(byte[] bytes) throws IOException {
        var header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        var width = new IntByReference();
        var height = new IntByReference();
        if (bytes.length < 20 || bytes.length > MAX_BYTES || header.getInt(0) != 0x46464952
                || header.getInt(4) != bytes.length - 8 || header.getInt(8) != 0x50424557
                || Webp.API.WebPGetInfo(bytes, bytes.length, width, height) == 0) {
            throw new IOException("Invalid WebP header");
        }
        Size size = checked(width.getValue(), height.getValue());
        Pointer decoded = Webp.API.WebPDecodeRGBA(bytes, bytes.length, width, height);
        if (decoded == null) {
            throw new IOException("Invalid WebP payload");
        }
        Webp.API.WebPFree(decoded);
        if (size.width() != width.getValue() || size.height() != height.getValue()) {
            throw new IOException("WebP size mismatch");
        }
        return size;
    }

    private static byte[] encode(BufferedImage image) throws IOException {
        int width = image.getWidth();
        int height = image.getHeight();
        byte[] rgba = new byte[width * height * 4];
        int[] row = new int[width];
        int offset = 0;
        for (int y = 0; y < height; y++) {
            image.getRGB(0, y, width, 1, row, 0, width);
            for (int pixel : row) {
                rgba[offset++] = (byte) (pixel >>> 16);
                rgba[offset++] = (byte) (pixel >>> 8);
                rgba[offset++] = (byte) pixel;
                rgba[offset++] = (byte) (pixel >>> 24);
            }
        }
        var output = new PointerByReference();
        long length = Webp.API.WebPEncodeRGBA(rgba, width, height, width * 4, QUALITY, output);
        Pointer encoded = output.getValue();
        if (encoded == null) {
            throw new IOException("WebP encoding failed");
        }
        try {
            if (length <= 0 || length > MAX_BYTES) {
                throw new IOException("Invalid WebP output length");
            }
            return encoded.getByteArray(0, (int) length);
        } finally {
            Webp.API.WebPFree(encoded);
        }
    }

    // Lazy loading: serving /media/ does not require the encoder. size_t is 64-bit on both target platforms.
    interface Webp extends Library {
        Webp API = load();

        private static Webp load() {
            if (Platform.isMac()) {
                NativeLibrary.addSearchPath("webp", "/opt/homebrew/lib");
            }
            return Native.load(Platform.isLinux() ? "libwebp.so.7" : "webp", Webp.class);
        }

        int WebPGetInfo(byte[] input, long size, IntByReference width, IntByReference height);
        Pointer WebPDecodeRGBA(byte[] input, long size, IntByReference width, IntByReference height);
        long WebPEncodeRGBA(byte[] rgba, int width, int height, int stride, float quality, PointerByReference output);
        void WebPFree(Pointer data);
    }
}
