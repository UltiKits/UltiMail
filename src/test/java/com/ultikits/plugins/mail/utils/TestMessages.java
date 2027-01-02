package com.ultikits.plugins.mail.utils;

import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.MessageKey;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * A test {@link Messages} that renders the module's REAL {@code messages/<code>.yml} catalogue
 * through MiniMessage, ignoring the audience's locale (the rendered language is fixed by
 * {@code forCode}). This replaces 6.x's {@code plugin.i18n(key)} doubles: assertions read the same
 * catalogue text the shipped plugin would show, in the same serialisation the renderer uses.
 */
public final class TestMessages implements Messages {

    private final String code;
    private final Map<String, String> catalogue;
    private final boolean keysOnly;

    private TestMessages(String code) {
        this.code = code;
        this.catalogue = keysOnly(code) ? java.util.Collections.emptyMap() : load(code);
        this.keysOnly = keysOnly(code);
    }

    private static boolean keysOnly(String code) {
        return "keys".equals(code);
    }

    /** Renders from {@code messages/<code>.yml} (en or zh). */
    public static TestMessages forCode(String code) {
        return new TestMessages(code);
    }

    /**
     * Renders every key as {@code [path]} followed by {@code name=value} for each argument -- the
     * shape 6.x tests asserted on ({@code plugin.i18n(key)} answered {@code [key]}), so key-level
     * assertions survive without the real text.
     */
    public static TestMessages keysOnly() {
        return new TestMessages("keys");
    }

    /** The raw catalogue template behind a key, for tests that assert on the catalogue itself. */
    public String template(String key) {
        return catalogue.get(key);
    }

    public void overridePanelLabels(String value) {
        catalogue.replaceAll((key, old) -> key.startsWith("mail.panel.") || key.startsWith("mail.gui.")
                || key.startsWith("mail.claim.") || key.startsWith("mail.compose.") || key.startsWith("mail.delete.") ? value : old);
    }

    public String code() {
        return code;
    }

    @Override
    public String namespace() {
        return "ultimail";
    }

    @Override
    public MessageKey key(String path) {
        return MessageKey.of(namespace(), path);
    }

    @Override
    public Component render(MessageKey key, Locale locale, com.ultikits.ultitools.text.Arg... args) {
        // Unlike the framework implementation this test double accepts a null locale (the caller
        // means "no client: use the fixed catalogue language").
        return render(Text.of(key, args), (Locale) null);
    }

    @Override
    public Component render(MessageKey key, Audience audience, com.ultikits.ultitools.text.Arg... args) {
        return render(Text.of(key, args), (Locale) null);
    }

    @Override
    public Component render(Text text, Locale locale) {
        if (text instanceof Text.Literal literal) {
            return literal.component();
        }
        if (keysOnly && text instanceof Text.Translated translated) {
            StringBuilder line = new StringBuilder("[").append(translated.key().path()).append("]");
            for (Arg arg : translated.args()) {
                String value = argValue(arg);
                line.append(' ').append(arg.name()).append('=').append(value);
            }
            return Component.text(line.toString());
        }
        if (text instanceof Text.Translated translated) {
            String template = catalogue.get(translated.key().path());
            if (template == null) {
                return Component.text("[" + translated.key().path() + "]");
            }
            TagResolver[] resolvers = translated.args().stream()
                    .map(this::resolver)
                    .toArray(TagResolver[]::new);
            return MiniMessage.miniMessage().deserialize(template, resolvers);
        }
        throw new IllegalArgumentException("Unknown Text implementation: " + text.getClass());
    }

    @Override
    public Component render(Text text, Audience audience) {
        // Tests are deterministic: the catalogue language is fixed by forCode, not by the audience.
        return render(text, (Locale) null);
    }

    @Override
    public Component shared(Text text) {
        return render(text, (Locale) null);
    }

    @Override
    public void forEachRecipient(Audience audience, Text text,
                                 BiConsumer<? super Audience, ? super Component> action) {
        action.accept(audience, render(text, audience));
    }

