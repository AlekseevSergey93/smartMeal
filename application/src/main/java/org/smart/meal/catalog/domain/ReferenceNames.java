package org.smart.meal.catalog.domain;

import org.smart.meal.i18n.AppLocale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * Localized names of reference data (meal categories, cuisines, tags, equipment, ingredient categories). The tables only
 * change through migrations, so they are loaded once and kept in memory.
 */
@Component
public class ReferenceNames {

    public enum Type { MEAL_CATEGORY, CUISINE, TAG, EQUIPMENT, INGREDIENT_CATEGORY }

    private final JdbcTemplate jdbc;
    private volatile Map<Type, Map<String, Map<String, String>>> names;

    public ReferenceNames(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Name in the requested locale, falling back to the base locale and then to the code. */
    public String name(Type type, Enum<?> code, AppLocale locale) {
        Map<String, String> byLocale = load().getOrDefault(type, Map.of()).getOrDefault(code.name(), Map.of());
        String name = byLocale.get(locale.code());
        if (name == null) {
            name = byLocale.get(AppLocale.BASE.code());
        }
        return name != null ? name : code.name();
    }

    private Map<Type, Map<String, Map<String, String>>> load() {
        Map<Type, Map<String, Map<String, String>>> result = names;
        if (result == null) {
            Map<Type, Map<String, Map<String, String>>> loaded = new HashMap<>();
            jdbc.query("""
                    SELECT 'MEAL_CATEGORY' AS type, meal_category_code AS code, locale, name FROM meal_category_i18n
                    UNION ALL SELECT 'CUISINE', cuisine_code, locale, name FROM cuisine_i18n
                    UNION ALL SELECT 'TAG', tag_code, locale, name FROM tag_i18n
                    UNION ALL SELECT 'EQUIPMENT', equipment_code, locale, name FROM equipment_i18n
                    UNION ALL SELECT 'INGREDIENT_CATEGORY', ingredient_category_code, locale, name
                              FROM ingredient_category_i18n
                    """, rs -> {
                loaded.computeIfAbsent(Type.valueOf(rs.getString("type")), t -> new HashMap<>())
                        .computeIfAbsent(rs.getString("code"), c -> new HashMap<>())
                        .put(rs.getString("locale"), rs.getString("name"));
            });
            names = result = loaded;
        }
        return result;
    }
}
