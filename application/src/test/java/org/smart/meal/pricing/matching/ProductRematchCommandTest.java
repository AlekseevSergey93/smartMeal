package org.smart.meal.pricing.matching;

import org.junit.jupiter.api.Test;
import org.smart.meal.pricing.PricingAdminService;
import org.springframework.boot.DefaultApplicationArguments;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class ProductRematchCommandTest {

    private final PricingAdminService admin = mock(PricingAdminService.class);
    private final ProductRematchCommand command = new ProductRematchCommand(admin, true);

    @Test
    void noRematchOnNormalStartOrImport() {
        command.run(new DefaultApplicationArguments());
        command.run(new DefaultApplicationArguments("--smartmeal.catalog.import.stages=MATCHING_REPORT"));
        assertThatIllegalStateException().isThrownBy(() -> new ProductRematchCommand(admin, false)
                .run(new DefaultApplicationArguments("--rematch-products=ALL")));
        verifyNoInteractions(admin);
    }

    @Test
    void rejectsMissingOrAmbiguousScope() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                command.run(new DefaultApplicationArguments("--rematch-products")));
        assertThatIllegalArgumentException().isThrownBy(() ->
                command.run(new DefaultApplicationArguments("--rematch-products=  ")));
        assertThatIllegalArgumentException().isThrownBy(() ->
                command.run(new DefaultApplicationArguments("--rematch-products=METRO", "--rematch-products=ALL")));
        verifyNoInteractions(admin);
    }

    @Test
    void onlyExplicitAllSelectsEveryStore() {
        command.run(new DefaultApplicationArguments("--rematch-products=METRO"));
        verify(admin).rematchProducts("METRO");
        command.run(new DefaultApplicationArguments("--rematch-products=ALL"));
        verify(admin).rematchProducts(null);
    }
}
