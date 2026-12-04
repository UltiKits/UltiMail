package com.ultikits.plugins.mail.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import com.ultikits.ultitools.text.Messages;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Reports configuration keys this module no longer reads but which are still sitting in the
 * operator's own {@code config/mail.yml}.
 * <p>
 * Deleting a key from {@link MailConfig} stops the framework writing it into a fresh file, but it
 * does nothing to the files already on disk: the framework only ever writes a declared default for
 * a key that is <em>missing</em>, and saves every key it loaded, so an existing install keeps the
 * key, keeps whatever value the operator gave it, and gets no indication that the value means
 * nothing. This class is that indication -- one warning per leftover key, naming the module, the
 * file and the key, and saying where the setting went (UltiKits/UltiMail#23).
 *
 * @author wisdomme
 * @version 1.1.0
 */
public final class RemovedConfigKeys {

    /**
     * Every key removed from {@code config/mail.yml}, mapped to the language-file key of what an
     * operator should be told about it. Insertion order is the order the warnings are emitted in.
     * The values are informational: the text is read by {@link #reasonFor}, whose literal lookups the
     * language guard checks, so a key added here needs a case there too (a missing case fails loudly).
     */
    private static final Map<String, String> REMOVED;

    static {
        Map<String, String> removed = new LinkedHashMap<String, String>();
        removed.put("mail-expire-days", "mail.removed_key.reason_expire_days");
        removed.put("messages.new-mail", "mail.removed_key.reason_new_mail");
        removed.put("messages.mail-sent", "mail.removed_key.reason_mail_sent");
        REMOVED = Collections.unmodifiableMap(removed);
    }

    private RemovedConfigKeys() {
        // Utility class
    }

    /**
     * The guidance printed for one removed key, from the message catalogue. Each removed key names
     * its own entry here, so a key added to {@link #REMOVED} without a case fails loudly instead of
     * being given another key's explanation.
     */
    private static String reasonFor(String removedKey, Messages messages) {
        String key = REMOVED.get(removedKey);
        if (key == null) {
            throw new IllegalStateException("No guidance for removed key " + removedKey);
        }
        return renderPlain(messages, key);
    }

    /** Renders one catalogue entry to plain text in the fallback language, for console output. */
    private static String renderPlain(Messages messages, String key) {
        return PlainTextComponentSerializer.plainText()
                .serialize(messages.render(messages.key(key), Audience.empty()));
    }

    /**
     * The keys this class knows about, in the order it reports them.
     *
     * @return an unmodifiable map of removed key path to the language-file key of the guidance
     *         printed for it
     */
    public static Map<String, String> removedKeys() {
        return REMOVED;
    }

    /**
     * Emit one warning per removed key that is still present in the operator's configuration file.
     * <p>
     * Silent when the file is absent or unreadable -- there is then nothing to report and nothing
     * to be sure of. A parse failure is deliberately not reported here: the framework's own config
     * loading already reports an unparseable file, and a second message from this check would only
     * add noise to it.
     *
     * @param configFile the operator's {@code config/mail.yml}; may be {@code null}
     * @param warn       where to send each warning, normally the module logger's warn method
     * @param messages   the module's message service, which gives the warning its text
     */
    public static void warnAboutLeftovers(File configFile, Consumer<String> warn, Messages messages) {
        if (configFile == null || !configFile.isFile()) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(configFile);
        } catch (IOException | InvalidConfigurationException e) {
            return;
        }
        for (Map.Entry<String, String> entry : REMOVED.entrySet()) {
            if (yaml.contains(entry.getKey())) {
                // No "[UltiMail]" prefix: the module logger adds that itself, and the module is
                // still named in the sentence for any consumer that does not.
                String line = PlainTextComponentSerializer.plainText().serialize(messages.render(
                        messages.key("mail.removed_key.warning"), Audience.empty(),
                        com.ultikits.ultitools.text.Arg.string("file", configFile.getPath()),
                        com.ultikits.ultitools.text.Arg.string("key", entry.getKey()),
                        com.ultikits.ultitools.text.Arg.string("reason", reasonFor(entry.getKey(), messages))));
                warn.accept(line);
            }
        }
    }
}
