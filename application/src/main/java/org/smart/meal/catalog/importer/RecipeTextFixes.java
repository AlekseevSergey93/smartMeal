package org.smart.meal.catalog.importer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.catalog.domain.RecipeContent;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Reviewed typo fixes of source texts, keyed by recipe URL. Applied to parsed content on every PARSE and REPARSE,
 * so a fixed text is not reverted and its translations are kept. tools/manual-translation/translate.py writes the
 * file and applies the same fixes to an existing database.
 */
final class RecipeTextFixes {
    private static final Logger log = LoggerFactory.getLogger(RecipeTextFixes.class);
    private static final String RESOURCE = "/recipe-text-fixes.tsv";
    private static final Pattern FIELD = Pattern.compile("title|description|step:[1-9]\\d*");

    private record Fix(String field, String oldText, String newText) {}

    private static final RecipeTextFixes DEFAULT = load(Objects.requireNonNull(
            RecipeTextFixes.class.getResourceAsStream(RESOURCE), RESOURCE));

    private final Map<String, List<Fix>> byUrl;

    private RecipeTextFixes(Map<String, List<Fix>> byUrl) {
        this.byUrl = byUrl;
    }

    static RecipeContent apply(String sourceUrl, RecipeContent content) {
        return DEFAULT.fix(sourceUrl, content);
    }

    /** Fixes in file order; a fragment is replaced only where it occurs exactly once, otherwise it is skipped. */
    RecipeContent fix(String sourceUrl, RecipeContent content) {
        List<Fix> fixes = byUrl.get(sourceUrl);
        if (fixes == null) {
            return content;
        }
        String title = content.title();
        String description = content.description();
        List<RecipeContent.StepContent> steps = new ArrayList<>(content.steps());
        for (Fix fix : fixes) {
            if (fix.field().equals("title")) {
                title = replaceOnce(sourceUrl, fix, title);
            } else if (fix.field().equals("description")) {
                description = replaceOnce(sourceUrl, fix, description);
            } else {
                int index = Integer.parseInt(fix.field().substring("step:".length())) - 1;
                if (index < steps.size()) {
                    RecipeContent.StepContent step = steps.get(index);
                    steps.set(index, new RecipeContent.StepContent(replaceOnce(sourceUrl, fix, step.text()),
                            step.durationMin(), step.imageUrl()));
                } else {
                    log.warn("Text fix skipped, no {} in {}", fix.field(), sourceUrl);
                }
            }
        }
        return new RecipeContent(title, description, content.servings(), content.cookTimeMin(), content.difficulty(),
                content.cuisine(), content.mealCategory(), content.sourceImageUrl(), content.sourceKcal(),
                content.sourceKeywords(), content.ingredients(), List.copyOf(steps), content.equipment());
    }

    private static String replaceOnce(String sourceUrl, Fix fix, String text) {
        int at = text == null ? -1 : text.indexOf(fix.oldText());
        if (at < 0 || text.indexOf(fix.oldText(), at + 1) >= 0) {
            // the source text changed since the fix was reviewed
            log.warn("Text fix skipped, fragment not found once in {} of {}", fix.field(), sourceUrl);
            return text;
        }
        return text.substring(0, at) + fix.newText() + text.substring(at + fix.oldText().length());
    }

    static RecipeTextFixes load(java.io.InputStream stream) {
        return parse(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }

    static RecipeTextFixes parse(Reader source) {
        Map<String, List<Fix>> byUrl = new HashMap<>();
        try (var reader = new BufferedReader(source)) {
            for (String line; (line = reader.readLine()) != null; ) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] fields = line.split("\t", -1);
                if (fields.length != 4 || java.util.Arrays.stream(fields).anyMatch(String::isEmpty)
                        || !FIELD.matcher(fields[1]).matches()) {
                    throw new IllegalStateException("Invalid recipe text fix: " + line);
                }
                Fix fix = new Fix(fields[1], unescape(fields[2], line), unescape(fields[3], line));
                if (fix.newText().contains(fix.oldText())) {
                    throw new IllegalStateException("Recipe text fix is not idempotent: " + line);
                }
                byUrl.computeIfAbsent(fields[0], url -> new ArrayList<>()).add(fix);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        byUrl.replaceAll((url, fixes) -> List.copyOf(fixes));
        return new RecipeTextFixes(Map.copyOf(byUrl));
    }

    /** {@code \\}, {@code \t}, {@code \n} and {@code \r}, as translate.py writes them. */
    private static String unescape(String value, String line) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (++i == value.length()) {
                throw new IllegalStateException("Invalid escape in recipe text fix: " + line);
            }
            out.append(switch (value.charAt(i)) {
                case '\\' -> '\\';
                case 't' -> '\t';
                case 'n' -> '\n';
                case 'r' -> '\r';
                default -> throw new IllegalStateException("Invalid escape in recipe text fix: " + line);
            });
        }
        return out.toString();
    }
}
