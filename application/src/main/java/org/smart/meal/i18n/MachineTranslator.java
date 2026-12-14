package org.smart.meal.i18n;

import java.util.List;
import java.util.Optional;

/**
 * Port to a machine translation engine (LLM adapter in phase 7).
 * <p>
 * Implementations must return a list of the same size and order as {@code texts};
 * {@link Optional#empty()} means "not translated" and is never cached.
 */
public interface MachineTranslator {

    List<Optional<String>> translate(List<String> texts, AppLocale from, AppLocale to);
}
