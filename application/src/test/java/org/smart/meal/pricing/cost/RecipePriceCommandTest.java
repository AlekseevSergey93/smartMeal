package org.smart.meal.pricing.cost;

import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class RecipePriceCommandTest {
    @Test
    void refreshRequiresAnExplicitSeparateImporterRun() {
        var prices = mock(PriceRecalculationService.class);
        var command = new RecipePriceCommand(prices, true);
        String flag = "--refresh-recipe-prices";
        command.run(new DefaultApplicationArguments());
        assertThatThrownBy(() -> new RecipePriceCommand(prices, false).run(new DefaultApplicationArguments(flag)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> command.run(new DefaultApplicationArguments(flag, "--rematch-products=ALL")))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(prices);
        command.run(new DefaultApplicationArguments(flag));
        verify(prices).recalculate();
    }
}
