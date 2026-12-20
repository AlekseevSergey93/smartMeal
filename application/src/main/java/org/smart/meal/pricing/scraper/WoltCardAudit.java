package org.smart.meal.pricing.scraper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Optional pilot sample. Keep only the inputs needed to verify the snapshot independently. */
@Component
public class WoltCardAudit {

    private static final Logger log = LoggerFactory.getLogger(WoltCardAudit.class);
    private record Selection(LocalDate through, Map<String, Set<String>> cards) {
        Selection {
            Objects.requireNonNull(through);
            cards = Map.copyOf(cards);
        }
    }

    private final Path directory;
    private final Selection selection;

    WoltCardAudit(ObjectMapper json, @Value("${smartmeal.pricing.wolt-audit-dir:}") String directory)
            throws IOException {
        this.directory = Path.of(directory);
        selection = directory.isBlank() ? null
                : json.readValue(this.directory.resolve("targets.json").toFile(), Selection.class);
    }

    public Sample forNight(LocalDate night, String venue, UUID runId) {
        if (selection == null || night.isAfter(selection.through()) || !selection.cards().containsKey(venue)) {
            return Sample.NONE;
        }
        Set<String> ids = selection.cards().get(venue);
        Path file = directory.resolve(runId + ".jsonl");
        return (id, item, decision) -> {
            if (!ids.contains(id)) {
                return;
            }
            JsonNode weight = item.path("sell_by_weight_config");
            var row = JsonNodeFactory.instance.objectNode().put("id", id).put("decision", decision)
                    .put("disabled", item.hasNonNull("disabled_info"));
            for (String field : Set.of("price", "original_price", "is_wolt_plus_only", "purchasable_balance")) {
                row.put(field, item.path(field).asText(null));
            }
            row.put("price_per_kg", weight.path("price_per_kg").asText(null));
            row.put("grams_per_step", weight.path("grams_per_step").asText(null));
            row.put("end_date", item.path("item_price_discount_validity_period").path("end_date").asText(null));
            try {
                Files.writeString(file, row + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                log.warn("Cannot save Wolt audit sample for run {} ({})", runId, e.getClass().getSimpleName());
            }
        };
    }

    @FunctionalInterface
    public interface Sample {
        Sample NONE = (id, item, decision) -> {};
        void record(String id, JsonNode item, String decision);
    }
}
