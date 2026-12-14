package org.smart.meal.i18n;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Locales of data and UI. {@link #EN} is the base locale: codes are English and it is the first fallback
 * when a translation is missing. {@link #EL} is only a source language (Greek store product names
 * translated to English): data is not translated to it and users cannot choose it.
 */
public enum AppLocale {

    EN("en", true),
    RU("ru", true),
    EL("el", false);

    public static final AppLocale BASE = EN;

    private final String code;
    private final boolean userFacing;

    AppLocale(String code, boolean userFacing) {
        this.code = code;
        this.userFacing = userFacing;
    }

    /** Locales of the UI and of translated content (recipes, ingredients, products). */
    public static List<AppLocale> userFacing() {
        return Arrays.stream(values()).filter(l -> l.userFacing).toList();
    }

    public boolean isUserFacing() {
        return userFacing;
    }

    /** Language code stored in {@code *_i18n.locale} columns. */
    public String code() {
        return code;
    }

    public static AppLocale fromCode(String code) {
        for (AppLocale locale : values()) {
            if (locale.code.equalsIgnoreCase(code)) {
                return locale;
            }
        }
        throw new IllegalArgumentException("Unsupported locale: " + code);
    }

    /** Resolves a request locale (e.g. from Accept-Language); unsupported languages map to {@link #BASE}. */
    public static AppLocale from(Locale locale) {
        if (locale == null) {
            return BASE;
        }
        for (AppLocale candidate : userFacing()) {
            if (candidate.code.equalsIgnoreCase(locale.getLanguage())) {
                return candidate;
            }
        }
        return BASE;
    }
}
