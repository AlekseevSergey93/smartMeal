package org.smart.meal.pricing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.smart.meal.pricing.cost.PortionCostComputation;
import org.smart.meal.pricing.cost.PortionCostComputation.Prices;
import org.smart.meal.pricing.cost.RecipeCostCache;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.redis.RedisConnectionFailureException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(OutputCaptureExtension.class)
class RecipeCostQueryTest {

    private static final UUID RECIPE = UUID.randomUUID();
    private static final List<UUID> IDS = List.of(RECIPE);
    private static final Prices PRICES = new Prices(Set.of(), Map.of());

    private final RecipeCostCache cache = mock(RecipeCostCache.class);
    private final PortionCostComputation computation = mock(PortionCostComputation.class);
    private final RecipeCostQuery query = new RecipeCostQuery(cache, computation);

    @Test
    void costsComeFromTheCache() {
        given(cache.find(IDS)).willReturn(Optional.of(Map.of(RECIPE, new BigDecimal("1.20"))));

        assertThat(query.portionCosts(IDS)).containsEntry(RECIPE, new BigDecimal("1.20"));
        verifyNoInteractions(computation);
    }

    @Test
    void unavailableRedisFallsBackToTheDatabaseAndIsLogged(CapturedOutput output) {
        given(cache.find(IDS)).willThrow(new RedisConnectionFailureException("Unable to connect to Redis"));
        given(computation.prices()).willReturn(PRICES);
        given(computation.portionCosts(IDS, PRICES)).willReturn(Map.of(RECIPE, new BigDecimal("2.50")));

        assertThat(query.portionCosts(IDS)).containsEntry(RECIPE, new BigDecimal("2.50"));
        assertThat(output).contains("Redis is unavailable").contains("database");
    }

    @Test
    void emptyCacheFallsBackToTheDatabaseAndIsLogged(CapturedOutput output) {
        given(cache.find(IDS)).willReturn(Optional.empty());
        given(computation.prices()).willReturn(PRICES);
        given(computation.portionCosts(IDS, PRICES)).willReturn(Map.of());

        assertThat(query.portionCosts(IDS)).isEmpty();
        assertThat(output).contains("not filled").contains("database");
    }

    @Test
    void noRecipesNoQueries() {
        assertThat(query.portionCosts(List.of())).isEmpty();
        verifyNoInteractions(cache, computation);
    }
}
