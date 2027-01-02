package com.ultikits.plugins.mail.gui;

import com.ultikits.plugins.mail.config.MailConfig;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.plugins.mail.utils.MockBukkitHelper;
import com.ultikits.plugins.mail.utils.StoredMails;
import com.ultikits.plugins.mail.utils.TestHelper;
import com.ultikits.plugins.mail.utils.TestMessages;
import com.ultikits.plugins.mail.utils.TestScheduler;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.entities.WhereCondition;
import com.ultikits.ultitools.exceptions.DataAccessException;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.Query;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.testkit.ui.TestLayout;
import com.ultikits.ultitools.ui.CloseReason;
import com.ultikits.ultitools.ui.UiResult;
import com.ultikits.ultitools.ui.UiService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The mailbox GUI's click handler rendering the outcome of a claim, and re-running a mail's
 * attached commands after a refused record (UltiKits/UltiMail#31).
 * <p>
 * Claim tests drive dialog selections. Deferred command tests call the detail handler directly. The player is a real MockBukkit player so the messages read are the ones the
 * player receives, rendered from the module's real English catalogue.
 */
@DisplayName("MailboxGUI claim rendering (UltiKits/UltiMail#31)")
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class MailboxGUIClaimTest {

    private ServerMock server;
    private PlayerMock player;
    private MailService mailService;
    private final DialogProbe dialogs = new DialogProbe();
    private UiService ui;
    private TestMessages messages;
    private MailboxGUI gui;

    @BeforeEach
    void setUp() {
        server = MockBukkitHelper.bootstrapServer();
        ui = dialogs.ui;
        messages = TestMessages.forCode("en");
        player = server.addPlayer("reader");
        player.setOp(true);
        mailService = mock(MailService.class);
        when(mailService.getInbox(any())).thenReturn(new ArrayList<>());
        gui = new MailboxGUI(ui, new TestScheduler(), messages, player, mailService);
    }

    @AfterEach
    void tearDown() {
        TestHelper.cleanupMocks();
        MockBukkitHelper.safeUnmock();
    }

    @Test
    void emptyInboxUsesPage() {
        gui.open();
        org.mockito.Mockito.verify(ui).page(org.mockito.ArgumentMatchers.eq(player), any(com.ultikits.ultitools.ui.UiPage.class));
    }

    private void click(MailData mail) {
        when(mailService.getInbox(any())).thenReturn(List.of(mail));
        gui.open();
        dialogs.select(0);
    }

    private List<String> messages() {
        List<String> received = new ArrayList<>();
        String line;
        while ((line = player.nextMessage()) != null) {
            received.add(line);
        }
        return received;
    }

    /** The plain text of a rendered catalogue line, in the test's own catalogue. */
    private String text(String key, com.ultikits.ultitools.text.Arg... args) {
        return PlainTextComponentSerializer.plainText()
                .serialize(messages.render(messages.key(key), (java.util.Locale) null, args));
    }

    private String body() {
        assertThat(dialogs.choice.body()).hasSize(1);
        return TestMessages.plainOf(dialogs.choice.body().getFirst(), messages);
    }

    /**
     * A native dialog shows 174 pixels at 1280x720 and GUI scale 3: 9 for each line, 18 around the text and 22 for
     * each row of two buttons.
     */
    static void assertPlainFits(com.ultikits.ultitools.ui.Choice<?> choice, String body) {
        int lines = body.lines().mapToInt(line -> PlainLines.wrap(line).size()).sum();
        assertThat(choice.columns()).isEqualTo(2);
        assertThat(lines * 9 + 18 + 22 * Math.ceilDiv(choice.options().size(), 2)).as(body).isLessThanOrEqualTo(174);
    }

    private String pages() {
        StringBuilder content = new StringBuilder();
        while (true) {
            boolean attachment = TestMessages.plainOf(dialogs.choice.options().getFirst().label(), messages)
                    .equals(text("mail.gui.claim"));
            body().lines().skip(attachment ? 3 : 2).forEach(content::append);
            assertPlainFits(dialogs.choice, body());
            if (!turned()) return content.toString();
        }
    }

    private boolean turned() {
        var next = dialogs.choice.options().stream()
                .filter(option -> TestMessages.plainOf(option.label(), messages).equals(text("mail.gui.next_page"))).findFirst();
        next.ifPresent(option -> dialogs.selectAction(option.value()));
        return next.isPresent();
    }

    @Test
    void plainLongParagraphUsesOneBodyPerPage() {
        var mail = new MailData();
        mail.setId("paragraph");
        mail.setContent("Q&A" + "字".repeat(497));
        click(mail);
        var content = new StringBuilder();
        for (int page = 1; ; page++) {
            assertThat(page).isLessThanOrEqualTo(4);
            body().lines().skip(2).forEach(content::append);
            if (!turned()) break;
        }
        assertThat(content.toString()).isEqualTo(mail.getContent());
    }

    /** Claim, reply, back, both page buttons and delete take three rows, and the notice about commands up to four lines. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void plainLetterKeepsItsButtonsInView(boolean commands) {
        var mail = unclaimedMailWithItems();
        mail.setSenderUuid(java.util.UUID.randomUUID().toString());
        mail.setSenderName("W".repeat(16));
        mail.setContent("字".repeat(500));
        if (commands) {
            mail.setCommands("[\"reward\"]");
            org.mockito.Mockito.doAnswer(call -> {
                call.<Runnable>getArgument(2).run();
                return null;
            }).when(mailService).executeMailCommandsDeferred(any(), any(), any());
        }
        click(mail);
        if (commands) assertFeedback(text("mail.commands.not_recorded"));
        var content = new StringBuilder();
        int most = 0;
        do {
            assertPlainFits(dialogs.choice, body());
            most = Math.max(most, dialogs.choice.options().size());
            body().lines().filter(line -> line.startsWith("字")).forEach(content::append);
        } while (turned());
        assertThat(most).isEqualTo(6);
        assertThat(content.toString()).isEqualTo(mail.getContent());
    }

    @Test
    void everyClickShowsFullBody() {
        MailData mail = new MailData();
        String body = "<red>文字".repeat(500) + " END";
        mail.setId("body");
        mail.setContent(body);
        click(mail);
        assertThat(pages()).isEqualTo(body);
        assertThat(messages()).isEmpty();

        mail.setRead(true);
        click(mail);
        assertThat(pages()).isEqualTo(body);
        assertThat(messages()).isEmpty();
    }

    @Test
    void sentMailStaysReadOnly() {
        MailData mail = unclaimedMailWithItems();
        mail.setRead(false);
        mail.setReceiverName("Alex");
        mail.setCommands("[\"reward\"]");
        mail.setContent("Sent body");
        when(mailService.getSentMails(any())).thenReturn(List.of(mail));
        new SentboxGUI(ui, new TestScheduler(), messages, player, mailService).open();
        assertThat(TestMessages.plainOf(dialogs.choice.options().getFirst().label(), messages)).contains("Alex");
        dialogs.select(0);
        assertThat(body().lines()).contains("Sent body");
        assertThat(dialogs.choice.options()).hasSize(1);
        dialogs.select(0);
        org.mockito.Mockito.verify(mailService, org.mockito.Mockito.never()).claimAttachment(any(), any());
        org.mockito.Mockito.verify(mailService, org.mockito.Mockito.never()).markAsRead(any());
        org.mockito.Mockito.verify(mailService, org.mockito.Mockito.never()).executeMailCommandsDeferred(any(), any(), any());
        assertThat(messages()).isEmpty();
    }

    @Test
    void returnToOriginalPageAndClampAfterRemoval() {
        List<MailData> mails = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            MailData mail = new MailData();
            mail.setId("id-" + i);
            mail.setSubject("subject-" + i);
            mails.add(mail);
        }
        when(mailService.getInbox(any())).thenReturn(mails);
        gui.open();
        assertThat(dialogs.options()).hasSize(8);
        dialogs.select(7);
        dialogs.select(1);
        assertThat(TestMessages.plainOf(dialogs.choice.title(), messages)).isEqualTo("subject-8");
        dialogs.select(0);
        assertThat(dialogs.options()).hasSize(3);
        mails.removeLast();
        dialogs.select(1);
        assertThat(messages()).anyMatch(line -> line.contains(text("mail.gui.gone")));
        assertThat(dialogs.options()).hasSize(2);
        assertFeedback(text("mail.gui.gone"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void queuedClaimRequiresLivingPlayer(boolean die) {
        var scheduler = new TestScheduler();
        gui = new MailboxGUI(ui, scheduler, messages, player, mailService);
        var mail = unclaimedMailWithItems();
        when(mailService.claimAttachment(mail, player)).thenReturn(MailService.ClaimResult.notRecorded());
        var tasks = new ArrayList<Runnable>();
        click(mail);
        scheduler.entityOverride = tasks::add;
        dialogs.select(0);
        if (die) player.setHealth(0);
        assertThat(player.isOnline()).isTrue();
        tasks.removeFirst().run();
        org.mockito.Mockito.verify(mailService, org.mockito.Mockito.times(die ? 0 : 1)).claimAttachment(mail, player);
    }

    @ParameterizedTest
    @EnumSource(CloseReason.class)
    void closedDetailNeverClaims(CloseReason reason) {
        click(unclaimedMailWithItems());
        var detail = dialogs.choice;
        dialogs.result.complete(new UiResult.Closed<>(reason));
        assertThat(dialogs.choice).isSameAs(detail);
        org.mockito.Mockito.verify(mailService, org.mockito.Mockito.never()).claimAttachment(any(), any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void queuedReadCannotRunAfterDisconnectOrDeath(boolean disconnect) {
        var scheduler = new TestScheduler();
        var tasks = new ArrayList<Runnable>();
        var mail = mailWithCommands("late", "[\"reward\"]");
        when(mailService.getInbox(any())).thenReturn(List.of(mail));
        new MailboxGUI(ui, scheduler, messages, player, mailService).open();
        scheduler.entityOverride = tasks::add;
        dialogs.select(0);
        if (disconnect) player.disconnect();
        else player.setHealth(0);
        tasks.removeFirst().run();
        org.mockito.Mockito.verify(mailService, org.mockito.Mockito.never()).markAsRead(any());
        org.mockito.Mockito.verify(mailService, org.mockito.Mockito.never()).executeMailCommandsDeferred(any(), any(), any());
    }

    @Test
    void closedWhileClaimQueryIsPending() {
        var scheduler = new TestScheduler();
        var tasks = new ArrayList<Runnable>();
        gui = new MailboxGUI(ui, scheduler, messages, player, mailService);
        click(unclaimedMailWithItems());
        scheduler.asyncOverride = tasks::add;
        dialogs.select(0);
        dialogs.result.complete(new UiResult.Closed<>(CloseReason.PLAYER));
        tasks.removeFirst().run();
        org.mockito.Mockito.verify(mailService, org.mockito.Mockito.never()).claimAttachment(any(), any());
    }

    @Test
    void retiredExecutorCannotClaim() {
        var scheduler = new TestScheduler();
        gui = new MailboxGUI(ui, scheduler, messages, player, mailService);
        var mail = unclaimedMailWithItems();
        when(mailService.getInbox(any())).thenReturn(List.of(mail));
        click(mail);
        var attempts = new ArrayList<Runnable>();
        scheduler.entityOverride = task -> {
            attempts.add(task);
            throw new java.util.concurrent.RejectedExecutionException();
        };
        assertThat(dialogs.choice.options()).hasSize(3);
        dialogs.select(0);
        assertThat(attempts).hasSize(1);
        org.mockito.Mockito.verify(mailService, org.mockito.Mockito.never()).claimAttachment(any(), any());
    }

    @Test
    void longSubjectAlsoAppearsInScrollableBody() {
        var mail = unclaimedMailWithItems();
        mail.setSubject("字".repeat(197) + "END");
        click(mail);
        assertThat(pages()).contains(mail.getSubject());
    }

    @Test
    void titleUsesDisplayWidthAndKeepsSurrogatePairs() {
        var mail = unclaimedMailWithItems();
        for (String prefix : List.of("字".repeat(11), "a".repeat(21) + "😀", "a".repeat(23))) {
            mail.setSubject(prefix + "字字");
            click(mail);
            assertThat(TestMessages.plainOf(dialogs.choice.title(), messages)).isEqualTo(prefix + "…");
            assertThat(pages()).contains(mail.getSubject());
        }
        mail.setSubject("字".repeat(12));
        click(mail);
        assertThat(TestMessages.plainOf(dialogs.choice.title(), messages)).isEqualTo(mail.getSubject());
    }

    private void assertFeedback(String expected) {
        assertThat(body().lines().findFirst()).contains(expected);
    }

    @Test
    void alreadyClaimedFeedbackAppearsAboveList() {
        var mail = unclaimedMailWithItems();
        click(mail);
        mail.setClaimed(true);
        dialogs.select(0);
        assertFeedback(text("mail.claim.already_claimed"));
        assertThat(messages()).anyMatch(line -> line.contains(text("mail.claim.already_claimed")));
    }

    @Test
    void revokedPermissionBlocksClaim() {
        click(unclaimedMailWithItems());
        player.setOp(false);
        dialogs.select(0);
        assertThat(messages()).anyMatch(line -> line.contains(text("mail.recall.no_permission")));
        org.mockito.Mockito.verify(mailService, org.mockito.Mockito.never()).claimAttachment(any(), any());
    }

    @Test
    void removedLetterCannotBeClaimed() {
        click(unclaimedMailWithItems());
        when(mailService.getInbox(any())).thenReturn(List.of());
        dialogs.select(0);
        var scope = TestLayout.scope(dialogs.layout, java.util.Locale.ENGLISH,
                t -> messages.render(t, java.util.Locale.ENGLISH));
        assertThat(TestLayout.record(dialogs.layout, scope).lines())
                .contains(text("mail.gui.gone"), text("mail.gui.empty"));
        assertThat(messages()).anyMatch(line -> line.contains(text("mail.gui.gone")));
        org.mockito.Mockito.verify(mailService, org.mockito.Mockito.never()).claimAttachment(any(), any());
    }

    @Test
    void fullInventoryBlocksClaim() {
        MailData mail = unclaimedMailWithItems();
        click(mail);
        when(mailService.getItemCount(mail)).thenReturn(1);
        for (int i = 0; i < 36; i++) player.getInventory().setItem(i, new ItemStack(Material.STONE));
        dialogs.select(0);
        assertFeedback(text("mail.claim.inventory_full_one", Arg.number("slots", 1)));
        assertThat(messages()).anyMatch(line -> line.contains(text("mail.claim.inventory_full_one", com.ultikits.ultitools.text.Arg.number("slots", 1))));
        org.mockito.Mockito.verify(mailService, org.mockito.Mockito.never()).claimAttachment(any(), any());
    }

    private MailData unclaimedMailWithItems() {
        MailData mail = new MailData();
        mail.setId("mail-9");
        mail.setRead(true);
        mail.setItems("payload");
        when(mailService.attachmentPreview(mail)).thenReturn(new ItemStack[0]);
        mail.setClaimed(false);
        return mail;
    }

    @Test
    @DisplayName("a claim that could not be recorded is reported as refused, never as a success")
    void aClaimThatCouldNotBeRecordedIsReportedAsRefused() {
        MailData mail = unclaimedMailWithItems();
        when(mailService.getItemCount(mail)).thenReturn(1);
        when(mailService.claimAttachment(mail, player)).thenReturn(MailService.ClaimResult.notRecorded());

        click(mail);
        org.mockito.Mockito.verify(mailService, org.mockito.Mockito.never()).claimAttachment(any(), any());
        dialogs.select(0);

        assertFeedback(text("mail.claim.not_recorded"));
        List<String> received = messages();
        assertThat(received).anyMatch(m -> m.contains(text("mail.claim.not_recorded")));
        assertThat(received).noneMatch(m -> m.contains(text("mail.claim.success_one",
                com.ultikits.ultitools.text.Arg.number("count", 1))));
    }

    @Test
    @DisplayName("control: a recorded claim still reports its success with the item count")
    void aRecordedClaimReportsSuccess() {
        MailData mail = unclaimedMailWithItems();
        when(mailService.getItemCount(mail)).thenReturn(1);
        when(mailService.claimAttachment(mail, player))
                .thenAnswer(call -> {
                    mail.setClaimed(true);
                    return MailService.ClaimResult.claimed(new ItemStack[]{new ItemStack(Material.DIAMOND)});
                });
        mail.setSubject("Gift");
        mail.setRead(false);
        mail.setCommands("[\"reward\"]");

        click(mail);
        org.mockito.Mockito.verify(mailService, org.mockito.Mockito.never()).claimAttachment(any(), any());
        dialogs.select(0);

        assertFeedback(text("mail.claim.success_one", Arg.number("count", 1)));
        assertThat(TestMessages.plainOf(dialogs.choice.title(), messages)).isEqualTo("Gift");
        assertThat(dialogs.choice.options()).extracting(option -> TestMessages.plainOf(option.label(), messages))
                .containsExactly(text("mail.gui.back"), text("mail.gui.delete"));
        dialogs.select(0);
        assertFeedback(text("mail.gui.total_one", Arg.number("count", 1)));
        org.mockito.Mockito.verify(mailService).markAsRead(mail);
        org.mockito.Mockito.verify(mailService).executeMailCommandsDeferred(org.mockito.ArgumentMatchers.eq(player), org.mockito.ArgumentMatchers.eq(mail), any());
        assertThat(messages()).anyMatch(m ->
                m.contains(text("mail.claim.success_one", com.ultikits.ultitools.text.Arg.number("count", 1))));
    }

    /** Wires a real MailService over the mocked storage for the deferred-command tests. */
    private MailService realService(UltiToolsPlugin plugin) throws Exception {
        return realService(plugin, new TestScheduler());
    }

    private MailService realService(UltiToolsPlugin plugin, Scheduler scheduler) throws Exception {
        MailService service = new MailService();
        TestHelper.injectField(service, "plugin", plugin);
        TestHelper.injectField(service, "config", new MailConfig());
        TestHelper.injectField(service, "messages", TestMessages.forCode("en"));
        TestHelper.injectField(service, "scheduler", scheduler);
        TestHelper.injectField(service, "clock", java.time.Clock.systemUTC());
        service.init();
        return service;
    }

    /**
     * After a refused marker write the reader is told nothing ran and to read the mail again - which
     * has to be true in the GUI as well. So this drives a real {@link MailService} over a storage
     * stub and a player that records the commands it runs, and reads the commands that ran and the
     * mail's own flag: the first click's marker write fails, the second succeeds; a third click must
     * not run anything again.
     */
    @Test
    @DisplayName("a refused marker write is retried on the next click, and the commands run exactly once")
    @SuppressWarnings("unchecked")
    void refusedCommandsRunExactlyOnceAcrossClicks() throws Exception {
        List<String> ran = new ArrayList<>();
        PlayerMock reader = new PlayerMock(server, "commandreader") {
            // MockBukkit does not implement isConnected(). This fixture has one session.
            @Override
            public boolean isConnected() {
                return isOnline();
            }

            @Override
            public boolean performCommand(String command) {
                ran.add(command);
                return true;
            }
        };
        server.addPlayer(reader);
        UltiToolsPlugin plugin = TestHelper.mockUltiToolsPlugin();
        DataOperator<MailData> operator = mock(DataOperator.class);
        TestHelper.runTransactions(operator);
        Query<MailData> query = mock(Query.class);
        when(query.where(anyString())).thenReturn(query);
        when(query.eq(any())).thenReturn(query);
        when(query.list()).thenReturn(new ArrayList<>());
        when(operator.query()).thenReturn(query);
        StoredMails stored = StoredMails.in(operator);
        boolean[] markerWritesFail = {true};
        doAnswer(inv -> {
            if (markerWritesFail[0] && ((MailData) inv.getArgument(0)).isCommandsExecuted()) {
                throw new DataAccessException("connection lost");
            }
            return stored.updateIf(inv);
        }).when(operator).updateIf(any(MailData.class), any(WhereCondition[].class));
        when(plugin.getDataOperator(any())).thenReturn((DataOperator) operator);
        MailService service = realService(plugin);
        MailboxGUI page = new MailboxGUI(ui, new TestScheduler(), messages, reader, service);
        MailData mail = new MailData();
        stored.track(mail).setId("mail-10");
        mail.setRead(false);
        mail.setCommands("[\"give %player% diamond 1\"]");

        assertThat(TestMessages.plainOf(page.handleMailClick(mail), messages)).isEqualTo(text("mail.commands.not_recorded"));
        assertThat(ran).isEmpty();
        assertThat(mail.isCommandsExecuted()).isFalse();
        markerWritesFail[0] = false;
        page.handleMailClick(mail);
        page.handleMailClick(mail);

        service.dispatchPendingCommands();
        assertThat(ran).containsExactly("give commandreader diamond 1");
        assertThat(mail.isCommandsExecuted()).isTrue();
    }

    /**
     * A real {@link MailService} over a storage stub whose reader records the commands it runs and
     * whether the page was still inside the click when each ran.
     */
    private final class ClickRig {
        final List<String> ran = new ArrayList<>();
        final List<Boolean> ranInsideClick = new ArrayList<>();
        final boolean[] insideClick = {false};
        final MailService service;
        final MailboxGUI page;
        final StoredMails stored;

        @SuppressWarnings("unchecked")
        ClickRig() throws Exception {
            PlayerMock reader = new PlayerMock(server, "clickreader") {
                // MockBukkit does not implement isConnected(). This fixture has one session.
                @Override
                public boolean isConnected() {
                    return isOnline();
                }

                @Override
                public boolean performCommand(String command) {
                    ran.add(command);
                    ranInsideClick.add(insideClick[0]);
                    return true;
                }
            };
            server.addPlayer(reader);
            UltiToolsPlugin plugin = TestHelper.mockUltiToolsPlugin();
            DataOperator<MailData> operator = mock(DataOperator.class);
            TestHelper.runTransactions(operator);
            Query<MailData> query = mock(Query.class);
            when(query.where(anyString())).thenReturn(query);
            when(query.eq(any())).thenReturn(query);
            when(query.list()).thenReturn(new ArrayList<>());
            when(operator.query()).thenReturn(query);
            stored = StoredMails.in(operator);
            when(plugin.getDataOperator(any())).thenReturn((DataOperator) operator);
            // The SERVICE's scheduler records what the click deferred instead of running it inline
            // (7.x: the deferral lives in MailService#executeMailCommandsDeferred), so the
            // "not inside the click" claim is observable.
            TestScheduler deferring = new TestScheduler();
            deferring.entityOverride = task -> deferred = task;
            deferring.globalOverride = task -> deferred = task;
            service = realService(plugin, deferring);
            page = new MailboxGUI(ui, new TestScheduler(), messages, reader, service);
        }

        void click(MailData mail) {
            stored.track(mail);
            insideClick[0] = true;
            try {
                page.handleMailClick(mail);
            } finally {
                insideClick[0] = false;
            }
        }

        void runDeferred() {
            deferred.run();
            service.dispatchPendingCommands();
            deferred = null;
        }
    }

    /** The single task the deferring scheduler stored, to be run by hand. */
    private static Runnable deferred;

    private static MailData mailWithCommands(String id, String commandsJson) {
        MailData mail = new MailData();
        mail.setId(id);
        mail.setRead(false);
        mail.setCommands(commandsJson);
        return mail;
    }

    @Test
    @DisplayName("a mail's attached commands do not run inside the click handler: they are deferred off the click (UltiMail#43)")
    void commandsAreDeferredOutOfTheClick() throws Exception {
        ClickRig rig = new ClickRig();
        MailData mail = mailWithCommands("mail-11", "[\"first %player%\",\"second\",\"third\"]");

        rig.click(mail);

        assertThat(rig.ran).as("nothing runs while the click event is being handled").isEmpty();
        assertThat(mail.isCommandsExecuted()).as("the executed marker is written in the click, before any command runs").isTrue();

        rig.runDeferred();

        assertThat(rig.ran).containsExactly("first clickreader", "second", "third");
        assertThat(rig.ranInsideClick).as("every command ran after the click returned").containsOnly(false);
    }

    @Test
    @DisplayName("control: a second click on the same mail runs nothing again")
    void aSecondClickRunsNothingAgain() throws Exception {
        ClickRig rig = new ClickRig();
        MailData mail = mailWithCommands("mail-12", "[\"once\"]");

        rig.click(mail);
        rig.click(mail);
        rig.runDeferred();
        rig.click(mail);

        assertThat(rig.ran).containsExactly("once");
    }
}
