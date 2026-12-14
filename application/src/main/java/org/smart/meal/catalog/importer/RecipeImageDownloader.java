package org.smart.meal.catalog.importer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.domain.Recipe;
import org.smart.meal.catalog.domain.RecipeRepository;
import org.smart.meal.catalog.domain.RecipeStep;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Downloads recipe and step photos into the local storage
 * ({@code <dir>/recipes/<code>/main.jpg}, {@code step-<n>.jpg}) and stores relative paths.
 * Only missing images are downloaded; failures are counted and retried on the next run.
 * Downloads happen outside of database transactions.
 */
@Component
public class RecipeImageDownloader {

    private static final Logger log = LoggerFactory.getLogger(RecipeImageDownloader.class);
    private static final Pattern EXTENSION = Pattern.compile("\\.(jpe?g|png|webp|gif)$", Pattern.CASE_INSENSITIVE);
    private static final int MAIN_IMAGE = 0;

    private final RecipeRepository recipes;
    private final HttpFetcher fetcher;
    private final ImageStorageProperties storage;
    private final TransactionTemplate transactions;

    public RecipeImageDownloader(RecipeRepository recipes, HttpFetcher fetcher, ImageStorageProperties storage,
                                 TransactionTemplate transactions) {
        this.recipes = recipes;
        this.fetcher = fetcher;
        this.storage = storage;
        this.transactions = transactions;
    }

    public Report downloadMissing(int maxRecipes) {
        List<UUID> ids = recipes.findIdsWithMissingImages().stream().limit(maxRecipes).toList();
        int downloaded = 0;
        int failed = 0;
        for (UUID id : ids) {
            List<ImageTask> tasks = transactions.execute(tx -> missingImages(recipes.findById(id).orElseThrow()));
            Map<Integer, String> stored = new HashMap<>(); // step number (0 = main image) -> relative path
            for (ImageTask task : tasks) {
                String path = download(task);
                if (path != null) {
                    stored.put(task.stepNumber(), path);
                    downloaded++;
                } else {
                    failed++;
                }
            }
            if (!stored.isEmpty()) {
                transactions.executeWithoutResult(tx -> {
                    Recipe recipe = recipes.findById(id).orElseThrow();
                    if (stored.containsKey(MAIN_IMAGE)) {
                        recipe.setImagePath(stored.get(MAIN_IMAGE));
                    }
                    for (RecipeStep step : recipe.getSteps()) {
                        if (stored.containsKey(step.getNumber())) {
                            step.setImagePath(stored.get(step.getNumber()));
                        }
                    }
                });
            }
        }
        Report report = new Report(ids.size(), downloaded, failed);
        log.info("Image download finished: {}", report);
        return report;
    }

    private static List<ImageTask> missingImages(Recipe recipe) {
        List<ImageTask> tasks = new ArrayList<>();
        if (recipe.getImagePath() == null && recipe.getSourceImageUrl() != null) {
            tasks.add(new ImageTask(recipe.getCode(), MAIN_IMAGE, "main", recipe.getSourceImageUrl()));
        }
        for (RecipeStep step : recipe.getSteps()) {
            if (step.getImagePath() == null && step.getSourceImageUrl() != null) {
                tasks.add(new ImageTask(recipe.getCode(), step.getNumber(), "step-" + step.getNumber(),
                        step.getSourceImageUrl()));
            }
        }
        return tasks;
    }

    /** Returns the stored path relative to the storage root, or {@code null} on failure. */
    private String download(ImageTask task) {
        try {
            HttpFetcher.Response response = fetcher.fetch(URI.create(task.url()));
            if (!response.ok() || response.body().length == 0) {
                log.debug("Image {} returned HTTP {}", task.url(), response.status());
                return null;
            }
            String relative = "recipes/" + task.recipeCode() + "/" + task.name() + extension(task.url());
            Path root = storage.dir().toAbsolutePath().normalize();
            Path target = root.resolve(relative).normalize();
            if (!target.startsWith(root)) {
                throw new IOException("Image path escapes storage directory: " + relative);
            }
            Files.createDirectories(target.getParent());
            Files.write(target, response.body());
            return relative;
        } catch (IOException | IllegalArgumentException e) {
            log.debug("Image {} failed: {}", task.url(), e.toString());
            return null;
        }
    }

    private static String extension(String url) {
        String path = URI.create(url).getPath();
        Matcher m = EXTENSION.matcher(path == null ? "" : path);
        return m.find() ? "." + m.group(1).toLowerCase(Locale.ROOT).replace("jpeg", "jpg") : ".jpg";
    }

    private record ImageTask(String recipeCode, int stepNumber, String name, String url) {
    }

    public record Report(int recipes, int downloaded, int failed) {
    }
}
