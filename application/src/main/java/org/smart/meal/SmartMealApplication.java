package org.smart.meal;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication
@ConfigurationPropertiesScan
// @ApplicationModuleListener is @Async: module event listeners run after commit, off the request thread (ADR-9)
@EnableAsync
public class SmartMealApplication {

    public static void main(String[] args) {
        var context = SpringApplication.run(SmartMealApplication.class, args);
        if (context.getEnvironment().getProperty("smartmeal.catalog.import.exit-on-completion", Boolean.class, false)) {
            int exitCode = SpringApplication.exit(context);
            if (exitCode != 0) {
                System.exit(exitCode);
            }
        }
    }
}
