package org.smart.meal.catalog.importer;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.file.Path;

/**
 * Local storage of recipe photos, served under {@code /media/**}.
 *
 * @param dir root directory of stored images
 */
@ConfigurationProperties(prefix = "smartmeal.catalog.images")
public record ImageStorageProperties(@DefaultValue("./data/images") Path dir) {
}
