package org.smart.meal.pricing.matching;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.pricing.PricingAdminService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

/** Explicit operator command in the one-shot importer. Never triggered by application configuration alone. */
@Component
class ProductRematchCommand implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ProductRematchCommand.class);
    private static final String OPTION = "rematch-products";
    private final PricingAdminService admin;
    private final boolean oneShot;

    ProductRematchCommand(PricingAdminService admin,
                          @Value("${smartmeal.catalog.import.exit-on-completion:false}") boolean oneShot) {
        this.admin = admin;
        this.oneShot = oneShot;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<String> values = args.getOptionValues(OPTION);
        if (values == null) {
            return;
        }
        if (!oneShot) {
            throw new IllegalStateException("--rematch-products requires a one-shot importer");
        }
        if (values.size() != 1 || values.getFirst().isBlank()) {
            throw new IllegalArgumentException("Expected --rematch-products=STORE_CODE or --rematch-products=ALL");
        }
        String scope = values.getFirst().strip();
        var result = admin.rematchProducts("ALL".equals(scope) ? null : scope);
        log.info("Product rematch [{}] completed: {}", scope, result);
    }
}
