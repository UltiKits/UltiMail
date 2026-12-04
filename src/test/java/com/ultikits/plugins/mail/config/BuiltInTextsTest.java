package com.ultikits.plugins.mail.config;

import com.ultikits.plugins.mail.utils.TestMessages;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Text settings on 7.x (replaces the 6.x {@code MailConfigTextTest}, which guarded the framework's
 * write-back of language text into {@code mail.yml}): the config file no longer stores language text
 * at all. A value that is still built-in text -- the default an earlier version shipped, or the text
 * of this jar's own catalogue -- is recognised and rendered from the message catalogue in the
 * viewer's language; anything else is the operator's own text and is used exactly as written. The
 * file is never rewritten by displaying text.
 */
@DisplayName("built-in text settings follow the catalogue; operator text is kept (7.x)")
class BuiltInTextsTest {

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    @Test
    @DisplayName("the shipped 6.x defaults are recognised as built-in in both languages' installs")
    void shippedSixXDefaultsAreBuiltIn() {
        assertThat(BuiltInTexts.isBuiltIn("recall.subject", BuiltInTexts.SHIPPED_RECALL_SUBJECT)).isTrue();
        assertThat(BuiltInTexts.isBuiltIn("recall.content", BuiltInTexts.SHIPPED_RECALL_CONTENT)).isTrue();
        assertThat(BuiltInTexts.isBuiltIn("email.recall-subject", BuiltInTexts.SHIPPED_RECALL_EMAIL_SUBJECT)).isTrue();
        assertThat(BuiltInTexts.isBuiltIn("email.recall-content", BuiltInTexts.SHIPPED_RECALL_EMAIL_CONTENT)).isTrue();
        assertThat(BuiltInTexts.isBuiltIn("messages.mail-received", BuiltInTexts.SHIPPED_MAIL_RECEIVED)).isTrue();
        assertThat(BuiltInTexts.isBuiltIn("recall.server-name", BuiltInTexts.SHIPPED_SERVER_NAME)).isTrue();
    }

    @Test
    @DisplayName("the fresh defaults of MailConfig ARE those 6.x defaults, so an untouched install upgrades silently")
    void freshDefaultsAreTheSameMarkers() {
        MailConfig config = new MailConfig();
        assertThat(config.getRecallSubject()).isEqualTo(BuiltInTexts.SHIPPED_RECALL_SUBJECT);
        assertThat(config.getRecallContent()).isEqualTo(BuiltInTexts.SHIPPED_RECALL_CONTENT);
        assertThat(config.getRecallEmailSubject()).isEqualTo(BuiltInTexts.SHIPPED_RECALL_EMAIL_SUBJECT);
        assertThat(config.getRecallEmailContent()).isEqualTo(BuiltInTexts.SHIPPED_RECALL_EMAIL_CONTENT);
        assertThat(config.getMailReceivedMessage()).isEqualTo(BuiltInTexts.SHIPPED_MAIL_RECEIVED);
        assertThat(config.getServerName()).isEqualTo(BuiltInTexts.SHIPPED_SERVER_NAME);
    }

    @Test
    @DisplayName("the text this jar's own catalogue renders is also built-in, in either language")
    void jarCatalogueTextIsBuiltIn() {
        Messages en = TestMessages.forCode("en");
        String renderedEn = plain(en.render(en.key(BuiltInTexts.catalogueKey("recall.subject")), Locale.ENGLISH));
        assertThat(BuiltInTexts.isBuiltIn("recall.subject", renderedEn)).isTrue();
        Messages zh = TestMessages.forCode("zh");
        String renderedZh = plain(zh.render(zh.key(BuiltInTexts.catalogueKey("recall.subject")), Locale.CHINESE));
        assertThat(BuiltInTexts.isBuiltIn("recall.subject", renderedZh)).isTrue();
    }

    @Test
    @DisplayName("POSITIVE CONTROL: the operator's own sentence is not built-in")
    void operatorTextIsNotBuiltIn() {
        assertThat(BuiltInTexts.isBuiltIn("recall.subject", "[公告] 服务器周二维护")).isFalse();
        assertThat(BuiltInTexts.isBuiltIn("messages.mail-received", "&6来信啦 &f{SENDER}")).isFalse();
        assertThat(BuiltInTexts.isBuiltIn("recall.server-name", "Our Server")).isFalse();
    }

    @Test
    @DisplayName("every tracked setting names a catalogue key both shipped catalogues actually hold")
    void everyTrackedSettingHasCatalogueTextInBothLanguages() {
        for (String path : new String[]{"recall.server-name", "recall.subject", "recall.content",
                "email.recall-subject", "email.recall-content", "messages.mail-received"}) {
            String key = BuiltInTexts.catalogueKey(path);
            for (String code : new String[]{"en", "zh"}) {
                TestMessages messages = TestMessages.forCode(code);
                assertThat(messages.template(key))
                        .as("%s (%s) must have catalogue text for %s", key, code, path)
                        .isNotBlank();
            }
        }
    }

    @Test
    @DisplayName("an English catalogue renders the recall subject with the server name filled (the 6.x {SERVER} job)")
    void builtInTextRendersWithPlaceholdersFilled() {
        Messages en = TestMessages.forCode("en");
        String subject = plain(en.render(en.key(BuiltInTexts.catalogueKey("recall.subject")),
                Locale.ENGLISH, Arg.string("server", "OurServer")));
        assertThat(subject).contains("OurServer").doesNotContain("<server>").doesNotContain("{SERVER}");
    }
}
