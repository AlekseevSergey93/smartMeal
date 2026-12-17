package org.smart.meal.catalog.importer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.RecipeSource;
import org.smart.meal.catalog.domain.Recipe;
import org.smart.meal.catalog.domain.RecipeRepository;
import org.smart.meal.catalog.domain.RecipeStep;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Downloads outside of transactions. A missing step image does not select a recipe in cover-only mode. */
@Component
public class RecipeImageDownloader {
    private static final Logger log = LoggerFactory.getLogger(RecipeImageDownloader.class);
    private static final int MAIN_IMAGE = 0;

    private final RecipeRepository recipes;
    private final SourceHttpClient http;
    private final Path root;
    private final CatalogImportProperties.Images images;
    private final TransactionTemplate transactions;

    RecipeImageDownloader(RecipeRepository recipes, SourceHttpClient http, ImageStorageProperties storage,
                          CatalogImportProperties properties, TransactionTemplate transactions) {
        this.recipes = recipes;
        this.http = http;
        this.root = storage.dir().toAbsolutePath().normalize();
        this.images = properties.images();
        this.transactions = transactions;
    }

    public Report downloadMissing(RecipeSource source, int maxRecipes) throws IOException {
        List<UUID> ids = recipes.findIdsWithMissingImages(source, images.main(), images.steps(),
                PageRequest.of(0, maxRecipes));
        int downloaded = 0;
        int reused = 0;
        int failed = 0;
        long bytes = 0;
        long start = System.nanoTime();
        log.info("{}: {} recipes with missing images", source, ids.size());
        for (UUID id : ids) {
            List<ImageTask> tasks = transactions.execute(tx -> missingImages(recipes.findById(id).orElseThrow()));
            for (ImageTask task : tasks) {
                Stored file;
                try {
                    file = download(source, task);
                } catch (SourceStoppedException e) {
                    throw e;
                } catch (IOException | IllegalArgumentException e) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new IOException("Image import interrupted", e);
                    }
                    log.warn("{} image for {} failed: {}", source, task.code(), e.getMessage());
                    failed++;
                    continue;
                }
                transactions.executeWithoutResult(tx -> {
                    Recipe recipe = recipes.findById(id).orElseThrow();
                    if (task.number() == MAIN_IMAGE) {
                        if (task.url().equals(recipe.getSourceImageUrl())) {
                            recipe.setImagePath(file.path());
                        }
                    } else {
                        recipe.getSteps().stream().filter(s -> s.getNumber() == task.number()
                                        && task.url().equals(s.getSourceImageUrl()))
                                .findFirst().ifPresent(s -> s.setImagePath(file.path()));
                    }
                });
                if (file.reused()) {
                    reused++;
                } else {
                    downloaded++;
                    bytes += file.size();
                }
                if ((downloaded + reused) % 25 == 0) {
                    log.info("{} images: downloaded={}, reused={}, failed={}", source, downloaded, reused, failed);
                }
            }
        }
        Report report = new Report(ids.size(), downloaded, reused, failed, bytes);
        log.info("{} images finished in {} s: {}", source, (System.nanoTime() - start) / 1_000_000_000, report);
        return report;
    }

    private List<ImageTask> missingImages(Recipe recipe) {
        List<ImageTask> tasks = new ArrayList<>();
        if (images.main() && recipe.getImagePath() == null && recipe.getSourceImageUrl() != null
                && !EdaRuParser.isPlaceholder(recipe.getSourceImageUrl())) {
            tasks.add(new ImageTask(recipe.getCode(), MAIN_IMAGE, "main", recipe.getSourceImageUrl()));
        }
        if (images.steps()) {
            for (RecipeStep step : recipe.getSteps()) {
                if (step.getImagePath() == null && step.getSourceImageUrl() != null) {
                    tasks.add(new ImageTask(recipe.getCode(), step.getNumber(), "step-" + step.getNumber(),
                            step.getSourceImageUrl()));
                }
            }
        }
        return tasks;
    }

    private Stored download(RecipeSource source, ImageTask task) throws IOException {
        if (task.number() == MAIN_IMAGE) {
            for (String relative : recipes.findStoredCovers(source, task.url())) {
                Path cached = root.resolve(relative).normalize();
                if (cached.startsWith(root) && Files.isRegularFile(cached)) {
                    // Keep independent recipe paths so that replacing one cover cannot change another.
                    return store(task, Files.readAllBytes(cached), true);
                }
            }
        }
        var response = http.fetch(source, URI.create(task.url()));
        if (!response.ok()) {
            throw new IOException("HTTP " + response.status());
        }
        return store(task, response.body(), false);
    }

    private Stored store(ImageTask task, byte[] bytes, boolean reused) throws IOException {
        String relative = "recipes/" + task.code() + "/" + task.name() + extension(bytes);
        Path target = root.resolve(relative).normalize();
        if (!target.startsWith(root)) {
            throw new IOException("Image path outside storage");
        }
        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), "image-", ".part");
        try {
            Files.write(temp, bytes);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
        return new Stored(relative, bytes.length, reused);
    }

    /** Reject HTML responses and truncated files even when their Content-Type claims to be an image. */
    static String extension(byte[] bytes) throws IOException {
        if (bytes.length >= 30 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F') {
            ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            if (data.getInt(4) == bytes.length - 8 && data.getInt(8) == 0x50424557 // WEBP
                    && data.getInt(16) > 0 && data.getInt(16) <= bytes.length - 20
                    && bytes[12] == 'V' && bytes[13] == 'P' && bytes[14] == '8') {
                return ".webp";
            }
        }
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) {
                throw new IOException("Invalid image data");
            }
            var reader = readers.next();
            try {
                String extension = switch (reader.getFormatName().toLowerCase(Locale.ROOT)) {
                    case "jpeg", "jpg" -> ".jpg";
                    case "png" -> ".png";
                    case "gif" -> ".gif";
                    default -> throw new IOException("Unsupported image format");
                };
                reader.setInput(stream);
                if ((long) reader.getWidth(0) * reader.getHeight(0) > 40_000_000L) {
                    throw new IOException("Image too large");
                }
                reader.read(0);
                return extension;
            } finally {
                reader.dispose();
            }
        }
    }

    private record ImageTask(String code, int number, String name, String url) {
    }

    private record Stored(String path, long size, boolean reused) {
    }

    public record Report(int recipes, int downloaded, int reused, int failed, long bytes) {
    }
}
