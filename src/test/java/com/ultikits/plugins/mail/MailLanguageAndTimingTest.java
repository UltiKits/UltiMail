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
    void recallHelpUsesTheRequestedRoute(ServerMock server) {
        PlayerMock admin = server.addPlayer("HelpAdmin");
        admin.setLocale(Locale.ENGLISH);
        admin.setOp(true);
        for (String route : java.util.List.of("mail recall", "callback")) {
            drain(admin);
            server.dispatchCommand(admin, route + " help");
            assertThat(admin.nextMessage()).contains("Recall Help");
            assertThat(admin.nextMessage()).contains("/" + route + " ");
            assertThat(admin.nextMessage()).contains("/" + route + " [message]");
        }
    }

    @Test
    void bareMailRejectsConsole(ServerMock server) {
        var console = server.getConsoleSender();
        while (console.nextMessage() != null) {
            // Discard startup output.
        }
        server.dispatchCommand(console, "mail");
        assertThat(console.nextMessage()).contains("This command can only be performed in GAME!");
    }

    @Test
    void broadcastPermissionAloneDoesNotGrantMailboxAccess(ServerMock server) {
        PlayerMock sender = server.addPlayer("Broadcaster");
        sender.setLocale(Locale.ENGLISH);
        var fixture = server.getPluginManager().getPlugin("UltiTools");
        sender.addAttachment(fixture, "ultimail.admin.sendall", true);
        sender.addAttachment(fixture, "ultimail.use", false);
        drain(sender);

        server.dispatchCommand(sender, "mail sendall");
        new MessageAssertions(messages).assertMessage(sender, messages.key("mail.recall.no_permission"));
    }

    @Test
    void recallDoesNotRequireMailboxAccess(ServerMock server) {
        PlayerMock admin = server.addPlayer("RecallAdmin");
        admin.setLocale(Locale.ENGLISH);
        var fixture = server.getPluginManager().getPlugin("UltiTools");
        admin.addAttachment(fixture, "ultimail.recall", true);
        admin.addAttachment(fixture, "ultimail.recall.admin", true);
        admin.addAttachment(fixture, "ultimail.use", false);
        assertThat(admin.isOp()).isFalse();
        drain(admin);

        server.dispatchCommand(admin, "mail recall Come back");
        new MessageAssertions(messages).assertMessage(admin, messages.key("mail.recall.sending"));
        awaitRecall(server, admin);
    }

    /** The recall stores its mails on a worker. The tests share one storage, so none may start before it is done. */
    private void awaitRecall(ServerMock server, PlayerMock admin) {
        TestTime time = new TestTime(server);
        String done = plainRendered(admin, "mail.recall.done");
        java.util.List<String> received = new java.util.ArrayList<>();
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
        while (received.stream().noneMatch(line -> line.contains(done)) && System.nanoTime() < deadline) {
            java.util.concurrent.locks.LockSupport.parkNanos(5_000_000L);
            time.advanceTicks(1);
            for (Component line = admin.nextComponentMessage(); line != null; line = admin.nextComponentMessage()) {
                received.add(PlainTextComponentSerializer.plainText().serialize(line));
            }
        }
        assertThat(received).as("the recall reports its result within 30 seconds").anyMatch(line -> line.contains(done));
    }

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
        walk(server, reader);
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

    /** Login plugins refuse a step by cancelling it or by sending the player back to where it started. */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void joinNotificationWaitsUntilALoginPluginLetsThePlayerWalk(boolean cancels, ServerMock server) {
        TestTime time = new TestTime(server);
        PlayerMock reader = server.addPlayer(cancels ? "LockedReader" : "ReturnedReader");
        reader.setLocale(Locale.ENGLISH);
        time.advanceTicks(20);
        walk(server, reader);
        assertThat(gameMail.sendSystemMail(reader.getName(), "subj", "body")).isTrue();
        drain(reader);
        var login = new org.bukkit.event.Listener() {
            @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
            public void onMove(org.bukkit.event.player.PlayerMoveEvent event) {
                if (cancels) event.setCancelled(true);
                else event.setTo(event.getFrom());
            }
        };
        server.getPluginManager().registerEvents(login, server.getPluginManager().getPlugin("UltiTools"));
        try {
            notifyListener.onPlayerJoin(new PlayerJoinEvent(reader, (String) null));
            walk(server, reader);
            time.advanceTicks(60);
            walk(server, reader);
            assertThat(reader.nextComponentMessage()).as("nothing before the login").isNull();
        } finally {
            org.bukkit.event.HandlerList.unregisterAll(login);
        }
        walk(server, reader);
        Component received = reader.nextComponentMessage();
        assertThat(received).as("the first free step brings the reminder").isNotNull();
        assertThat(PlainTextComponentSerializer.plainText().serialize(received)).contains("You have 1 unread mail(s)!");
        walk(server, reader);
        assertThat(reader.nextComponentMessage()).as("once per join").isNull();
    }

    private static void walk(ServerMock server, PlayerMock player) {
        var from = player.getLocation();
        server.getPluginManager().callEvent(
                new org.bukkit.event.player.PlayerMoveEvent(player, from, from.clone().add(1, 0, 0)));
    }

    private String plainRendered(PlayerMock player, String key) {
        Component rendered = messages.render(messages.key(key), player);
        return PlainTextComponentSerializer.plainText().serialize(rendered);
    }

    @Test
    @DisplayName("a reader who logged off before the deferred tick gets no command run and the executed marker cleared, in memory and in storage (UltiMail#76 on the real scheduler)")
    void deferredCommandsAreRolledBackWhenTheReaderQuits(ServerMock server) {
        TestTime time = new TestTime(server);
        PlayerMock reader = new PlayerMock(server, "RewardedReader") {
            // MockBukkit does not implement isConnected(). This fixture has one session.
            @Override
            public boolean isConnected() {
                return isOnline();
            }
        };
        server.addPlayer(reader);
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

        // The reader logs off before the next tick. The global lane still runs the tick's task
        // (an entity-lane task of a departed player would end RETIRED, unrun, leaving the marker
        // set forever); the task sees the reader offline, runs nothing and clears the marker.
        reader.disconnect();
        time.advanceTicks(3);
        server.getPluginManager().callEvent(
                new com.destroystokyo.paper.event.server.ServerTickEndEvent(3, 0, 0));

        assertThat(reader.nextComponentMessage())
                .as("no attached command was dispatched for the departed reader").isNull();
        assertThat(mail.isCommandsExecuted())
                .as("the task ran on the global lane and cleared the marker").isFalse();
        MailData stored = plugin.getDataOperator(MailData.class).getById(mail.getId());
        assertThat(stored).isNotNull();
        assertThat(stored.isCommandsExecuted())
                .as("the cleared marker reached storage, so the next read runs the commands").isFalse();
    }

    private static void drain(PlayerMock player) {
        while (player.nextComponentMessage() != null) {
            continue;
        }
    }
}
