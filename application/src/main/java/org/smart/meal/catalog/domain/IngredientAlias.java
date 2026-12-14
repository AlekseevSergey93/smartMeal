package org.smart.meal.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.util.Objects;

/** Synonym used to match ingredient lines of recipes with a canonical ingredient. */
@Embeddable
public class IngredientAlias {

    @Column(name = "locale", nullable = false)
    private String locale;

    @Column(name = "alias", nullable = false)
    private String alias;

    protected IngredientAlias() {
    }

    public IngredientAlias(String locale, String alias) {
        this.locale = locale;
        this.alias = alias;
    }

    public String getLocale() {
        return locale;
    }

    public String getAlias() {
        return alias;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof IngredientAlias other && locale.equals(other.locale) && alias.equals(other.alias);
    }

    @Override
    public int hashCode() {
        return Objects.hash(locale, alias);
    }
}
