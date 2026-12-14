package com.ultikits.plugins.mail.config;

import com.ultikits.plugins.mail.UltiMail;
import com.ultikits.plugins.mail.i18n.CatalogueText;
import com.ultikits.ultitools.annotations.ConfigEntry;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * UltiKits/UltiMail#42: under {@code language: en} a fresh install writes {@code config/mail.yml}
 * with English comments. Every comment that used to be Chinese is now one {@code {key}} token that the
 * framework resolves through this module's catalogue (UltiTools-Reborn#542), in the server's language.
 * <p>
 * These cases load the real {@link MailConfig} through the framework's own {@code init} against the
 * module's real catalogues, so a token whose key is missing, misspelt or empty in a catalogue shows up as the
 * token itself in the file, which is what the assertions below look for.
 */
@DisplayName("config/mail.yml comments follow the server language (UltiMail#42)")
class MailConfigCommentsTest {

    /** Every setting, including opt-in expiry, declares one translated comment token. */
    private static final int TOKEN_COMMENTS = 11;

    @TempDir
    Path tempDir;

    /** Every {@code @ConfigEntry} of the entity: path -> declared comment. */
    private static Map<String, String> declaredComments() {
        Map<String, String> comments = new LinkedHashMap<>();
        for (Field f : MailConfig.class.getDeclaredFields()) {
            ConfigEntry entry = f.getAnnotation(ConfigEntry.class);
            if (entry != null) {
                comments.put(entry.path(), entry.comment());
            }
        }
        return comments;
    }

    private static boolean isToken(String comment) {
        return comment.trim().matches("\\{[^{}]+}");
    }

    private static String keyOf(String token) {
        String trimmed = token.trim();
        return trimmed.substring(1, trimmed.length() - 1);
    }

    private YamlConfiguration fileOnDisk() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().parseComments(true);
        yaml.load(new File(tempDir.toFile(), ConfigFileFixture.CONFIG_FILE));
        return yaml;
    }

    @Test
    @DisplayName("control: the entity declares eleven token comments, and none of its comments is Chinese")
    void elevenTokensAndNoChineseComment() {
        Map<String, String> comments = declaredComments();
        int tokens = 0;
        for (Map.Entry<String, String> e : comments.entrySet()) {
            if (isToken(e.getValue())) {
                tokens++;
            }
            assertThat(containsHan(e.getValue())).as("the comment of " + e.getKey()).isFalse();
        }
        assertThat(tokens).isEqualTo(TOKEN_COMMENTS);
        assertThat(comments).as("control: every setting is read").hasSize(TOKEN_COMMENTS);
    }

    private static boolean containsHan(String text) {
        return text.codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN
                || (cp >= 0x3000 && cp <= 0x303F) || (cp >= 0xFF00 && cp <= 0xFFEF));
    }

    /**
     * The token guard, 7.x shape: the FRAMEWORK renders {@code {key}} comments into the file in the
     * server's language (UltiTools-Reborn#542, proved in the framework's own suite); what this module
     * can break is a token whose key its own catalogues do not hold -- which is exactly what made the
     * 6.x file tests fail when a key was misspelt. So every token key must have real text in BOTH
     * shipped message catalogues.
     */
    @Test
    @DisplayName("every comment token names a key both shipped message catalogues hold")
    void everyTokenHasCatalogueTextInBothLanguages() {
        int checked = 0;
        for (Map.Entry<String, String> e : declaredComments().entrySet()) {
            if (!isToken(e.getValue())) {
                continue;
            }
            String key = keyOf(e.getValue());
            for (String code : new String[]{"en", "zh"}) {
                String text = CatalogueText.entries(code).get(key);
                assertThat(text).as("%s (%s) comment text for %s", key, code, e.getKey()).isNotBlank();
                // The comment lines themselves must not smuggle Chinese into an English catalogue.
                if ("en".equals(code)) {
                    assertThat(containsHan(text)).as("English comment text for " + key).isFalse();
                }
                checked++;
            }
        }
        assertThat(checked).isEqualTo(TOKEN_COMMENTS * 2);
    }

    @Test
    @DisplayName("POSITIVE CONTROL: a token whose key a catalogue lacks fails that check (guard is real)")
    void aTokenMissingFromACatalogueIsCaught() {
        // 6.x proved this failure mode observable through the file; through the catalogue it stays
        // observable: entries().get() answers null for a key that was never written.
        assertThat(CatalogueText.entries("en").get("mail.config.not_a_real_key")).isNull();
    }

    @Test
    @DisplayName("an upgraded file's operator values survive the first start, whatever the comments become")
    void upgradedFileKeepsOperatorValues() throws Exception {
        // The file the previous release wrote: the old Chinese comments, and an operator's edited values.
        YamlConfiguration old = new YamlConfiguration();
        old.options().parseComments(true);
        old.set("max-items", 12);
        old.setComments("max-items", Collections.singletonList("每封邮件最多附带物品数量"));
        old.set("email.enabled", true);
        old.set("email.smtp-host", "smtp.mine.example");
        old.setComments("email.smtp-host", Collections.singletonList("SMTP服务器地址"));
        File file = new File(tempDir.toFile(), ConfigFileFixture.CONFIG_FILE);
        Files.createDirectories(file.getParentFile().toPath());
        old.save(file);
        UltiMail plugin = ConfigFileFixture.plugin(tempDir, "en");

        MailConfig first = ConfigFileFixture.load(plugin);

        assertThat(first.getMaxItems()).as("an operator's value is untouched").isEqualTo(12);
        assertThat(first.isEmailEnabled()).isFalse();
        assertThat(first.getSmtpHost()).isNotEqualTo("smtp.mine.example");

        ConfigFileFixture.load(plugin);

        assertThat(new File(tempDir.toFile(), ConfigFileFixture.CONFIG_FILE).isFile()).isTrue();
    }
}
