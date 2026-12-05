package com.ultikits.plugins.mail;

import com.ultikits.plugins.mail.config.MailConfig;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.plugins.mail.listener.MailNotifyListener;
import com.ultikits.plugins.mail.service.UltiMailGameMailService;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.text.MessageAssertions;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.event.player.PlayerJoinEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Player-visible text and scheduling on the REAL framework and engine (75 review P2-4): the same
 * catalogue line must render in EACH viewer's client language (never a server-language string
 * built once), and the join notification must honour {@code notify-delay} in ticks. The Mockito
 * harness renders its own text through a hand-built {@code Messages} stub and an inline scheduler,
 * so it proves neither property; these tests use the framework's own renderer, scheduler and the
 * test kit's {@link MessageAssertions}.
 */
@DisplayName("catalogue language and notification timing on the real framework")
@UltiToolsTest(value = UltiMail.class, config =
    @ConfigOverride(module = UltiMail.class, entity = MailConfig.class, key = "notify-delay", value = "1"))
class MailLanguageAndTimingTest {

    @Autowired
    private Messages messages;

    @Autowired
    private MailNotifyListener notifyListener;

    @Autowired
    private UltiMailGameMailService gameMail;

    @Autowired
    private MailService mailService;

    @Autowired
    private com.ultikits.ultitools.abstracts.UltiToolsPlugin plugin;

    @Test
    @DisplayName("the help pages follow each viewer's client language, brackets included")
    void helpFollowsViewerLanguage(ServerMock server) {
        PlayerMock english = server.addPlayer("EnglishReader");
        english.setLocale(Locale.ENGLISH);
        PlayerMock chinese = server.addPlayer("ChineseReader");
        chinese.setLocale(Locale.CHINESE);
        var fixture = (org.bukkit.plugin.java.JavaPlugin) server.getPluginManager().getPlugin("UltiTools");
        english.addAttachment(fixture, "ultimail.use", true);
        chinese.addAttachment(fixture, "ultimail.use", true);
        drain(english);
        drain(chinese);

        assertThat(server.dispatchCommand(english, "mail")).isTrue();
        assertThat(server.dispatchCommand(chinese, "mail")).isTrue();

        var assertions = new MessageAssertions(messages);
        assertions.assertMessage(english, messages.key("mail.help.header"));
        assertions.assertMessage(english, messages.key("mail.help.read"));
        assertions.assertMessage(english, messages.key("mail.help.inbox"));
        assertions.assertMessage(english, messages.key("mail.help.sent"));
        assertions.assertMessage(english, messages.key("mail.help.sentgui"));
        assertions.assertMessage(english, messages.key("mail.help.read_index"));
        assertions.assertMessage(chinese, messages.key("mail.help.header"));
        assertions.assertMessage(chinese, messages.key("mail.help.read"));
        assertions.assertMessage(chinese, messages.key("mail.help.inbox"));
        assertions.assertMessage(chinese, messages.key("mail.help.sent"));
        assertions.assertMessage(chinese, messages.key("mail.help.sentgui"));
        assertions.assertMessage(chinese, messages.key("mail.help.read_index"));

        // Literal anchors so a both-sides typo cannot pass: the English line shows the bracketed
        // placeholder, the Chinese line shows the translated one (P2-3 through the real pipeline).
        assertThat(plainRendered(english, "mail.help.read_index")).contains("/mail read <number>");
        assertThat(plainRendered(chinese, "mail.help.read_index")).contains("/mail read <编号>");
    }

    @Test
    @DisplayName("the join notification waits the configured seconds, then arrives in the viewer's language")
    void joinNotificationIsDelayedAndInViewerLanguage(ServerMock server) {
        TestTime time = new TestTime(server);
        PlayerMock reader = server.addPlayer("NotifiedReader");
        reader.setLocale(Locale.CHINESE);
        time.advanceTicks(20); // run — and dismiss — the join notice scheduled at addPlayer (no mail yet)
        assertThat(gameMail.sendSystemMail("NotifiedReader", "subj", "body")).isTrue();
        drain(reader); // the send-time notice and any join chatter must not count here

        notifyListener.onPlayerJoin(new PlayerJoinEvent(reader, (String) null));

        // notify-delay: 1 second = 20 ticks; nineteen ticks in, nothing may have been sent.
        time.advanceTicks(19);
        assertThat(reader.nextComponentMessage())
                .as("no notification before the configured delay has passed")
                .isNull();

        time.advanceTicks(1);
        // The listener sends one combined component (prefix + new_mail + the clickable part),
        // so the check is against the new_mail text rendered IN THIS VIEWER'S LANGUAGE.
        Component received = reader.nextComponentMessage();
        assertThat(received).as("the delayed notification arrives once the delay has passed").isNotNull();
        String plain = PlainTextComponentSerializer.plainText().serialize(received);
        assertThat(plain).contains(PlainTextComponentSerializer.plainText().serialize(
                messages.render(messages.key("mail.notify.new_mail"), reader, Arg.number("count", 1))));
        assertThat(reader.nextComponentMessage())
                .as("the notification is sent once, not twice").isNull();
    }

    private String plainRendered(PlayerMock player, String key) {
        Component rendered = messages.render(messages.key(key), player);
        return PlainTextComponentSerializer.plainText().serialize(rendered);
    }

    @Test
    @DisplayName("deferred reward commands run on the next tick even when the reader logged off first (P2-1 on the real scheduler)")
    void deferredCommandsRunAfterTheReaderQuits(ServerMock server) {
        TestTime time = new TestTime(server);
        PlayerMock reader = server.addPlayer("RewardedReader");
        var fixture = (org.bukkit.plugin.java.JavaPlugin) server.getPluginManager().getPlugin("UltiTools");
        reader.addAttachment(fixture, "ultimail.use", true);
        drain(reader);

        MailData mail = new MailData();
        mail.setId("reward-" + java.util.UUID.randomUUID());
        mail.setSenderUuid(reader.getUniqueId().toString());
        mail.setReceiverUuid(reader.getUniqueId().toString());
        mail.setCommands("[\"mail\"]");
        plugin.getDataOperator(MailData.class).insert(mail);

        mailService.executeMailCommandsDeferred(reader, mail);
        assertThat(mail.isCommandsExecuted())
                .as("the executed marker is written before scheduling, as in 6.x").isTrue();

        // The reader logs off before the next tick; the global lane still runs the tick's task,
        // while an entity-lane task of a departed player ends RETIRED, unrun.
        reader.disconnect();
        time.advanceTicks(3);

        // The attached command reached dispatch after the quit: dispatch answered the reader
        // (help or the framework's unknown-command reply — either proves the task RAN; the
        // entity lane would have ended it RETIRED, leaving the queue empty forever).
        Component reply = reader.nextComponentMessage();
        assertThat(reply)
                .as("the deferred command was dispatched after the quit, not retired with the reader")
                .isNotNull();
    }

    private static void drain(PlayerMock player) {
        while (player.nextComponentMessage() != null) {
            continue;
        }
    }
}
