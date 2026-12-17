package org.smart.meal.catalog.importer;

import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Optional;

/**
 * Finds the schema.org/Recipe node in the JSON-LD blocks of an HTML page. The node may be a
 * top-level object, an element of a top-level array or of an {@code @graph} (eda.ru).
 */
@Component
public class JsonLdRecipeExtractor {

    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS)
            .enable(JsonReadFeature.ALLOW_TRAILING_COMMA)
            .build();

    public Optional<JsonNode> extract(String html) {
        for (Element script : Jsoup.parse(html).select("script[type=application/ld+json]")) {
            JsonNode root;
            try {
                root = MAPPER.readTree(script.data());
            } catch (Exception e) {
                continue; // malformed block: other blocks may still contain the recipe
            }
            Optional<JsonNode> recipe = findRecipe(root);
            if (recipe.isPresent()) {
                return recipe;
            }
        }
        return Optional.empty();
    }

    public Optional<JsonNode> extractJson(String json) throws IOException {
        return findRecipe(MAPPER.readTree(json));
    }

    private static Optional<JsonNode> findRecipe(JsonNode node) {
        if (node == null) {
            return Optional.empty();
        }
        if (node.isArray()) {
            for (JsonNode element : node) {
                Optional<JsonNode> found = findRecipe(element);
                if (found.isPresent()) {
                    return found;
                }
            }
            return Optional.empty();
        }
        if (!node.isObject()) {
            return Optional.empty();
        }
        if (isRecipe(node.get("@type"))) {
            return Optional.of(node);
        }
        return findRecipe(node.get("@graph"));
    }

    private static boolean isRecipe(JsonNode type) {
        if (type == null) {
            return false;
        }
        if (type.isArray()) {
            for (JsonNode t : type) {
                if ("Recipe".equals(t.asText())) {
                    return true;
                }
            }
            return false;
        }
        return "Recipe".equals(type.asText());
    }
}
