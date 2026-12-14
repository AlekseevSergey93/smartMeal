package org.smart.meal.i18n.infrastructure;

import org.smart.meal.i18n.AppLocale;
import org.smart.meal.i18n.MachineTranslator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Temporary translator used until the LLM adapter exists (phase 7): translates nothing, so recipes
 * keep only their source language and the API falls back to it.
 */
@Configuration(proxyBeanMethods = false)
class NoopMachineTranslatorConfig {

    @Bean
    @ConditionalOnMissingBean(MachineTranslator.class)
    MachineTranslator noopMachineTranslator() {
        return new NoopMachineTranslator();
    }

    static final class NoopMachineTranslator implements MachineTranslator {

        @Override
        public List<Optional<String>> translate(List<String> texts, AppLocale from, AppLocale to) {
            return Collections.nCopies(texts.size(), Optional.empty());
        }
    }
}
