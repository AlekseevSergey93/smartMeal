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
        SpringApplication.run(SmartMealApplication.class, args);
    }
}
