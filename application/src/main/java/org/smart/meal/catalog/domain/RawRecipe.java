package org.smart.meal.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.smart.meal.catalog.RecipeSource;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Raw data of a crawled recipe page: the schema.org/Recipe JSON-LD node. Lets the pipeline re-parse
 * recipes without crawling the site again.
 */
@Getter
@Entity
@Table(name = "raw_recipe")
public class RawRecipe {

    public enum Status {
        /** Page downloaded, JSON-LD stored, waiting to be parsed. */
        FETCHED,
        /** Page has no schema.org/Recipe JSON-LD; not fetched again. */
        NO_RECIPE,
        /** Download failed; retried on the next crawl. */
        FETCH_FAILED,
        PARSED,
        PARSE_FAILED
    }

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private RecipeSource source;

    @Column(nullable = false, updatable = false)
    private String url;

    @Column(name = "pilot_id")
    private String pilotId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String payload;

    @Column(name = "http_status")
    private Integer httpStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    private String error;

    @Column(name = "recipe_id")
    private UUID recipeId;

    @Column(name = "fetched_at", nullable = false)
    private OffsetDateTime fetchedAt;

    @Column(name = "parsed_at")
    private OffsetDateTime parsedAt;

    protected RawRecipe() {
    }

    public RawRecipe(RecipeSource source, String url) {
        this.id = UUID.randomUUID();
        this.source = source;
        this.url = url;
        this.status = Status.FETCH_FAILED;
        this.fetchedAt = OffsetDateTime.now();
    }

    public void assignPilot(String pilotId) {
        this.pilotId = pilotId;
    }

    public void fetched(int httpStatus, String jsonLdPayload) {
        this.httpStatus = httpStatus;
        this.payload = jsonLdPayload;
        this.status = Status.FETCHED;
        this.error = null;
        this.fetchedAt = OffsetDateTime.now();
    }

    public void noRecipe(int httpStatus) {
        this.httpStatus = httpStatus;
        this.payload = null;
        this.status = Status.NO_RECIPE;
        this.error = null;
        this.fetchedAt = OffsetDateTime.now();
    }

    public void fetchFailed(Integer httpStatus, String error) {
        this.httpStatus = httpStatus;
        this.status = Status.FETCH_FAILED;
        this.error = error;
        this.fetchedAt = OffsetDateTime.now();
    }

    public void parsed(UUID recipeId) {
        this.recipeId = recipeId;
        this.status = Status.PARSED;
        this.error = null;
        this.parsedAt = OffsetDateTime.now();
    }

    public void parseFailed(String error) {
        this.status = Status.PARSE_FAILED;
        this.error = error;
        this.parsedAt = OffsetDateTime.now();
    }
}
