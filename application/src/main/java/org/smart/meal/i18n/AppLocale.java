package org.smart.meal.i18n;

import java.util.Locale;

/**
 * Locales supported for data and UI. {@link #EN} is the base locale: codes are English and it is
 * the first fallback when a translation is missing.
 */
public enum AppLocale {

    EN("en"),
    RU("ru");

    public static final AppLocale BASE = EN;

    private final String code;

    AppLocale(String code) {
        this.code = code;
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
        for (AppLocale candidate : values()) {
            if (candidate.code.equalsIgnoreCase(locale.getLanguage())) {
                return candidate;
            }
        }
        return BASE;
    }
}
