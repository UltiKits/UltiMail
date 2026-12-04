package com.ultikits.plugins.mail.i18n;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every shipped catalogue line, rendered through the MiniMessage engine the framework's
 * {@code MessageRenderer} uses, must show its placeholder brackets to the player as
 * {@code <name>} — MiniMessage does not decode the HTML entities {@code &lt;} / {@code &gt;},
 * so a catalogue written with them shows the raw entity text (UltiKits/UltiMail#75 review P2-3).
 * <p>
 * The engine is the plain {@code MiniMessage.miniMessage()}: the framework builds its renderer
 * the standard way, and unknown tags pass through as literal text, so this test sees exactly the
 * visible characters a player sees for the fixed parts of each line.
 */
@DisplayName("Catalogue lines render visible angle brackets, not HTML entities")
class CatalogueVisibleAngleBracketsTest {

    @Test
    @DisplayName("no rendered line contains a raw &lt; or &gt; entity (both languages)")
    void noHtmlEntitiesSurviveRendering() {
        for (String code : List.of("en", "zh")) {
            for (Map.Entry<String, String> entry : CatalogueText.entries(code).entrySet()) {
                String plain = render(entry.getValue());
                assertThat(plain)
                        .as("%s catalogue entry %s", code, entry.getKey())
                        .doesNotContain("&lt;")
                        .doesNotContain("&gt;");
            }
        }
    }

    @Test
    @DisplayName("the help and hint lines show <placeholder> brackets after rendering")
    void placeholderBracketsAreVisible() {
        Map<String, String> en = CatalogueText.entries("en");
        Map<String, String> zh = CatalogueText.entries("zh");
        assertThat(render(en.get("mail.inbox.hint"))).contains("<number>");
        assertThat(render(en.get("mail.help.read_index"))).contains("<number>");
        assertThat(render(en.get("mail.help.claim"))).contains("<number>");
        assertThat(render(en.get("mail.help.delete"))).contains("<number>");
        assertThat(render(en.get("mail.help.sendmail.line"))).contains("<player>").contains("<subject>");
        assertThat(render(en.get("mail.help.sendall"))).contains("<content>");
        assertThat(render(en.get("mail.help.sendmail.text"))).contains("<player>").contains("<subject>");
        assertThat(render(en.get("mail.help.sendmail.attach"))).contains("<player>").contains("<subject>");
        assertThat(render(en.get("mail.removed_key.reason_new_mail"))).contains("<locale>");
        assertThat(render(en.get("mail.removed_key.reason_mail_sent"))).contains("<locale>");
        assertThat(render(zh.get("mail.inbox.hint"))).contains("<编号>");
        assertThat(render(zh.get("mail.help.sendall"))).contains("<内容>");
    }

    private static String render(String template) {
        Component rendered = MiniMessage.miniMessage().deserialize(template);
        return PlainTextComponentSerializer.plainText().serialize(rendered);
    }
}
