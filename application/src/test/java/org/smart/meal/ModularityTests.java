package org.smart.meal;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

class ModularityTests {

    private final ApplicationModules modules = ApplicationModules.of(SmartMealApplication.class);

    @Test
    void verifiesModuleBoundaries() {
        modules.verify();
    }
}
