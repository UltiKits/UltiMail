package com.ultikits.plugins.mail.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Renders operator-written configuration text that keeps its 6.x {@code &} colour codes.
 * <p>
 * Chat and scoreboard text may run every style code through {@link #text}; item display names and
 * lore use {@link #itemText} so a colour code does not silently italicise the text after it, the
 * way Paper's own legacy rendering does. Operator text is never parsed as MiniMessage.
 */
public final class LegacyConfigText {
    private static final Pattern UPPERCASE_CODE = Pattern.compile("&[A-FK-ORX]");
    private static final Pattern ITEM_STYLE_BOUNDARY = Pattern.compile("(?i)&x(?:&[0-9a-f]){6}|&[0-9a-fr]");

    private LegacyConfigText() {
    }

    /** Deserialises {@code value} with {@code &} colour codes for chat use. */
    public static Component text(String value) {
        String normalized = UPPERCASE_CODE.matcher(value).replaceAll(match -> match.group().toLowerCase(Locale.ROOT));
        return LegacyComponentSerializer.legacyAmpersand().deserialize(normalized);
    }

    /** Deserialises {@code value} for an item name or lore line, keeping italics like Paper does. */
    public static Component itemText(String value) {
        var boundary = ITEM_STYLE_BOUNDARY.matcher(value);
        if (!boundary.find()) {
            return text(value);
        }

        int start = boundary.start();
        var result = Component.text().append(text(value.substring(0, start)));
        while (boundary.find()) {
            result.append(itemRun(value.substring(start, boundary.start())));
            start = boundary.start();
        }
        return result.append(itemRun(value.substring(start))).build().compact();
    }

    private static Component itemRun(String value) {
        return text(value).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
