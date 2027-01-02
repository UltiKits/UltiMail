package com.ultikits.plugins.mail.gui;

import com.ultikits.plugins.mail.UltiMail;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.plugins.mail.utils.TestMessages;
import com.ultikits.plugins.mail.utils.TestScheduler;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.testkit.ui.TestDialogs;
import com.ultikits.ultitools.testkit.ui.TestLayout;
import com.ultikits.ultitools.ui.Choice;
import com.ultikits.ultitools.ui.UiIcon;
import com.ultikits.ultitools.ui.layout.Node;
import com.ultikits.ultitools.ui.layout.BuildScope;
import com.ultikits.ultitools.ui.layout.UiComponent;
import com.ultikits.ultitools.ui.layout.LayoutPart;
import com.ultikits.ultitools.ui.layout.Theme;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import com.ultikits.ultitools.ui.Layout;
import com.ultikits.ultitools.ui.UiPage;
import com.ultikits.ultitools.ui.UiService;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.ArrayList;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@UltiToolsTest(UltiMail.class)
class MailboxPageTest {
    @Autowired private UiService ui;

    /** MockBukkit does not implement effectiveName(), which aborts a test instead of failing it. */
    static ItemStack item(Material material, int amount) {
        return new ItemStack(material, amount) {
            @Override
            public Component effectiveName() {
                String name = material.name().toLowerCase(Locale.ROOT).replace('_', ' ');
                return Component.translatable(material).fallback(Character.toUpperCase(name.charAt(0)) + name.substring(1));
            }
        };
    }

