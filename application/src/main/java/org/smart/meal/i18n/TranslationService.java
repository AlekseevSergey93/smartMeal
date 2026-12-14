package org.smart.meal.i18n;

import org.smart.meal.i18n.infrastructure.TranslationCache;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Batch translation with a persistent cache keyed by SHA-256 of the source text, so the same string
 * is never sent to the translation engine twice.
 */
@Service
public class TranslationService {

    private final MachineTranslator translator;
    private final TranslationCache cache;

    public TranslationService(MachineTranslator translator, TranslationCache cache) {
        this.translator = translator;
        this.cache = cache;
    }

    /**
     * Translates texts preserving order. Blank texts are returned as-is; texts the engine could not
     * translate come back as {@link Optional#empty()}.
     */
    public List<Optional<String>> translate(List<String> texts, AppLocale from, AppLocale to) {
        if (from == to) {
            return texts.stream().map(Optional::ofNullable).toList();
        }
        List<Optional<String>> result = new ArrayList<>(texts.size());
        // hash -> source text of cache misses, de-duplicated to keep the engine batch small
        Map<String, String> misses = new LinkedHashMap<>();
        List<String> hashes = new ArrayList<>(texts.size());

        for (String text : texts) {
            if (text == null || text.isBlank()) {
                hashes.add(null);
                result.add(Optional.ofNullable(text));
                continue;
            }
            String hash = sha256(text);
            hashes.add(hash);
            Optional<String> cached = cache.find(hash, from, to);
            result.add(cached);
            if (cached.isEmpty()) {
                misses.putIfAbsent(hash, text);
            }
        }

        if (misses.isEmpty()) {
            return result;
        }

        List<String> missHashes = new ArrayList<>(misses.keySet());
        List<Optional<String>> translated = translator.translate(new ArrayList<>(misses.values()), from, to);
        if (translated.size() != missHashes.size()) {
            throw new IllegalStateException("Translator returned " + translated.size()
                    + " results for " + missHashes.size() + " texts");
        }
        Map<String, Optional<String>> byHash = new LinkedHashMap<>();
        for (int i = 0; i < missHashes.size(); i++) {
            String hash = missHashes.get(i);
            Optional<String> value = translated.get(i);
            byHash.put(hash, value);
            value.ifPresent(v -> cache.put(hash, from, to, v));
        }
        for (int i = 0; i < result.size(); i++) {
            String hash = hashes.get(i);
            if (hash != null && result.get(i).isEmpty() && byHash.containsKey(hash)) {
                result.set(i, byHash.get(hash));
            }
        }
        return result;
    }

    static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
