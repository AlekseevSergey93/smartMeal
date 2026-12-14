package org.smart.meal.catalog.web;

import org.smart.meal.catalog.importer.ImageStorageProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Serves locally stored recipe photos under {@code /media/**}. */
@Configuration(proxyBeanMethods = false)
class MediaResourceConfig implements WebMvcConfigurer {

    private final ImageStorageProperties storage;

    MediaResourceConfig(ImageStorageProperties storage) {
        this.storage = storage;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = storage.dir().toAbsolutePath().normalize().toUri().toString();
        registry.addResourceHandler("/media/**")
                .addResourceLocations(location.endsWith("/") ? location : location + "/");
    }
}
