package org.smart.meal.catalog.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import lombok.Getter;
import org.smart.meal.i18n.AppLocale;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Cooking step of a recipe; numbers start at 1 and are continuous within the recipe. */
@Getter
@Entity
@Table(name = "recipe_step")
public class RecipeStep {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipe_id", nullable = false)
    private Recipe recipe;

    @Column(nullable = false)
    private int number;

    @Column(name = "duration_min")
    private Integer durationMin;

    @Column(name = "image_path")
    private String imagePath;

    @Column(name = "source_image_url")
    private String sourceImageUrl;

    @ElementCollection
    @CollectionTable(name = "recipe_step_i18n", joinColumns = @JoinColumn(name = "step_id"))
    @MapKeyColumn(name = "locale")
    @Column(name = "text", nullable = false)
    private Map<String, String> texts = new HashMap<>();

    protected RecipeStep() {
    }

    RecipeStep(Recipe recipe, int number) {
        this.id = UUID.randomUUID();
        this.recipe = recipe;
        this.number = number;
    }

    void update(AppLocale sourceLocale, String text, Integer durationMin, String sourceImageUrl) {
        if (!text.equals(texts.get(sourceLocale.code()))) {
            // source text changed: translations of the old text are stale
            texts.clear();
            texts.put(sourceLocale.code(), text);
        }
        this.durationMin = durationMin;
        if (sourceImageUrl == null || !sourceImageUrl.equals(this.sourceImageUrl)) {
            this.imagePath = null;
        }
        this.sourceImageUrl = sourceImageUrl;
    }

    public Optional<String> text(AppLocale locale) {
        return Optional.ofNullable(texts.get(locale.code()));
    }

    public void putText(AppLocale locale, String text) {
        texts.put(locale.code(), text);
    }

    public void setImagePath(String imagePath) {
        this.imagePath = imagePath;
    }
}