    // The test server always has the panel pack. Present the explicit fallback through the
    // real page driver so plain buttons have to survive the same dialog/session checks.
    @Test
    @SuppressWarnings("unchecked")
    void plainClaim(ServerMock server, TestDialogs dialogs) {
        var player = server.addPlayer("reader");
        player.setOp(true);
        var plain = mock(UiService.class);
        when(plain.page(eq(player), any(UiPage.class))).thenAnswer(call -> {
            UiPage<Object, Object> flow = call.getArgument(1);
            return UiPage.of(flow.initial()).<Object>view(state ->
                    (Choice<?>) ((Layout<?>) flow.view(state)).fallback()).onAsync(flow::on).show(ui, player);
        });
        var time = new TestTime(server);
        var service = mock(MailService.class);
        var mail = new MailData();
        mail.setId("gift");
        mail.setSubject("Gift");
        mail.setContent("Hello");
        mail.setItems("payload");
        when(service.getInbox(any())).thenReturn(java.util.List.of(mail));
        when(service.attachmentPreview(mail)).thenReturn(new ItemStack[]{item(Material.DIAMOND, 1)});
        when(service.claimAttachment(mail, player)).thenAnswer(call -> {
            mail.setClaimed(true);
            return MailService.ClaimResult.claimed(new ItemStack[]{item(Material.DIAMOND, 1)});
        });
        new MailboxGUI(plain, new TestScheduler(), TestMessages.forCode("en"), player, service).open();
        time.advanceTicks(20);
        assertThat(dialogs.layout(player)).isEmpty();
        String button = dialogs.current(player).orElseThrow().buttons().stream()
                .filter(label -> label.contains("Gift")).findFirst().orElseThrow();
        dialogs.clickName(player, button);
        time.advanceTicks(20);
        assertThat(String.join("\n", dialogs.current(player).orElseThrow().body()).lines()).contains("Hello");
        verify(service, never()).claimAttachment(any(), any());
        dialogs.clickName(player, "Claim attachments");
        time.advanceTicks(20);
        verify(service).claimAttachment(mail, player);
        assertThat(dialogs.current(player).orElseThrow().buttons()).doesNotContain("Claim attachments");
        dialogs.clickName(player, "Back to list");
        time.advanceTicks(20);
        assertThat(dialogs.current(player).orElseThrow().title()).contains("Inbox");
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh"})
    void packedAndPlain(String code, ServerMock server, TestDialogs dialogs) {
        var player = server.addPlayer("W".repeat(16));
        player.setOp(true);
        var messages = TestMessages.forCode(code);
        var time = new TestTime(server);
        var service = mock(MailService.class);
        var mails = new ArrayList<MailData>();
        for (int i = 0; i < 9; i++) {
            var mail = new MailData();
            mail.setId("m" + i);
            mail.setSenderName(player.getName());
            mail.setSubject((code.equals("en") ? "W" : "字").repeat(200));
            mail.setContent((code.equals("en") ? "word " : "测试长正文").repeat(1000));
            mail.setItems("payload");
            mails.add(mail);
        }
        var first = mails.getFirst();
        first.setCommands("[\"reward\"]");
        doAnswer(call -> {
            call.<Runnable>getArgument(2).run();
            return null;
        }).when(service).executeMailCommandsDeferred(eq(player), eq(first), any());
        when(service.getInbox(any())).thenReturn(mails);
        when(service.attachmentPreview(first)).thenReturn(new ItemStack[]{item(Material.DIAMOND, 1)});
        when(service.claimAttachment(first, player)).thenAnswer(call -> {
            first.setClaimed(true);
            return MailService.ClaimResult.claimed(new ItemStack[]{item(Material.DIAMOND, 1)});
        });
        new MailboxGUI(ui, new TestScheduler(), messages, player, service).open();
        time.advanceTicks(20);
        assertThat(dialogs.layout(player)).isPresent();
        dialogs.clickKey(player, "read-m0");
        time.advanceTicks(20);
        assertThat(dialogs.layout(player)).isPresent();
        verify(service, never()).claimAttachment(any(), any());
        assertThat(dialogs.layout(player).orElseThrow().lines()).anyMatch(line ->
                line.contains(code.equals("en") ? "attached commands" : "附带命令"));
        dialogs.clickKey(player, "claim-m0");
        time.advanceTicks(20);
        verify(service).claimAttachment(first, player);
        assertThat(dialogs.layout(player)).isPresent();
        dialogs.clickKey(player, "back-m0");
        time.advanceTicks(20);
        assertThat(dialogs.layout(player)).isPresent();
        dialogs.close(player);

        var probe = new DialogProbe();
        new MailboxGUI(probe.ui, new TestScheduler(), messages, player, service).open();
        var locale = Locale.forLanguageTag(code);
        var scope = TestLayout.scope(probe.layout, locale, t -> messages.render(t, locale));
        assertThat(TestLayout.plainPages(probe.layout, scope)).isNotEmpty();
        assertThat(probe.layout.noTitle()).isTrue();
        checkSize(probe.layout, scope, code + " inbox");
        var shortName = server.addPlayer("Maple");
        shortName.setOp(true);
        var scenic = new DialogProbe();
        new MailboxGUI(scenic.ui, new TestScheduler(), messages, shortName, service).open();
        checkSize(scenic.layout, scope, code + " inbox with scenery");
        var drawing = TestLayout.record(probe.layout, scope);
        assertThat(drawing.targets()).filteredOn(target -> "read-m0".equals(target.key()))
                .singleElement().satisfies(target -> assertThat(target.hint()).contains(player.getName(), first.getSubject()));
        probe.select(0);
        checkSize(probe.layout, scope, code + " long");
        // Back, next, delete; then also previous.
        assertThat(probe.choice.options()).hasSize(3);
        probe.select(1);
        assertThat(probe.choice.options()).hasSize(4);
        probe.select(0);
        assertThat(probe.options()).hasSize(8);
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh"})
    void attachmentPages(String code, ServerMock server, TestDialogs dialogs) {
        var player = server.addPlayer("Maple");
        player.setOp(true);
        var time = new TestTime(server);
        var service = mock(MailService.class);
        var mail = new MailData();
        mail.setId("harbor");
        mail.setSenderUuid(player.getUniqueId().toString());
        mail.setSenderName("W".repeat(16));
        mail.setSubject("Harbor");
        mail.setContent("Welcome!\nEnjoy the festival.");
        mail.setItems("payload");
        var gifts = new ItemStack[]{item(Material.DIAMOND, 2), item(Material.EMERALD, 5),
                item(Material.BREAD, 8), item(Material.BOOK, 4)};
        when(service.getInbox(any())).thenReturn(java.util.List.of(mail));
        when(service.attachmentPreview(mail)).thenReturn(gifts);
        when(service.claimAttachment(mail, player)).thenAnswer(call -> {
            mail.setClaimed(true);
            return MailService.ClaimResult.claimed(gifts);
        });
        new MailboxGUI(ui, new TestScheduler(), TestMessages.forCode(code), player, service).open();
        time.advanceTicks(20);
        dialogs.clickKey(player, "read-harbor");
        time.advanceTicks(20);
        assertThat(dialogs.layout(player).orElseThrow().lines()).contains("×2", "×5", "×8").doesNotContain("×4");
        dialogs.clickKey(player, "next");
        time.advanceTicks(20);
        assertThat(dialogs.layout(player).orElseThrow().lines()).contains("×4");
        dialogs.clickKey(player, "claim-harbor");
        time.advanceTicks(20);
        var claimed = dialogs.layout(player).orElseThrow();
        assertThat(claimed.lines()).contains("×2", "×5", "×8", code.equals("en") ? "Claimed" : "已领取");
        assertThat(claimed.targets()).noneMatch(t -> "claim-harbor".equals(t.key()));
        verify(service).claimAttachment(mail, player);
        verify(service).markAsRead(mail);
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh"})
    void sentStationery(String code, ServerMock server, TestDialogs dialogs) {
        var player = server.addPlayer("W".repeat(16));
        player.setOp(true);
        var messages = TestMessages.forCode(code);
        var service = mock(MailService.class);
        var mails = new ArrayList<MailData>();
        when(service.getSentMails(any())).thenReturn(mails);
        var probe = new DialogProbe();
        var sent = new SentboxGUI(probe.ui, new TestScheduler(), messages, player, service);
        sent.open();
        var locale = Locale.forLanguageTag(code);
        var scope = TestLayout.scope(probe.layout, locale, t -> messages.render(t, locale));
        checkSize(probe.layout, scope, code + " empty sent");
        boolean en = code.equals("en");
        for (int i = 0; i < 9; i++) {
            var mail = new MailData();
            mail.setId("s" + i);
            mail.setReceiverName(player.getName());
            mail.setSubject((en ? "W" : "字").repeat(200));
            mail.setContent((en ? "word " : "测试长正文").repeat(100));
            mail.setItems("payload");
            mails.add(mail);
        }
        var shortName = server.addPlayer("Maple");
        shortName.setOp(true);
        var first = mails.getFirst();
        when(service.attachmentPreview(first)).thenReturn(new ItemStack[]{item(Material.DIAMOND, 3)});
        sent.open();
        checkSize(probe.layout, scope, code + " sent list");
        new SentboxGUI(probe.ui, new TestScheduler(), messages, shortName, service).open();
        checkSize(probe.layout, scope, code + " sent with scenery");
        var list = TestLayout.record(probe.layout, scope);
        assertThat(list.targets()).filteredOn(t -> t.clickable()).hasSize(9);
        assertThat(list.targets()).filteredOn(t -> "read-s0".equals(t.key())).singleElement()
                .satisfies(t -> assertThat(t.hint()).contains(first.getSubject(), first.getReceiverName()));
        probe.selectAction(list.clickKey("read-s0"));
        checkSize(probe.layout, scope, code + " sent long");
        assertThat(TestLayout.record(probe.layout, scope).targets()).noneMatch(t -> t.key() != null && t.key().startsWith("claim-"));
        mails.subList(1, mails.size()).clear();
        first.setSubject("Harbor");
        first.setContent("Welcome");
        sent.open();
        checkSize(probe.layout, scope, code + " sent card");
        assertThat(canvas(probe.layout, scope).height()).isEqualTo(90);
        probe.select(0);
        checkSize(probe.layout, scope, code + " sent preview");
        assertThat(probe.choice.options()).hasSize(1);

        var time = new TestTime(server);
        player = shortName;
        new SentboxGUI(ui, new TestScheduler(), messages, player, service).open();
        time.advanceTicks(20);
        assertThat(dialogs.layout(player).orElseThrow().lines()).contains(en ? "Sent mail" : "发件箱", "Harbor", en ? "Unread" : "对方未读",
                en ? "Unclaimed items" : "附件未领取");
        dialogs.clickKey(player, "read-s0");
        time.advanceTicks(20);
        var letter = dialogs.layout(player).orElseThrow();
        assertThat(letter.lines()).contains("Welcome", "×3", en ? "Unclaimed items" : "附件未领取");
        assertThat(letter.targets()).filteredOn(t -> t.clickable()).extracting(t -> t.key()).containsExactly("back-s0");
        first.setClaimed(true);
        first.setRead(true);
        dialogs.clickKey(player, "back-s0");
        time.advanceTicks(20);
        assertThat(dialogs.layout(player).orElseThrow().lines()).contains(en ? "Read" : "对方已读",
                en ? "Claimed items" : "附件已领取");
        verify(service, never()).markAsRead(any());
        verify(service, never()).claimAttachment(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh"})
    void visibleResults(String code, ServerMock server) {
        var player = server.addPlayer("Maple");
        player.setOp(true);
        var messages = TestMessages.forCode(code);
        var service = mock(MailService.class);
        var probe = new DialogProbe();
        var gui = new MailboxGUI(probe.ui, new TestScheduler(), messages, player, service);
        var mail = new MailData();
        mail.setId("result");
        mail.setSubject("Q&A");
        mail.setContent("<blue>".repeat(85));
        mail.setCommands("[\"reward\"]");
        when(service.getInbox(any())).thenReturn(java.util.List.of(mail));
        var gifts = new ItemStack[]{item(Material.BOOK, 1)};
        when(service.attachmentPreview(mail)).thenReturn(gifts);
        doAnswer(call -> {
            call.<Runnable>getArgument(2).run();
            return null;
        }).when(service).executeMailCommandsDeferred(eq(player), eq(mail), any());
        for (String result : java.util.List.of("command", "both", "refused", "full", "already", "claimed", "gone")) {
            mail.setItems(result.equals("command") ? null : "payload");
            mail.setClaimed(false);
            mail.setCommandsExecuted(!result.equals("command") && !result.equals("both"));
            gui.open();
            var locale = Locale.forLanguageTag(code);
            var scope = TestLayout.scope(probe.layout, locale, t -> messages.render(t, locale));
            if (result.equals("gone")) when(service.getInbox(any())).thenReturn(java.util.List.of());
            probe.select(0);
            switch (result) {
                case "already" -> mail.setClaimed(true);
                case "full" -> when(service.getItemCount(mail)).thenReturn(37);
                case "refused" -> when(service.claimAttachment(mail, player)).thenReturn(MailService.ClaimResult.notRecorded());
                case "claimed" -> when(service.claimAttachment(mail, player)).thenAnswer(call -> {
                    mail.setClaimed(true);
                    return MailService.ClaimResult.claimed(gifts);
                });
            }
            if (mail.isCommandsExecuted() && !result.equals("gone")) probe.select(0);
            when(service.getItemCount(mail)).thenReturn(1);
            var display = TestLayout.record(probe.layout, scope);
            if (result.equals("gone")) {
                assertThat(display.lines()).contains(scope.plain(com.ultikits.ultitools.text.Text.of(messages.key("mail.gui.gone"))));
            } else {
                String body = TestMessages.plainOf(probe.choice.body().getFirst(), messages);
                if (probe.choice.columns() == 2) MailboxGUIClaimTest.assertPlainFits(probe.choice, body);
                String expected = body.lines().findFirst().orElseThrow();
                assertThat(String.join("", display.lines())).as(result).contains(expected);
            }
            if (!mail.isCommandsExecuted()) {
                assertThat(display.lines()).anyMatch(line -> line.startsWith("<blue>"));
                assertThat(display.targets()).anyMatch(t -> "next".equals(t.key()));
            }
        }
    }

    @Test
    void longOverridesKeepActions(ServerMock server) {
        var player = server.addPlayer("Maple");
        player.setOp(true);
        var messages = TestMessages.forCode("en");
        messages.overridePanelLabels("&n" + "Long label ".repeat(32));
        var service = mock(MailService.class);
        var probe = new DialogProbe();
        var mail = new MailData();
        mail.setId("long");
        mail.setItems("payload");
        mail.setContent("Hello");
        when(service.getInbox(any())).thenReturn(java.util.List.of(mail));
        when(service.getSentMails(any())).thenReturn(java.util.List.of(mail));
        when(service.attachmentPreview(mail)).thenReturn(new ItemStack[]{item(Material.BOOK, 1)});
        when(service.claimAttachment(mail, player)).thenReturn(MailService.ClaimResult.notRecorded());
        new SentboxGUI(probe.ui, new TestScheduler(), messages, player, service).open();
        var scope = TestLayout.scope(probe.layout, Locale.ENGLISH, t -> messages.render(t, Locale.ENGLISH));
        probe.selectAction(TestLayout.record(probe.layout, scope).clickKey("read-long"));
        probe.selectAction(TestLayout.record(probe.layout, scope).clickKey("back-long"));
        new MailboxGUI(probe.ui, new TestScheduler(), messages, player, service).open();
        probe.selectAction(TestLayout.record(probe.layout, scope).clickKey("read-long"));
        probe.selectAction(TestLayout.record(probe.layout, scope).clickKey("claim-long"));
        var result = TestLayout.record(probe.layout, scope);
        assertThat(result.targets()).anyMatch(t -> "read-long".equals(t.key()));
        probe.selectAction(result.clickKey("more-result"));
        probe.selectAction(TestLayout.record(probe.layout, scope).clickKey("back"));
        verify(service).claimAttachment(mail, player);
    }

    @ParameterizedTest
    @CsvSource({"en,false", "zh,false", "en,true", "zh,true"})
    void nameColumnFitsTheVisiblePage(String code, boolean sent, ServerMock server) {
        var player = server.addPlayer("reader");
        player.setOp(true);
        var messages = TestMessages.forCode(code);
        var service = mock(MailService.class);
        var mails = new ArrayList<MailData>();
        for (int i = 0; i < 10; i++) {
            var mail = new MailData();
            mail.setId("m" + i);
            mail.setSubject("Welcome");
            String name = i == 6 ? "LongPlayerName16" : "Player" + i;
            if (sent) mail.setReceiverName(name);
            else mail.setSenderName(name);
            mails.add(mail);
        }
        var probe = new DialogProbe();
        if (sent) {
            when(service.getSentMails(any())).thenReturn(mails);
            new SentboxGUI(probe.ui, new TestScheduler(), messages, player, service).open();
        } else {
            when(service.getInbox(any())).thenReturn(mails);
            new MailboxGUI(probe.ui, new TestScheduler(), messages, player, service).open();
        }
        var locale = Locale.forLanguageTag(code);
        var scope = TestLayout.scope(probe.layout, locale, t -> messages.render(t, locale));
        assertNameColumn(probe.layout, scope, 119, sent ? 8 : 7);
        assertThat(TestLayout.record(probe.layout, scope).targets())
                .anyMatch(t -> "read-m6".equals(t.key()) && t.hint().contains("LongPlayerName16"));
        probe.select(sent ? 8 : 7);
        assertNameColumn(probe.layout, scope, 167, sent ? 2 : 3);
    }

    private static void assertNameColumn(Layout<?> layout, BuildScope scope, int x, int rows) {
        var positions = new ArrayList<Integer>();
        for (var layer : canvas(layout, scope).layers()) {
            if (layer.child() instanceof Node.Target<?> target && target.child() instanceof Node.Stack<?> row) {
                for (var part : row.layers()) {
                    if (part.child() instanceof Node.Box<?> box && box.child() instanceof Node.Label<?> label
                            && scope.plain(label.text()).contains("Player")) {
                        positions.add(part.x());
                        assertThat(box.style().width()).isEqualTo(211 - part.x());
                    }
                }
            }
        }
        assertThat(positions).hasSize(rows).containsOnly(x);
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh"})
    void attachmentNamesFollowThePageLanguageAndFit(String code, ServerMock server) {
        var player = server.addPlayer("reader");
        player.setOp(true);
        var messages = TestMessages.forCode(code);
        var service = mock(MailService.class);
        var probe = new DialogProbe();
        var mail = new MailData();
        mail.setId("names");
        mail.setSubject("Gift");
        mail.setContent("Hello");
        mail.setItems("payload");
        when(service.getInbox(any())).thenReturn(java.util.List.of(mail));
        when(service.attachmentPreview(mail)).thenReturn(new ItemStack[]{item(Material.GOLDEN_APPLE, 64),
                item(Material.ENCHANTED_GOLDEN_APPLE, 64), item(Material.STICK, 1)});
        try (var names = mockStatic(com.ultikits.ultitools.ui.layout.ItemNames.class)) {
            names.when(() -> com.ultikits.ultitools.ui.layout.ItemNames.of(any(), any(BuildScope.class))).thenAnswer(call -> {
                boolean chinese = call.<BuildScope>getArgument(1).locale().getLanguage().equals("zh");
                return com.ultikits.ultitools.text.Text.plain(switch (call.<ItemStack>getArgument(0).getType()) {
                    case GOLDEN_APPLE -> chinese ? "金苹果" : "Golden Apple";
                    case ENCHANTED_GOLDEN_APPLE -> chinese ? "附魔金苹果" : "Enchanted Golden Apple";
                    default -> "W".repeat(80);
                });
            });
            new MailboxGUI(probe.ui, new TestScheduler(), messages, player, service).open();
            probe.select(0);
            var locale = Locale.forLanguageTag(code);
            var scope = TestLayout.scope(probe.layout, locale, t -> messages.render(t, locale));
            var lines = new ArrayList<String>();
            collectFittingLabels(canvas(probe.layout, scope), scope, lines);
            if (code.equals("en")) assertThat(lines).contains("Golden Apple", "Enchanted", "Golden Apple", "×64");
            else assertThat(lines).contains("金苹果", "附魔金苹果", "×64");
            checkSize(probe.layout, scope, code + " attachment names");
        }
    }

    private static MailData letterFrom(String senderUuid) {
        var mail = new MailData();
        mail.setId("a");
        mail.setSenderUuid(senderUuid);
        mail.setSenderName("W".repeat(16));
        mail.setSubject("W".repeat(20));
        mail.setContent("Hello");
        return mail;
    }

    private static java.util.List<String> keys(DialogProbe probe, BuildScope scope) {
        return TestLayout.record(probe.layout, scope).targets().stream().filter(TestLayout.Target::clickable)
                .map(TestLayout.Target::key).toList();
    }

    private static java.util.List<String> labels(DialogProbe probe, TestMessages messages) {
        return probe.choice.options().stream().map(option -> TestMessages.plainOf(option.label(), messages)).toList();
    }

    @ParameterizedTest
    @CsvSource({"en,false", "zh,false", "en,true", "zh,true"})
    void deletesOnlyAfterTheQuestion(String code, boolean plain, ServerMock server) {
        var player = server.addPlayer("reader");
        player.setOp(true);
        var messages = TestMessages.forCode(code);
        var service = mock(MailService.class, RETURNS_DEEP_STUBS);
        when(service.getConfig().getMaxSubjectLength()).thenReturn(50);
        var mail = letterFrom(java.util.UUID.randomUUID().toString());
        mail.setItems("payload");
        when(service.getInbox(any())).thenReturn(java.util.List.of(mail));
        when(service.attachmentPreview(mail)).thenReturn(new ItemStack[]{item(Material.DIAMOND, 1)});
        var probe = new DialogProbe();
        new MailboxGUI(probe.ui, new TestScheduler(), messages, player, service).open();
        var locale = Locale.forLanguageTag(code);
        var scope = TestLayout.scope(probe.layout, locale, t -> messages.render(t, locale));
        boolean en = code.equals("en");
        probe.select(0);
        assertThat(keys(probe, scope)).contains("back-a", "delete-a", "reply-a", "claim-a");
        checkSize(probe.layout, scope, code + " letter with four buttons");
        var shown = new ArrayList<String>();
        collectFittingLabels(canvas(probe.layout, scope), scope, shown);
        assertThat(shown).contains(en ? "Delete" : "删除", en ? "Reply" : "回复",
                en ? "Back to list" : "返回列表", en ? "Claim attachments" : "领取附件");
        assertThat(labels(probe, messages)).containsExactly(en ? "Claim attachments" : "领取附件", en ? "Reply" : "回复",
                en ? "Back to list" : "返回列表", en ? "Delete" : "删除");

        // Unclaimed items: the question says to claim first and offers no deletion.
        press(probe, scope, plain, "delete-a", 3);
        checkSize(probe.layout, scope, code + " delete refused");
        assertThat(canvas(probe.layout, scope).height()).isEqualTo(117);
        assertThat(keys(probe, scope)).containsExactly("cancel-a");
        assertThat(probe.choice.options()).hasSize(1);
        String first = scope.plain(com.ultikits.ultitools.text.Text.of(messages.key("mail.delete.claim_first")));
        assertThat(String.join("", TestLayout.record(probe.layout, scope).lines())).contains(first);
        assertThat(TestMessages.plainOf(probe.choice.body().getLast(), messages)).endsWith("\n" + first);
        press(probe, scope, plain, "cancel-a", 0);
        assertThat(keys(probe, scope)).contains("claim-a");

        mail.setClaimed(true);
        probe.selectAction(TestLayout.record(probe.layout, scope).clickKey("delete-a"));
        checkSize(probe.layout, scope, code + " delete question");
        assertThat(keys(probe, scope)).containsExactly("cancel-a", "erase-a");
        assertThat(String.join("", TestLayout.record(probe.layout, scope).lines()))
                .contains(scope.plain(com.ultikits.ultitools.text.Text.of(messages.key("mail.delete.final"))));
        verify(service, never()).recordDeletion(any(), any());

        // Claimed state is read again at the click.
        mail.setClaimed(false);
        press(probe, scope, plain, "erase-a", 1);
        verify(service, never()).recordDeletion(any(), any());
        assertThat(keys(probe, scope)).containsExactly("cancel-a");

        mail.setClaimed(true);
        probe.selectAction(TestLayout.record(probe.layout, scope).clickKey("cancel-a"));
        probe.selectAction(TestLayout.record(probe.layout, scope).clickKey("delete-a"));
        press(probe, scope, plain, "erase-a", 1);
        verify(service).recordDeletion(mail, player.getUniqueId());
        assertThat(keys(probe, scope)).contains("read-a");
        assertThat(String.join("", TestLayout.record(probe.layout, scope).lines()))
                .contains(scope.plain(com.ultikits.ultitools.text.Text.of(messages.key("mail.delete.not_recorded"))));

        when(service.recordDeletion(mail, player.getUniqueId())).thenReturn(true);
        probe.selectAction(TestLayout.record(probe.layout, scope).clickKey("read-a"));
        probe.selectAction(TestLayout.record(probe.layout, scope).clickKey("delete-a"));
        press(probe, scope, plain, "erase-a", 1);
        assertThat(keys(probe, scope)).containsExactly("write");
        assertThat(String.join("", TestLayout.record(probe.layout, scope).lines()))
                .contains(scope.plain(com.ultikits.ultitools.text.Text.of(messages.key("mail.delete.success"))));
        checkSize(probe.layout, scope, code + " empty inbox");
        verify(service, times(2)).recordDeletion(mail, player.getUniqueId());
    }

    /** The result of an action is a strip of its own. The header, the mails and the page arrows stay. */
    @ParameterizedTest
    @CsvSource({"en,true", "zh,true", "en,false", "zh,false"})
    void resultKeepsTheHeaderAndTheMails(String code, boolean success, ServerMock server) {
        var player = server.addPlayer("reader");
        player.setOp(true);
        var messages = TestMessages.forCode(code);
        var service = mock(MailService.class);
        var mails = new ArrayList<MailData>();
        for (int i = 0; i < 9; i++) {
            var mail = letterFrom("SYSTEM");
            mail.setId("m" + i);
            mails.add(mail);
        }
        when(service.getInbox(any())).thenAnswer(call -> java.util.List.copyOf(mails));
        when(service.recordDeletion(any(), any())).thenReturn(success);
        var probe = new DialogProbe();
        new MailboxGUI(probe.ui, new TestScheduler(), messages, player, service).open();
        var locale = Locale.forLanguageTag(code);
        var scope = TestLayout.scope(probe.layout, locale, t -> messages.render(t, locale));
        assertThat(probe.leave(messages)).isEqualTo(code.equals("en") ? "Leave" : "离开");
        var before = TestLayout.record(probe.layout, scope);
        assertThat(colors(canvas(probe.layout, scope), scope)).doesNotContain(0x4a2a35);
        int rows = (int) keys(probe, scope).stream().filter(key -> key.startsWith("read-")).count();

        probe.selectAction(before.clickKey("read-m0"));
        probe.selectAction(TestLayout.record(probe.layout, scope).clickKey("delete-m0"));
        probe.selectAction(TestLayout.record(probe.layout, scope).clickKey("erase-m0"));
        checkSize(probe.layout, scope, code + " inbox with a result");
        var after = TestLayout.record(probe.layout, scope);
        assertThat(after.lines()).contains(code.equals("en") ? "Inbox" : "收件箱", "1 / 2");
        assertThat(keys(probe, scope).stream().filter(key -> key.startsWith("read-"))).hasSize(rows);
        assertThat(keys(probe, scope)).contains("next", "write");
        var drawn = colors(canvas(probe.layout, scope), scope);
        assertThat(drawn.contains(0x4a2a35)).isEqualTo(!success);
        var shown = new ArrayList<String>();
        collectFittingLabels(canvas(probe.layout, scope), scope, shown);
        String said = scope.plain(com.ultikits.ultitools.text.Text.of(
                messages.key(success ? "mail.delete.success" : "mail.delete.not_recorded")));
        assertThat(String.join("", shown).replace(" ", "")).contains(said.replace(" ", ""));
    }

    /** In a letter too the result is a strip: 14 pixels for one line, beside the page arrows and above the buttons. */
    @ParameterizedTest
    @CsvSource({"en,1", "zh,1", "en,9", "zh,9"})
    void claimResultIsAStripInTheLetter(String code, int stacks, ServerMock server) {
        var player = server.addPlayer("reader");
        player.setOp(true);
        var messages = TestMessages.forCode(code);
        var service = mock(MailService.class);
        var mail = letterFrom(java.util.UUID.randomUUID().toString());
        mail.setItems("payload");
        var items = new ItemStack[stacks];
        java.util.Arrays.setAll(items, i -> item(Material.DIAMOND, 64));
        when(service.getInbox(any())).thenReturn(java.util.List.of(mail));
        when(service.attachmentPreview(mail)).thenReturn(items);
        when(service.claimAttachment(mail, player)).thenAnswer(call -> {
            mail.setClaimed(true);
            return MailService.ClaimResult.claimed(items);
        });
        var probe = new DialogProbe();
        new MailboxGUI(probe.ui, new TestScheduler(), messages, player, service).open();
        var locale = Locale.forLanguageTag(code);
        var scope = TestLayout.scope(probe.layout, locale, t -> messages.render(t, locale));
        probe.select(0);
        probe.selectAction(TestLayout.record(probe.layout, scope).clickKey("claim-a"));
        checkSize(probe.layout, scope, code + " letter with a result");
        var root = canvas(probe.layout, scope);
        var strip = root.layers().stream().filter(layer -> layer.child() instanceof Node.Stack<?> stack
                && stack.height() == 14).findFirst().orElseThrow();
        assertThat(strip.x()).isZero();
        assertThat(strip.y()).isBetween(112, 116);
        assertThat(((Node.Stack<?>) strip.child()).width()).isEqualTo(stacks > 3 ? 198 : 288);
        assertThat(colors(strip.child(), scope)).contains(0x463444).doesNotContain(0x4a2a35);
        var shown = new ArrayList<String>();
        collectFittingLabels(strip.child(), scope, shown);
        assertThat(shown).hasSize(1).first().asString().contains(String.valueOf(stacks));
    }

    static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> lists() {
        return java.util.stream.Stream.of(false, true).flatMap(sent -> java.util.stream.Stream.of(false, true)
                .flatMap(result -> java.util.stream.IntStream.rangeClosed(sent ? 2 : 1, sent ? 8 : 7)
                        .mapToObj(rows -> org.junit.jupiter.params.provider.Arguments.of(sent, result, rows))));
    }

    /** The framework moves an icon below 16 pixels to the nearest text line, which are 9 pixels apart. */
    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("lists")
    void rowIconsStayInTheirRows(boolean sent, boolean result, int rows, ServerMock server) {
        var player = server.addPlayer("Maple");
        player.setOp(true);
        var service = mock(MailService.class);
        var mails = new ArrayList<MailData>();
        for (int i = 0; i < rows; i++) {
            var mail = new MailData();
            mail.setId("m" + i);
            mail.setSubject("Mail " + i);
            mail.setSenderName("Luna");
            mail.setReceiverName("Luna");
            if (i % 2 == 1) mail.setItems("payload");
            mails.add(mail);
        }
        when(service.getInbox(any())).thenReturn(mails);
        when(service.getSentMails(any())).thenReturn(mails);
        var messages = TestMessages.forCode("en");
        var probe = new DialogProbe();
        new MailboxGUI(probe.ui, new TestScheduler(), messages, player, service, sent)
                .open(result ? com.ultikits.ultitools.text.Text.of(messages.key("mail.delete.success")) : null);
        var scope = TestLayout.scope(probe.layout, Locale.ENGLISH, t -> messages.render(t, Locale.ENGLISH));
        var offsets = new ArrayList<Integer>();
        var moved = new java.util.TreeSet<Integer>();
        for (var layer : canvas(probe.layout, scope).layers()) {
            if (!(layer.child() instanceof Node.Target<?> target) || !String.valueOf(target.key()).startsWith("read-")) continue;
            var row = (Node.Stack<?>) target.child();
            var icon = row.layers().stream().filter(part -> part.x() == 6).findFirst().orElseThrow();
            offsets.add(icon.y());
            assertThat(icon.y() + 8).isLessThanOrEqualTo(row.height());
            if (icon.child() instanceof Node.Icon<?> item && item.size() < 16) moved.add((layer.y() + icon.y()) % 9);
            else assertThat(((Node.Stack<?>) icon.child()).layers()).isNotEmpty();
        }
        assertThat(offsets).hasSize(rows).containsOnly(4);
        assertThat(moved).as("places in a text line").hasSizeLessThanOrEqualTo(1);
    }

    /** The automatic conversion of a drawing says the text of every label with a tooltip twice. */
    @ParameterizedTest
    @CsvSource({"en,false,false", "zh,false,false", "en,true,false", "zh,true,false", "en,false,true", "zh,false,true"})
    void plainEmptyListSaysItOnce(String code, boolean sent, boolean result, ServerMock server, TestDialogs dialogs) {
        var player = server.addPlayer("Steve_Chen");
        player.setLocale(code.equals("en") ? Locale.US : Locale.SIMPLIFIED_CHINESE);
        player.setOp(true);
        dialogs.panelPack(player, false);
        var service = mock(MailService.class);
        var messages = TestMessages.forCode(code);
        var deleted = com.ultikits.ultitools.text.Text.of(messages.key("mail.delete.success"));
        new MailboxGUI(ui, new TestScheduler(), messages, player, service, sent).open(result ? deleted : null);
        new TestTime(server).advanceTicks(20);
        assertThat(dialogs.layout(player)).isEmpty();
        var shown = dialogs.current(player).orElseThrow();
        var expected = new ArrayList<String>();
        if (result) expected.add(TestMessages.plainOf(deleted, messages));
        expected.add(code.equals("en") ? "No mail to show" : "没有可显示的邮件");
        assertThat(shown.body()).containsExactlyElementsOf(expected);
        assertThat(shown.title()).contains("Steve_Chen");
        String write = code.equals("en") ? "Write mail" : "写信";
        String leave = code.equals("en") ? "Leave" : "离开";
        if (sent) assertThat(shown.buttons()).containsExactly(leave);
        else assertThat(shown.buttons()).containsExactly(write, leave);
    }

    private static java.util.List<Integer> colors(Node<?> node, BuildScope scope) {
        var found = new ArrayList<Integer>();
        if (node instanceof Node.Stack<?> stack) stack.layers().forEach(layer -> found.addAll(colors(layer.child(), scope)));
        else if (node instanceof Node.Target<?> target) found.addAll(colors(target.child(), scope));
        else if (node instanceof UiComponent<?> component) found.addAll(colors(component.build(scope), scope));
        else if (node instanceof Node.Box<?> box) {
            if (box.style().fill() != null) found.add(box.style().fill());
            found.addAll(colors(box.child(), scope));
        }
        return found;
    }

    /** A page arrow is 5 by 7 pixels in the middle of a 27 by 16 key. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void arrowsAreDrawnInPixels(boolean next) {
        var target = (Node.Target<Object>) new Harbor<Object>().arrow(next, new Object(), com.ultikits.ultitools.text.Text.plain("x"));
        var key = (Node.Stack<Object>) target.child();
        assertThat(key.width()).isEqualTo(27);
        assertThat(key.height()).isEqualTo(16);
        var dots = key.layers().stream().skip(1).toList();
        assertThat(dots).extracting(layer -> layer.y()).containsExactly(4, 5, 6, 7, 8, 9, 10);
        assertThat(dots).extracting(layer -> layer.x())
                .containsExactly(next ? new Integer[]{11, 12, 13, 14, 13, 12, 11} : new Integer[]{14, 13, 12, 11, 12, 13, 14});
    }

    private static void press(DialogProbe probe, BuildScope scope, boolean plain, String key, int option) {
        probe.selectAction(plain ? probe.choice.options().get(option).value()
                : TestLayout.record(probe.layout, scope).clickKey(key));
    }

    @ParameterizedTest
    @CsvSource({"player,true,true", "system,true,false", "player,false,false"})
    void onlyAnswersPlayersAndOnlyWithThePermission(String sender, boolean mayWrite, boolean reply, ServerMock server) {
        var player = server.addPlayer("reader");
        var api = server.getPluginManager().getPlugin("UltiTools");
        player.addAttachment(api, "ultimail.use", true);
        player.addAttachment(api, "ultimail.send", mayWrite);
        var messages = TestMessages.forCode("en");
        var service = mock(MailService.class);
        when(service.getInbox(any())).thenReturn(java.util.List.of(letterFrom(sender.equals("player")
                ? java.util.UUID.randomUUID().toString() : "SYSTEM")));
        var probe = new DialogProbe();
        new MailboxGUI(probe.ui, new TestScheduler(), messages, player, service).open();
        var scope = TestLayout.scope(probe.layout, Locale.ENGLISH, t -> messages.render(t, Locale.ENGLISH));
        assertThat(keys(probe, scope).contains("write")).isEqualTo(mayWrite);
        assertThat(labels(probe, messages).contains("Write mail")).isEqualTo(mayWrite);
        probe.select(0);
        assertThat(keys(probe, scope).contains("reply-a")).isEqualTo(reply);
        assertThat(labels(probe, messages).contains("Reply")).isEqualTo(reply);
        assertThat(keys(probe, scope)).contains("back-a", "delete-a");
    }

    @Test
    void longOverridesKeepReplyAndDelete(ServerMock server) {
        var player = server.addPlayer("reader");
        player.setOp(true);
        var messages = TestMessages.forCode("en");
        messages.overridePanelLabels("&n" + "Long label ".repeat(32));
        var service = mock(MailService.class);
        var mail = letterFrom(java.util.UUID.randomUUID().toString());
        mail.setContent("word ".repeat(400));
        when(service.getInbox(any())).thenReturn(java.util.List.of(mail));
        var probe = new DialogProbe();
        new MailboxGUI(probe.ui, new TestScheduler(), messages, player, service).open();
        var scope = TestLayout.scope(probe.layout, Locale.ENGLISH, t -> messages.render(t, Locale.ENGLISH));
        checkSize(probe.layout, scope, "long overrides inbox");
        probe.select(0);
        // Without attachments the page arrows share the row with the buttons.
        assertThat(keys(probe, scope)).contains("back-a", "delete-a", "reply-a", "next");
        checkSize(probe.layout, scope, "long overrides letter");
        probe.selectAction(TestLayout.record(probe.layout, scope).clickKey("delete-a"));
        assertThat(keys(probe, scope)).contains("cancel-a", "erase-a");
        checkSize(probe.layout, scope, "long overrides delete question");
    }

    static void collectLabels(Node<?> node, BuildScope scope, java.util.List<String> lines) {
        if (node instanceof Node.Stack<?> stack) stack.layers().forEach(l -> collectLabels(l.child(), scope, lines));
        else if (node instanceof Node.Target<?> target) collectLabels(target.child(), scope, lines);
        else if (node instanceof UiComponent<?> component) collectLabels(component.build(scope), scope, lines);
        else if (node instanceof Node.Box<?> box) collectLabels(box.child(), scope, lines);
        else if (node instanceof Node.Label<?> label) lines.add(scope.plain(label.text()));
    }

    /** Labels that are drawn whole. A wider one would end in an ellipsis. */
    static void collectFittingLabels(Node<?> node, BuildScope scope, java.util.List<String> lines) {
        if (node instanceof Node.Stack<?> stack) stack.layers().forEach(l -> collectFittingLabels(l.child(), scope, lines));
        else if (node instanceof Node.Target<?> target) collectFittingLabels(target.child(), scope, lines);
        else if (node instanceof UiComponent<?> component) collectFittingLabels(component.build(scope), scope, lines);
        else if (node instanceof Node.Box<?> box) {
            if (box.child() instanceof Node.Label<?> label) {
                if (scope.width(label.text(), label.size(), label.bold()) <= box.style().width()) lines.add(scope.plain(label.text()));
            } else collectFittingLabels(box.child(), scope, lines);
        }
    }

    @Test
    void readablePanel(ServerMock server) {
        var player = server.addPlayer("reader");
        player.setOp(true);
        var messages = TestMessages.forCode("en");
        var service = mock(MailService.class);
        var probe = new DialogProbe();
        var mail = new MailData();
        mail.setId("a");
        mail.setSubject("&nGift\nBox");
        mail.setContent("Q&A body R&D <blue> surprise §aok");
        mail.setItems("payload");
        var custom = item(Material.SHIELD, 1);
        var meta = custom.getItemMeta();
        meta.displayName(Component.text("Q&A\nB", NamedTextColor.BLACK, TextDecoration.UNDERLINED));
        custom.setItemMeta(meta);
        when(service.getInbox(any())).thenReturn(java.util.List.of(mail));
        when(service.attachmentPreview(mail)).thenReturn(new ItemStack[]{item(Material.DIAMOND, 3), custom});
        new MailboxGUI(probe.ui, new TestScheduler(), messages, player, service).open();
        assertThat(probe.layout.theme()).isEqualTo(Theme.DARK);
        assertThat(probe.choice.explicitTheme()).isEqualTo(Theme.DARK);
        assertThat(probe.layout.footer()).isNull();
        assertInboxIcon(probe.layout, true);
        var resolved = new ArrayList<Component>();
        java.util.function.Function<com.ultikits.ultitools.text.Text, Component> resolve = text -> {
            Component value = messages.render(text, Locale.ENGLISH);
            resolved.add(value);
            return value;
        };
        var list = TestLayout.record(probe.layout, TestLayout.scope(probe.layout, Locale.ENGLISH, resolve));
        assertThat(resolved).contains(Component.text("New"), Component.text("1 unread"));
        assertThat(list.targets().stream().filter(t -> "read-a".equals(t.key())).findFirst().orElseThrow().hint()).contains("[Has Items]\nTime:", "&nGift\nBox");
        mail.setItems(null);
        new MailboxGUI(probe.ui, new TestScheduler(), messages, player, service).open();
        assertInboxIcon(probe.layout, false);
        mail.setItems("payload");
        probe.select(0);
        assertThat(probe.layout.theme()).isEqualTo(Theme.DARK);
        assertThat(probe.choice.explicitTheme()).isEqualTo(Theme.DARK);
        var scope = TestLayout.scope(probe.layout, Locale.ENGLISH, resolve);
        var detail = TestLayout.record(probe.layout, scope);
        checkSize(probe.layout, scope, "gifts");
        assertThat(probe.layout.noTitle()).isTrue();
        assertThat(resolved).contains(Component.text("&nGift Box"), Component.text("Claim attachments"),
                Component.text("Back to list"), Component.text("Q&A B × 1"));
        assertThat(detail.lines()).contains("&nGift Box", "Diamond", "×3", "Q&A B", "×1")
                .noneMatch(line -> line.contains("item.minecraft.") || line.contains("block.minecraft."))
                .contains("Q&A body R&D <blue> surprise ok");
        assertThat(detail.targets()).anyMatch(t -> t.hint() != null && t.hint().contains("Q&A\nB"));
        assertThat(probe.choice.body()).extracting(t -> TestMessages.plainOf(t, messages))
                .anyMatch(line -> line.contains("Q&A\nB"));
    }

    @Test
    void panelWidthUsesFallbackEvenAtTheEndOfALine() {
        var messages = TestMessages.forCode("zh");
        var item = com.ultikits.ultitools.text.Text.literal(Component.translatable(Material.DIAMOND).fallback("Diamond"));
        var scope = TestLayout.scope(Layout.builder(item).root(Node.text(item)).build(),
                Locale.CHINESE, t -> messages.render(t, Locale.CHINESE));
        assertThat(scope.plain(item)).isEqualTo("Diamond");
    }

    @Test
    void snowfieldLetter(ServerMock server) {
        var player = server.addPlayer("Tester1");
        player.setOp(true);
        var messages = TestMessages.forCode("zh");
        var service = mock(MailService.class);
        var probe = new DialogProbe();
        var mail = new MailData();
        mail.setId("snow");
        mail.setSubject("从北方雪原寄来的考察手记");
        mail.setSenderName("Iris");
        String body = """
                Maple，见信好。
                天刚亮，我们就过了北边最后一座桥。河面结了一层厚厚的冰，冰下还能看清石头的纹路。两行小脚印一直通到云杉林深处。
                中午风停了。我们在山脚找到了地图上那间小屋，推开门时，一只雪狐从壁炉旁探出头来。它嘴里叼着一颗红色的浆果。
                我们把火生起来，在桌上摊开地图。原本该有村庄的地方，现在只剩下几座蓝冰堆成的小丘。站在屋顶上朝西望，远处倒是有一小缕炊烟，时断时续，像有人在给我们指路。
                我在小屋门口插了一支火把，又在桥的两头各放了一盏灯。等你下次带着面包来，顺着灯光就能找到我们。
                午后我们沿着那道烟往西走。山的背面藏着一处温泉，岸边整整齐齐排着四只木船，船底都积了雪。我们清理出一只，在泉眼旁坐了很久，才明白为什么这里的河没有全部冻住。随队的地图师说，春天一到，河水就会绕过山谷，流进新港。原来我们一直在往家走，只是走了一条弯路。
                写下这几行字的时候，外面又下起雪了。那只狐狸睡在门边，把鼻尖藏在尾巴下面。我把最后一块面包分成了两半，留了一半给明早出发的自己，另一半给途经这里的下一位旅人。要是晚上的烟花也能照到北边的天空，记得替我多放一支。等到河面解冻，我们就带着新地图回去。 Iris""";
        assertThat(body).hasSize(500);
        mail.setContent(body);
        when(service.getInbox(any())).thenReturn(java.util.List.of(mail));
        new MailboxGUI(probe.ui, new TestScheduler(), messages, player, service).open();
        var inboxScope = TestLayout.scope(probe.layout, Locale.CHINESE, t -> messages.render(t, Locale.CHINESE));
        assertThat(inboxScope.width(com.ultikits.ultitools.text.Text.plain("Tester1 10 封"),
                com.ultikits.ultitools.ui.layout.FontSize.BODY, false)).isLessThanOrEqualTo(52);
        probe.select(0);
        var scope = TestLayout.scope(probe.layout, Locale.CHINESE, t -> messages.render(t, Locale.CHINESE));
        StringBuilder read = new StringBuilder();
        int pages = 0;
        do {
            var drawing = TestLayout.record(probe.layout, scope);
            assertThat(++pages).isLessThanOrEqualTo(5);
            int lastY = 0;
            for (var layer : canvas(probe.layout, scope).layers()) {
                if (layer.x() != 10 || layer.y() < 54 || !(layer.child() instanceof Node.Box<?> box)
                        || !(box.child() instanceof Node.Label<?> label)) continue;
                String line = scope.plain(label.text());
                assertThat(line).isNotBlank().doesNotMatch("^[，。！？].*");
                assertThat(scope.width(label.text(), label.size(), false)).isLessThanOrEqualTo(267);
                if (lastY != 0 && !body.contains("\n" + line)) assertThat(layer.y() - lastY).isEqualTo(9);
                lastY = layer.y();
                read.append(line);
            }
            if (pages == 1) assertThat(read.toString()).contains("一颗红色的浆果。");
            if (drawing.targets().stream().noneMatch(t -> "next".equals(t.key()))) break;
            probe.selectAction(drawing.clickKey("next"));
        } while (true);
        assertThat(read.toString()).isEqualTo(body.replace("\n", ""));
        System.out.println("Snowfield letter pages " + pages);
    }

    private static Node.Stack<?> canvas(Layout<?> layout, BuildScope scope) {
        return (Node.Stack<?>) (layout.root() instanceof UiComponent<?> component
                ? component.build(scope) : layout.root());
    }

    // Public layout input only. TestLayout does not expose the client-side font encoding.
    private static void checkSize(Layout<?> layout, BuildScope scope, String page) {
        var leave = layout.parts().style(layout.theme(), LayoutPart.LEAVE, layout.partState());
        var plate = layout.parts().style(layout.theme(), LayoutPart.PLATE, layout.partState());
        assertThat(plate.fill()).isEqualTo(0x151929);
        assertThat(leave.fill()).isEqualTo(0x252c41);
        assertThat(leave.textColor()).isEqualTo(0xc0c9df);
        assertThat(leave.topLeftRadius()).isZero();
        var root = canvas(layout, scope);
        assertThat(root.width()).isEqualTo(288);
        assertThat(root.height()).isLessThanOrEqualTo(162);
        int size = jsonBytes(root, scope);
        System.out.println(page + " layout JSON bytes " + size);
        assertThat(size).isGreaterThan(2000).isLessThan(120 * 1024);
    }

    static int jsonBytes(Node<?> root, BuildScope scope) {
        return new com.google.gson.GsonBuilder()
                .registerTypeAdapter(Node.class, (com.google.gson.JsonSerializer<Node<?>>)
                        (node, type, context) -> node instanceof UiComponent<?> component
                                ? context.serialize(component.build(scope), Node.class) : context.serialize(node, node.getClass()))
                .create().toJson(root, Node.class).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
    }

    private static void assertInboxIcon(Layout<?> layout, boolean gift) {
        var root = (Node.Stack<?>) layout.root();
        assertThat(root.width()).isEqualTo(288);
        assertThat(root.height()).isLessThanOrEqualTo(162);
        assertThat(root.layers()).anyMatch(layer -> layer.child() instanceof Node.Icon<?> icon
                && icon.icon().equals(UiIcon.item(Material.FEATHER)));
        assertThat(root.layers()).anyMatch(layer -> layer.child() instanceof Node.Target<?> target
                && target.child() instanceof Node.Stack<?> row && row.width() == 288
                && row.layers().stream().anyMatch(part -> part.child().equals(new Harbor<>().rowIcon(gift))));
    }
}
