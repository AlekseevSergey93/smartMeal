package org.smart.meal.nutrition.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import org.smart.meal.nutrition.FoodDataUnavailableException;
import org.smart.meal.nutrition.FoodNutrients;
import org.smart.meal.nutrition.FoodNutrientsSource;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Optional;

/** {@link FoodNutrientsSource} backed by the USDA FoodData Central REST API. */
@Component
class FdcFoodNutrientsSource implements FoodNutrientsSource {

    private static final int SEARCH_PAGE_SIZE = 5;

    private final RestClient restClient;
    private final FdcProperties properties;
    private long lastRequestAt;

    FdcFoodNutrientsSource(RestClient.Builder builder, FdcProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.timeout());
        requestFactory.setReadTimeout(properties.timeout());
        this.restClient = builder.baseUrl(properties.baseUrl()).requestFactory(requestFactory).build();
        this.properties = properties;
    }

    @Override
    public Optional<FoodNutrients> findById(String sourceId) {
        try {
            JsonNode food = call(() -> restClient.get()
                    .uri(uri -> uri.path("/food/{id}").queryParam("api_key", properties.apiKey()).build(sourceId))
                    .retrieve()
                    .body(JsonNode.class));
            return food == null ? Optional.empty() : FdcNutrientMapper.map(food);
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<FoodNutrients> search(String query) {
        JsonNode response = call(() -> restClient.get()
                .uri(uri -> uri.path("/foods/search")
                        .queryParam("api_key", properties.apiKey())
                        .queryParam("query", query)
                        .queryParam("dataType", properties.dataTypes())
                        .queryParam("pageSize", SEARCH_PAGE_SIZE)
                        .build())
                .retrieve()
                .body(JsonNode.class));
        if (response == null) {
            return Optional.empty();
        }
        for (JsonNode food : response.path("foods")) {
            Optional<FoodNutrients> mapped = FdcNutrientMapper.map(food);
            if (mapped.isPresent()) {
                return mapped;
            }
        }
        return Optional.empty();
    }

    private JsonNode call(java.util.function.Supplier<JsonNode> request) {
        throttle();
        try {
            return request.get();
        } catch (HttpClientErrorException.NotFound e) {
            throw e;
        } catch (RestClientException e) {
            throw new FoodDataUnavailableException("FoodData Central request failed: " + e.getMessage(), e);
        }
    }

    /** Keeps a minimal interval between requests to respect the API rate limit. */
    private synchronized void throttle() {
        long intervalMs = properties.requestInterval().toMillis();
        long waitMs = lastRequestAt + intervalMs - System.currentTimeMillis();
        if (waitMs > 0) {
            try {
                Thread.sleep(waitMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new FoodDataUnavailableException("Interrupted while throttling FDC requests", e);
            }
        }
        lastRequestAt = System.currentTimeMillis();
    }
}
