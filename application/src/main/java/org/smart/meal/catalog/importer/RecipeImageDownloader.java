package org.smart.meal.catalog.importer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.RecipeSource;
import org.smart.meal.catalog.importer.ImageQueue.Batch;
import org.smart.meal.catalog.importer.ImageQueue.Job;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** The source lock covers one batch. Never hold a transaction during HTTP, decoding or filesystem I/O. */
@Component
public class RecipeImageDownloader {
    private static final Logger log = LoggerFactory.getLogger(RecipeImageDownloader.class);

    private final ImageQueue queue;
    private final SourceHttpClient http;
    private final Path root;
    private final CatalogImportProperties.Images images;
    private final Batch batch;
    private final URI media;
    private final HttpClient verifier = HttpClient.newHttpClient();

    RecipeImageDownloader(ImageQueue queue, SourceHttpClient http, ImageStorageProperties storage,
                          CatalogImportProperties properties,
                          @Value("${smartmeal.catalog.import.images.batch:DEFAULT}") Batch batch,
                          @Value("${smartmeal.catalog.import.images.media-base:http://web:8080/media/}") URI media) {
        this.queue = queue;
        this.http = http;
        this.root = storage.dir().toAbsolutePath().normalize();
        this.images = properties.images();
        this.batch = batch;
        this.media = media;
    }

    public void downloadMissing(RecipeSource source, int limit) throws IOException {
        List<Job> jobs = new ArrayList<>();
        if (images.main()) {
            cleanup();
            queue.synchronize(source, batch);
            jobs.addAll(queue.next(source, batch, limit));
        }
        if (images.steps() && batch == Batch.DEFAULT && jobs.size() < limit) {
            jobs.addAll(queue.steps(source, limit - jobs.size()));
        }
        log.info("{} images {}: {} jobs", source, batch, jobs.size());
        int completed = 0;
        int failed = 0;
        int consecutiveFailures = 0;
        for (Job job : jobs) {
            if (job.cover()) {
                queue.start(job);
            }
            Stored file;
            try {
                file = prepare(source, job);
            } catch (SourceStoppedException e) {
                if (job.cover()) {
                    queue.defer(job, e.status(), batch != Batch.DEFAULT);
                }
                throw e;
            } catch (InvalidPhoto e) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new IOException("Image import interrupted", e);
                }
                if (job.cover()) {
                    queue.fail(job, e.getMessage(), e.retryable);
                }
                log.warn("{} image for {} failed: {}", source, job.code(), e.getMessage());
                failed++;
                if (++consecutiveFailures >= 10 && batch != Batch.DEFAULT) {
                    throw new IOException("10 consecutive image failures");
                }
                continue;
            }
            boolean verify = batch == Batch.LOCAL || batch == Batch.PILOT;
            if (verify) {
                checkMedia(file);
            }
            queue.complete(job, file.path(), file.input(), file.bytes().length, verify);
            completed++;
            consecutiveFailures = 0;
            if (completed % 25 == 0) {
                log.info("{} images {}: completed={}, failed={}", source, batch, completed, failed);
            }
        }
        if (images.main()) {
            cleanup();
        }
        log.info("{} images {} finished: completed={}, failed={}", source, batch, completed, failed);
    }

    private Stored prepare(RecipeSource source, Job job) throws IOException {
        // URL-specific output also recovers a successful rename followed by a crash before DB commit.
        String identity = job.url() == null ? job.path() : job.url();
        String name = job.cover() ? "main" : "step-" + job.step();
        String path = "recipes/" + job.code() + "/" + name + "-"
                + UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8)) + ".webp";
        Path target = resolve(path);
        Path temp = resolve(path + ".part");
        Files.deleteIfExists(temp); // a previous worker may have died before the rename
        if (Files.isRegularFile(target)) {
            byte[] data = read(target);
            WebpCodec.verify(data);
            return new Stored(path, data, job.path() == null ? null : Files.size(resolve(job.path())));
        }
        byte[] raw = input(source, job);
        WebpCodec.Photo photo;
        try {
            photo = WebpCodec.convert(raw);
        } catch (IOException | IllegalArgumentException e) {
            throw new InvalidPhoto(e.getMessage(), false);
        }
        if (job.path() != null && job.path().endsWith(".webp") && raw == photo.bytes()) {
            return new Stored(job.path(), raw, (long) raw.length);
        }

        Files.createDirectories(target.getParent());
        try {
            Files.write(temp, photo.bytes());
            byte[] stored = read(temp);
            if (!WebpCodec.verify(stored).equals(photo.size()) || !Arrays.equals(stored, photo.bytes())) {
                throw new IOException("WebP verification failed: " + path);
            }
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
            return new Stored(path, stored, (long) raw.length);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private byte[] input(RecipeSource source, Job job) throws IOException {
        if (job.path() != null) {
            return read(resolve(job.path()));
        }
        for (String relative : queue.cached(source, job.url())) {
            Path cached = resolve(relative);
            if (Files.isRegularFile(cached)) {
                return read(cached);
            }
        }
        HttpFetcher.Response response;
        try {
            response = http.fetchImage(source, URI.create(job.url()), batch != Batch.DEFAULT);
        } catch (SourceStoppedException e) {
            throw e;
        } catch (IOException | IllegalArgumentException e) {
            throw new InvalidPhoto("Download failed: " + e.getMessage(), e instanceof IOException);
        }
        if (!response.ok()) {
            throw new InvalidPhoto("HTTP " + response.status(), response.status() >= 500 || response.status() == 408);
        }
        return response.body();
    }

    private void checkMedia(Stored file) throws IOException {
        try {
            // The Nginx API limit is 20 requests/s, including /media/.
            Thread.sleep(60);
            var request = HttpRequest.newBuilder(media.resolve(file.path())).timeout(Duration.ofSeconds(15)).build();
            HttpResponse<byte[]> response = verifier.send(request, JdkHttpFetcher.boundedBody(WebpCodec.MAX_BYTES));
            if (response.statusCode() != 200 || !Arrays.equals(response.body(), file.bytes())) {
                throw new IOException("Media check failed: HTTP " + response.statusCode() + " for " + file.path());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Media check interrupted", e);
        }
    }

    private Path resolve(String relative) throws IOException {
        if (!relative.matches("recipes/[a-zA-Z0-9_-]+/(main|step-[0-9]+)(-[0-9a-f-]{36})?[.](jpg|jpeg|png|gif|webp)([.]part)?")) {
            throw new IOException("Unexpected image path: " + relative);
        }
        Path path = root.resolve(relative);
        for (Path part = path; !part.equals(root); part = part.getParent()) {
            if (Files.isSymbolicLink(part)) {
                throw new IOException("Symbolic link in image path");
            }
        }
        return path;
    }

    private byte[] read(Path path) throws IOException {
        if (Files.size(path) > WebpCodec.MAX_BYTES) {
            throw new InvalidPhoto("Image exceeds byte limit", false);
        }
        return Files.readAllBytes(path);
    }

    private void cleanup() throws IOException {
        for (String path : queue.unreferenced()) {
            Files.deleteIfExists(resolve(path));
            queue.cleaned(path);
        }
    }

    private record Stored(String path, byte[] bytes, Long input) {}

    /** Only individual bad inputs consume attempts. Disk, media and database errors stop the batch. */
    private static class InvalidPhoto extends IOException {
        private final boolean retryable;

        InvalidPhoto(String message, boolean retryable) {
            super(message);
            this.retryable = retryable;
        }
    }
}
