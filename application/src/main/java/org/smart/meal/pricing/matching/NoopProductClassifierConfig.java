package org.smart.meal.pricing.matching;

import org.smart.meal.pricing.ProductClassifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Temporary classifier until the LLM adapter exists (phase 7): knows nothing, so products the dictionary
 * rules are not sure about go to manual moderation.
 */
@Configuration(proxyBeanMethods = false)
class NoopProductClassifierConfig {

    @Bean
    @ConditionalOnMissingBean(ProductClassifier.class)
    ProductClassifier noopProductClassifier() {
        return names -> Collections.nCopies(names.size(), Optional.empty());
    }
}
