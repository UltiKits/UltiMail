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
    @DisplayName("the factory texts 6.x wrote into an English server's mail.yml are built-in (P2-2)")
    void sixXEnglishFactoryTextsAreBuiltIn() {
        // Verbatim values from 0515e26:src/main/resources/lang/en.yml (identical in v2.0.0 and
        // v2.1.0), which 6.x MailConfig#materializeText wrote into config/mail.yml in the server's
        // language. They are written as literals, not constants, so this test pins the exact text.
        assertThat(BuiltInTexts.isBuiltIn("messages.mail-received",
                "&e[Mail] &fYou received a new mail from &a{SENDER}&f!")).isTrue();
        assertThat(BuiltInTexts.isBuiltIn("recall.server-name", "Minecraft Server")).isTrue();
        assertThat(BuiltInTexts.isBuiltIn("recall.subject", "[{SERVER}] Come back to us")).isTrue();
        assertThat(BuiltInTexts.isBuiltIn("recall.content",
                "Dear player, {SERVER} misses you!\n\nCome back and take a look, we look forward to seeing you again!\n\nSender: {SENDER}")).isTrue();
        assertThat(BuiltInTexts.isBuiltIn("email.recall-subject", "[{SERVER}] We miss you!")).isTrue();
        assertThat(BuiltInTexts.isBuiltIn("email.recall-content",
                "Dear {PLAYER},\n\nThe {SERVER} server misses you! Come back and take a look, we look forward to seeing you again!\n\nSender: {SENDER}")).isTrue();
    }

    @Test
    @DisplayName("every tracked setting recognises every factory value it ever shipped, in every language")
    void everyHistoricalFactoryValueIsBuiltInForItsSetting() {
        String[][] historical = {
            {"messages.mail-received", BuiltInTexts.SHIPPED_MAIL_RECEIVED, BuiltInTexts.SHIPPED_MAIL_RECEIVED_EN},
            {"recall.server-name", BuiltInTexts.SHIPPED_SERVER_NAME, BuiltInTexts.SHIPPED_SERVER_NAME_EN},
            {"recall.subject", BuiltInTexts.SHIPPED_RECALL_SUBJECT, BuiltInTexts.SHIPPED_RECALL_SUBJECT_EN},
            {"recall.content", BuiltInTexts.SHIPPED_RECALL_CONTENT, BuiltInTexts.SHIPPED_RECALL_CONTENT_EN},
            {"email.recall-subject", BuiltInTexts.SHIPPED_RECALL_EMAIL_SUBJECT, BuiltInTexts.SHIPPED_RECALL_EMAIL_SUBJECT_EN},
            {"email.recall-content", BuiltInTexts.SHIPPED_RECALL_EMAIL_CONTENT, BuiltInTexts.SHIPPED_RECALL_EMAIL_CONTENT_EN},
        };
        for (String[] row : historical) {
            for (int value = 1; value < row.length; value++) {
                assertThat(BuiltInTexts.isBuiltIn(row[0], row[value]))
                        .as("%s recognises its shipped value %d", row[0], value)
                        .isTrue();
            }
        }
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
