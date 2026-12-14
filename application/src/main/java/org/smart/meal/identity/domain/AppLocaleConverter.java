package org.smart.meal.identity.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.smart.meal.i18n.AppLocale;

/** Stores {@link AppLocale} as its language code ({@code en}, {@code ru}). */
@Converter
class AppLocaleConverter implements AttributeConverter<AppLocale, String> {

    @Override
    public String convertToDatabaseColumn(AppLocale locale) {
        return locale == null ? null : locale.code();
    }

    @Override
    public AppLocale convertToEntityAttribute(String code) {
        return code == null ? null : AppLocale.fromCode(code);
    }
}
