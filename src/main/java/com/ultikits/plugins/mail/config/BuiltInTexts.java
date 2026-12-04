package com.ultikits.plugins.mail.config;

import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.CodeSource;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Recognises the built-in text of UltiMail's text configuration settings (maintainer rule of
 * 2026-12-04: what 6.x wrote into the module config in the server's language is no longer written
 * back by 7.x).
 * <p>
 * A setting holds built-in text while its value is an exact, whole-value match against the tracked
 * set: every default an earlier version shipped, plus this jar's own catalogue text for the
 * setting in every shipped language. Built-in text follows the message catalogue and is rendered
 * per recipient through {@link Messages}; any other value, including a built-in text changed by one
 * character, is the operator's and is used as written (its {@code &} codes included). The module
 * never writes a text value back into the file.
 */
public final class BuiltInTexts {

    /** The shipped default each text setting had in every earlier version (source language), compared byte for byte. */
    public static final String SHIPPED_MAIL_RECEIVED = "&e[邮件] &f你收到了来自 &a{SENDER} &f的新邮件！";
    public static final String SHIPPED_SERVER_NAME = "Minecraft服务器";
    public static final String SHIPPED_RECALL_SUBJECT = "[{SERVER}] 回归召唤";
    public static final String SHIPPED_RECALL_CONTENT = "亲爱的玩家，{SERVER}想念你了！\n\n快回来看看吧，我们期待与你重逢！\n\n发送者: {SENDER}";
    public static final String SHIPPED_RECALL_EMAIL_SUBJECT = "[{SERVER}] 我们想念你！";
    public static final String SHIPPED_RECALL_EMAIL_CONTENT = "亲爱的 {PLAYER}，\n\n{SERVER} 服务器想念你了！快回来看看吧，我们期待与你重逢！\n\n发送者: {SENDER}";

    /**
     * The same factory texts 6.x wrote into {@code config/mail.yml} on an English-language server
     * ({@code 0515e26:src/main/resources/lang/en.yml}, identical in v2.0.0 and v2.1.0; v1.1.0
     * shipped no language files). An English 6.x install upgrading to 7.x carries these verbatim
     * values in its mail.yml; they are built-in text, not operator text (P2-2, 75 review).
     */
    public static final String SHIPPED_MAIL_RECEIVED_EN = "&e[Mail] &fYou received a new mail from &a{SENDER}&f!";
    public static final String SHIPPED_SERVER_NAME_EN = "Minecraft Server";
    public static final String SHIPPED_RECALL_SUBJECT_EN = "[{SERVER}] Come back to us";
    public static final String SHIPPED_RECALL_CONTENT_EN = "Dear player, {SERVER} misses you!\n\nCome back and take a look, we look forward to seeing you again!\n\nSender: {SENDER}";
    public static final String SHIPPED_RECALL_EMAIL_SUBJECT_EN = "[{SERVER}] We miss you!";
    public static final String SHIPPED_RECALL_EMAIL_CONTENT_EN = "Dear {PLAYER},\n\nThe {SERVER} server misses you! Come back and take a look, we look forward to seeing you again!\n\nSender: {SENDER}";

    /** Catalogue key backing each text setting, keyed by the setting's config path. */
    private static final Map<String, String> CATALOGUE_KEYS;

    static {
        Map<String, String> keys = new LinkedHashMap<>();
        keys.put("messages.mail-received", "mail.notify.received");
        keys.put("recall.server-name", "mail.recall.server_name");
        keys.put("recall.subject", "mail.recall.subject");
        keys.put("recall.content", "mail.recall.content");
        keys.put("email.recall-subject", "mail.recall.email_subject");
        keys.put("email.recall-content", "mail.recall.email_content");
        CATALOGUE_KEYS = Collections.unmodifiableMap(keys);
    }

    private static final Map<String, Map<String, String>> JAR_CATALOGUES = readJarCatalogues();

    private BuiltInTexts() {
    }

    /**
     * Whether {@code value} is the built-in text of the setting at {@code configPath}: one of the
     * shipped defaults or this jar's catalogue text for the setting in any shipped language.
     */
    public static boolean isBuiltIn(String configPath, String value) {
        return isJarCatalogueText(CATALOGUE_KEYS.get(configPath), value)
                || (value != null && shippedDefaults(configPath).contains(value));
    }