    @Override
    public void send(Audience audience, MessageKey key, com.ultikits.ultitools.text.Arg... args) {
        // Route every key-level send through send(Text) so the keys-only channel is used.
        send(audience, Text.of(key, args));
    }

    @Override
    public void send(Audience audience, Text text) {
        Component rendered = render(text, audience);
        if (audience instanceof org.bukkit.command.CommandSender sender
                && org.mockito.Mockito.mockingDetails(sender).isMock()) {
            // 6.x parity: the 6.x module delivered legacy-encoded strings through
            // sendMessage(String), and the migrated assertions target that channel. A Mockito
            // double does not execute Audience's default dispatch, so the channel has to be
            // chosen here: the plain serialisation keeps the text substrings, keys-only mode
            // keeps the key line. A real player (MockBukkit) takes the Component channel instead.
            sender.sendMessage(PlainTextComponentSerializer.plainText().serialize(rendered));
        } else {
            audience.sendMessage(rendered);
        }
    }

    @Override
    public void sendActionBar(Audience audience, Text text) {
        audience.sendActionBar(render(text, audience));
    }

    @Override
    public boolean isDefined(MessageKey key, Locale locale) {
        return catalogue.containsKey(key.path());
    }

    /** The plain (tag-stripped) rendered text of a key, for equality assertions. */
    public String plain(String key, com.ultikits.ultitools.text.Arg... args) {
        return PlainTextComponentSerializer.plainText().serialize(render(Text.of(key(key), args), (Locale) null));
    }

    /** The key path this text carries, for tests that assert WHICH message was shown. */
    public static String pathOf(Text text) {
        return text instanceof Text.Translated translated ? translated.key().path() : null;
    }

    public static String plainOf(Text text, TestMessages messages) {
        return PlainTextComponentSerializer.plainText().serialize(messages.render(text, (Locale) null));
    }

    /** The keys-line rendering of one argument: a nested translated text prints as its [key] line. */
    private String argValue(Arg arg) {
        if (arg instanceof Arg.Unparsed unparsed) {
            return unparsed.value();
        }
        if (arg instanceof Arg.Numeric numeric) {
            return String.valueOf(numeric.value());
        }
        if (arg instanceof Arg.Moment moment) {
            return moment.value().toString();
        }
        if (arg instanceof Arg.Localized localized) {
            return PlainTextComponentSerializer.plainText().serialize(render(localized.value(), (Locale) null));
        }
        return String.valueOf(arg);
    }

    private TagResolver resolver(Arg arg) {
        if (arg instanceof Arg.Unparsed unparsed) {
            return inserting(unparsed.name(), unparsed.value());
        }
        if (arg instanceof Arg.Numeric numeric) {
            return inserting(numeric.name(), NumberFormat.getInstance(Locale.forLanguageTag(code)).format(numeric.value()));
        }
        if (arg instanceof Arg.Moment moment) {
            return inserting(moment.name(), moment.value().toString());
        }
        if (arg instanceof Arg.Localized localized) {
            // A nested catalogue text (status labels inside an entry line) inserts its own rendering.
            return TagResolver.resolver(arg.name(),
                    net.kyori.adventure.text.minimessage.tag.Tag.selfClosingInserting(
                            render(localized.value(), (Locale) null)));
        }
        throw new IllegalArgumentException("Unknown Arg implementation: " + arg.getClass());
    }

    private static TagResolver inserting(String name, String value) {
        return TagResolver.resolver(name, (queue, context) ->
                net.kyori.adventure.text.minimessage.tag.Tag.selfClosingInserting(Component.text(value)));
    }

    private static Map<String, String> load(String code) {
        String path = "messages/" + code + ".yml";
        try (InputStream in = TestMessages.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing test catalogue: " + path);
            }
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            Map<String, String> result = new LinkedHashMap<>();
            for (String key : yaml.getKeys(true)) {
                if (yaml.isString(key)) {
                    result.put(key, yaml.getString(key));
                }
            }
            return result;
        } catch (Exception e) {
            throw new IllegalStateException("Cannot read test catalogue " + path, e);
        }
    }
}
