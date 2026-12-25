package org.smart.meal.catalog.importer;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Arrays;
import java.util.HexFormat;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Only verified WebP bytes are written. A crash between rename and commit is recoverable. */
class CoverStorage {
    private final Path directory;
    private final URI media;
    private final CoverRequests requests;
    private final HttpClient client = HttpClient.newHttpClient();

    CoverStorage(Path directory, URI media, CoverRequests requests) {
        this.directory = directory;
        this.media = media;
        this.requests = requests;
    }

    static class BadPhoto extends IOException {
        BadPhoto(String message) { super(message); }
    }

    byte[] preview(CoverSources.Photo photo) throws IOException {
        byte[] bytes = requests.image(photo.thumb(), 2_000_000);
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new BadPhoto("Invalid thumbnail");
            var reader = readers.next();
            try {
                reader.setInput(stream);
                if (reader.getWidth(0) > 1024 || reader.getHeight(0) > 1024
                        || reader.getWidth(0)<100 || reader.getHeight(0)<100) {
                    throw new BadPhoto("Invalid thumbnail dimensions");
                }
            } finally {
                reader.dispose();
            }
        }
        return bytes;
    }

    record Stored(String path, int bytes) {}

    Stored publish(CoverSources.Photo photo) throws IOException {
        if (!photo.sha1().matches("[0-9a-f]{40}")) throw new BadPhoto("Invalid file identifier");
        String name = photo.sha1() + ".webp";
        String relative = "commons/" + name;
        Path file = directory.resolve(name);
        Path temp = directory.resolve(name + ".part");
        if (Files.isSymbolicLink(file) || Files.isSymbolicLink(temp)) throw new IOException("Unexpected symlink");
        Files.deleteIfExists(temp);
        byte[] webp;
        if (Files.isRegularFile(file)) {
            if (Files.size(file) > WebpCodec.MAX_BYTES) throw new IOException("Oversized WebP");
            webp = Files.readAllBytes(file);
            WebpCodec.verify(webp);
        } else {
            byte[] raw = requests.image(photo.url(),WebpCodec.MAX_BYTES);
            if (!identity(raw).equals(photo.sha1())) throw new BadPhoto("Commons file revision changed");
            try {
                var converted = WebpCodec.convert(raw);
                webp = converted.bytes();
                if (converted.size().width() < 640 || converted.size().height() < 450
                        || !WebpCodec.verify(webp).equals(converted.size())) throw new BadPhoto("Bad resolution");
            } catch (IllegalArgumentException | IOException e) {
                throw new BadPhoto("Invalid source image");
            }
            try {
                Files.write(temp, webp);
                if (!Arrays.equals(webp, Files.readAllBytes(temp))) throw new IOException("WebP write mismatch");
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temp);
            }
        }
        var request = HttpRequest.newBuilder(media.resolve(relative)).timeout(Duration.ofSeconds(15)).build();
        try {
            var result = client.send(request,JdkHttpFetcher.boundedBody(WebpCodec.MAX_BYTES));
            if (result.statusCode()!=200 || !Arrays.equals(result.body(),webp)) {
                throw new IOException("WebP not served through /media/ (HTTP " + result.statusCode() + ")");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Verification interrupted",ex);
        }
        return new Stored(relative,webp.length);
    }

    // Commons identifies a particular file revision with this digest.
    static String identity(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
