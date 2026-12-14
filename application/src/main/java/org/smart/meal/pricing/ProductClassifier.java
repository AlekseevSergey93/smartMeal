package org.smart.meal.pricing;

import java.util.List;
import java.util.Optional;

/**
 * Port to a classifier of store products (LLM adapter in phase 7): product name (English when translated)
 * → canonical ingredient code and confidence 0..1.
 * <p>
 * Implementations must return a list of the same size and order as {@code productNames};
 * {@link Optional#empty()} means "no idea".
 */
public interface ProductClassifier {

    List<Optional<Classification>> classify(List<String> productNames);

    record Classification(String ingredientCode, double confidence) {
    }
}