    /** Every factory-shipped value this setting ever had (each language, each version); empty when unknown. */
    static Set<String> shippedDefaults(String configPath) {
        return switch (configPath) {
            case "messages.mail-received" -> Set.of(SHIPPED_MAIL_RECEIVED, SHIPPED_MAIL_RECEIVED_EN);
            case "recall.server-name" -> Set.of(SHIPPED_SERVER_NAME, SHIPPED_SERVER_NAME_EN);
            case "recall.subject" -> Set.of(SHIPPED_RECALL_SUBJECT, SHIPPED_RECALL_SUBJECT_EN);
            case "recall.content" -> Set.of(SHIPPED_RECALL_CONTENT, SHIPPED_RECALL_CONTENT_EN);
            case "email.recall-subject" -> Set.of(SHIPPED_RECALL_EMAIL_SUBJECT, SHIPPED_RECALL_EMAIL_SUBJECT_EN);
            case "email.recall-content" -> Set.of(SHIPPED_RECALL_EMAIL_CONTENT, SHIPPED_RECALL_EMAIL_CONTENT_EN);
            default -> Set.of();
        };
    }

    /** The message-catalogue key backing the text setting at {@code configPath}, or {@code null}. */
    public static String catalogueKey(String configPath) {
        return CATALOGUE_KEYS.get(configPath);
    }

    /**
     * Whether {@code value} equals this jar's own catalogue text for {@code key} in any shipped
     * language.
     */
    public static boolean isJarCatalogueText(String key, String value) {
        if (key == null || value == null) {
            return false;
        }
        for (Map<String, String> catalogue : JAR_CATALOGUES.values()) {
            if (value.equals(catalogue.get(key))) {
                return true;
            }
        }
        return false;
    }

    /** Renders {@code key} to plain text in the fallback language ({@link Audience#empty()}). */
    public static String renderPlain(Messages messages, String key, Arg... args) {
        Component rendered = messages.render(messages.key(key), Audience.empty(), args);
        return PlainTextComponentSerializer.plainText().serialize(rendered);
    }

    /** This jar's {@code messages/<locale>.yml} catalogues, one map per shipped language code. */
    static Map<String, Map<String, String>> jarCatalogues() {
        return JAR_CATALOGUES;
    }

    private static Map<String, Map<String, String>> readJarCatalogues() {
        Map<String, Map<String, String>> result = new LinkedHashMap<>();
        CodeSource source = BuiltInTexts.class.getProtectionDomain().getCodeSource();
        File location = source == null || source.getLocation() == null ? null : toFile(source.getLocation());
        for (String code : new String[]{"en", "zh"}) {
            Map<String, String> catalogue = new LinkedHashMap<>();
            if (location != null) {
                try {
                    String text = read(location, "messages/" + code + ".yml");
                    if (text != null) {
                        YamlConfiguration yaml = new YamlConfiguration();
                        yaml.loadFromString(text);
                        for (String key : yaml.getKeys(true)) {
                            if (yaml.isString(key)) {
                                catalogue.put(key, yaml.getString(key));
                            }
                        }
                    }
                } catch (IOException | InvalidConfigurationException | RuntimeException e) {
                    catalogue = new LinkedHashMap<>();
                }
            }
            result.put(code, Collections.unmodifiableMap(catalogue));
        }
        return Collections.unmodifiableMap(result);
    }

    private static String read(File location, String entry) throws IOException {
        if (location.isDirectory()) {
            File file = new File(location, entry.replace('/', File.separatorChar));
            return file.isFile() ? Files.readString(file.toPath()) : null;
        }
        if (!location.isFile()) {
            return null;
        }
        try (JarFile jar = new JarFile(location)) {
            JarEntry found = jar.getJarEntry(entry);
            if (found == null) {
                return null;
            }
            try (InputStream in = jar.getInputStream(found)) {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] chunk = new byte[4096];
                int length;
                while ((length = in.read(chunk)) != -1) {
                    buffer.write(chunk, 0, length);
                }
                return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
            }
        }
    }

    private static File toFile(URL location) {
        try {
            return new File(location.toURI());
        } catch (URISyntaxException | IllegalArgumentException e) {
            return new File(location.getPath());
        }
    }
}
