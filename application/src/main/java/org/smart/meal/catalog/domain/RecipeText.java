package org.smart.meal.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Localized title and description of a recipe ({@code recipe_i18n}). */
@Embeddable
public class RecipeText {

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "description")
    private String description;

    protected RecipeText() {
    }

    public RecipeText(String title, String description) {
        this.title = title;
        this.description = description;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }
}
