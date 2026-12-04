package com.ultikits.plugins.mail.i18n;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Test support: reads the module's shipped {@code messages/<code>.yml} catalogues directly, so a
 * test that uses this sees the catalogue text the shipped plugin renders, and a key missing from
 * that catalogue fails loudly instead of silently rendering as the key.
 */
public final class CatalogueText {

    private CatalogueText() {
    }

    /** The catalogue for {@code code} ({@code "en"} or {@code "zh"}) as a key-to-template map. */
    public static Map<String, String> entries(String code) {
        String path = "messages/" + code + ".yml";
        try (InputStream in = com.ultikits.plugins.mail.UltiMail.class.getClassLoader()
                .getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("the module ships no " + path);
            }
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            Map<String, String> entries = new LinkedHashMap<>();
            for (String key : yaml.getKeys(true)) {
                if (yaml.isString(key)) {
                    entries.put(key, yaml.getString(key));
                }
            }
            return Collections.unmodifiableMap(entries);
        } catch (IOException | InvalidConfigurationException e) {
            throw new IllegalStateException("cannot read " + path, e);
        }
    }

    /** The template {@code key} has in {@code code}'s catalogue; fails loudly when the key is missing. */
    public static String text(String code, String key) {
        String text = entries(code).get(key);
        if (text == null) {
            throw new AssertionError("messages/" + code + ".yml has no key " + key);
        }
        return text;
    }
}
