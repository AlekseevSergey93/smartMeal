package org.smart.meal.pricing.cost;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Rebuild derived recipe prices after REPARSE without changing any product matches. */
@Component
class RecipePriceCommand implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(RecipePriceCommand.class);
    private final PriceRecalculationService prices;
    private final boolean oneShot;

    RecipePriceCommand(PriceRecalculationService prices,
                       @Value("${smartmeal.catalog.import.exit-on-completion:false}") boolean oneShot) {
        this.prices = prices;
        this.oneShot = oneShot;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!args.containsOption("refresh-recipe-prices")) {
            return;
        }
        if (!oneShot || !args.getOptionValues("refresh-recipe-prices").isEmpty()
                || args.containsOption("smartmeal.catalog.import.stages") || args.containsOption("rematch-products")) {
            throw new IllegalArgumentException("--refresh-recipe-prices requires a separate one-shot importer");
        }
        var result = prices.recalculate();
        log.info("Recipe prices refreshed: {}", result);
    }
}
