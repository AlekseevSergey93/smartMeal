package org.smart.meal.catalog.domain;

import java.math.BigDecimal;

/**
 * Units found in recipe ingredient lines and how they convert to grams.
 * <ul>
 *     <li>{@link Kind#MASS}: factor is grams per unit;</li>
 *     <li>{@link Kind#VOLUME}: factor is millilitres per unit, grams need the ingredient density;</li>
 *     <li>{@link Kind#COUNT}: grams need the ingredient weight of one piece;</li>
 *     <li>{@link Kind#FIXED}: approximate grams per unit regardless of the ingredient;</li>
 *     <li>{@link Kind#ZERO}: negligible amount (pinch), counted as 0 g;</li>
 *     <li>{@link Kind#UNKNOWN}: size depends on the ingredient (can, package, stalk), weight cannot be derived
 *     from the kind alone.</li>
 * </ul>
 * An ingredient may define its own weight for any unit (garlic head, can of beans, lemon slice); that weight
 * takes precedence over the rules above (see {@code UnitConverter}).
 */
public enum MeasureUnit {

    G(Kind.MASS, "1"),
    KG(Kind.MASS, "1000"),
    MG(Kind.MASS, "0.001"),
    OZ(Kind.MASS, "28.35"),
    LB(Kind.MASS, "453.6"),

    ML(Kind.VOLUME, "1"),
    L(Kind.VOLUME, "1000"),
    TSP(Kind.VOLUME, "5"),
    TBSP(Kind.VOLUME, "15"),
    /** US cup. */
    CUP(Kind.VOLUME, "240"),
    /** Russian "стакан" as used by eda.ru. */
    GLASS(Kind.VOLUME, "200"),
    FL_OZ(Kind.VOLUME, "29.57"),

    PIECE(Kind.COUNT, null),
    CLOVE(Kind.COUNT, null),
    SLICE(Kind.COUNT, null),
    /** Head of onion, cabbage, garlic: one piece unless the ingredient defines its own weight (garlic). */
    HEAD(Kind.COUNT, null),

    BUNCH(Kind.FIXED, "30"),
    SPRIG(Kind.FIXED, "2"),

    PINCH(Kind.ZERO, null),

    CAN(Kind.UNKNOWN, null),
    PACKAGE(Kind.UNKNOWN, null),
    /** Stalk of celery, green onion or lettuce, stem of herbs: only the ingredient's own weight applies. */
    STALK(Kind.UNKNOWN, null);

    public enum Kind { MASS, VOLUME, COUNT, FIXED, ZERO, UNKNOWN }

    private final Kind kind;
    private final BigDecimal factor;

    MeasureUnit(Kind kind, String factor) {
        this.kind = kind;
        this.factor = factor == null ? null : new BigDecimal(factor);
    }

    public Kind kind() {
        return kind;
    }

    /** Grams (MASS, FIXED) or millilitres (VOLUME) per unit; {@code null} for other kinds. */
    public BigDecimal factor() {
        return factor;
    }
}
