package org.smart.meal.i18n.infrastructure;

import org.smart.meal.i18n.AppLocale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

/** Persistent translation cache ({@code translation_cache}). */
@Repository
public class TranslationCache {

    private final JdbcTemplate jdbc;

    public TranslationCache(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<String> find(String sourceHash, AppLocale from, AppLocale to) {
        return jdbc.query("""
                        SELECT translated_text FROM translation_cache
                        WHERE source_hash = ? AND source_locale = ? AND target_locale = ?
                        """,
                (rs, i) -> rs.getString(1),
                sourceHash, from.code(), to.code()).stream().findFirst();
    }

    public void put(String sourceHash, AppLocale from, AppLocale to, String translated) {
        jdbc.update("""
                        INSERT INTO translation_cache (source_hash, source_locale, target_locale, translated_text, created_at)
                        VALUES (?, ?, ?, ?, ?)
                        ON CONFLICT DO NOTHING
                        """,
                sourceHash, from.code(), to.code(), translated, OffsetDateTime.now());
    }
}
