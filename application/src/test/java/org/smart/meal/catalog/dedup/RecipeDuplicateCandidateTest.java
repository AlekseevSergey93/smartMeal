package org.smart.meal.catalog.dedup;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.smart.meal.catalog.domain.RecipeDuplicateCandidate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RecipeDuplicateCandidateTest {

    @ParameterizedTest
    @CsvSource({
            "6864ad56-0000-4000-8000-000000000001, a7a875ea-0000-4000-8000-000000000002",
            "11111111-0000-4000-7000-000000000001, 11111111-0000-4000-8000-000000000002"
    })
    void satisfiesPostgresUuidOrderInEitherDirection(UUID low, UUID high) {
        var forward = new RecipeDuplicateCandidate(low, high, 0.68, 0.83);
        var backward = new RecipeDuplicateCandidate(high, low, 0.68, 0.83);
        assertThat(forward.getRecipeId()).isEqualTo(low);
        assertThat(forward.getCandidateId()).isEqualTo(high);
        assertThat(backward.getRecipeId()).isEqualTo(low);
        assertThat(backward.getCandidateId()).isEqualTo(high);
    }
}
