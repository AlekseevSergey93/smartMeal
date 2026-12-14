package org.smart.meal;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class SmartMealApplication {

    public static void main(String[] args) {
        SpringApplication.run(SmartMealApplication.class, args);
    }
}
