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
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.ArrayList;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@UltiToolsTest(UltiMail.class)
class MailboxPageTest {
    @Autowired private UiService ui;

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
        when(service.attachmentPreview(mail)).thenReturn(new ItemStack[]{new ItemStack(Material.DIAMOND)});
        when(service.claimAttachment(mail, player)).thenAnswer(call -> {
            mail.setClaimed(true);
            return MailService.ClaimResult.claimed(new ItemStack[]{new ItemStack(Material.DIAMOND)});
        });
        new MailboxGUI(plain, new TestScheduler(), TestMessages.forCode("en"), player, service).open();
        time.advanceTicks(20);
        assertThat(dialogs.layout(player)).isEmpty();
        String button = dialogs.current(player).orElseThrow().buttons().stream()
                .filter(label -> label.contains("Gift")).findFirst().orElseThrow();
        dialogs.clickName(player, button);
        time.advanceTicks(20);
        assertThat(dialogs.current(player).orElseThrow().body()).contains("Hello");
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
            mail.setContent("<blue>".repeat(85));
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
        when(service.attachmentPreview(first)).thenReturn(new ItemStack[]{new ItemStack(Material.DIAMOND)});
        when(service.claimAttachment(first, player)).thenAnswer(call -> {
            first.setClaimed(true);
            return MailService.ClaimResult.claimed(new ItemStack[]{new ItemStack(Material.DIAMOND)});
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
        var drawing = TestLayout.record(probe.layout, scope);
        assertThat(drawing.targets()).filteredOn(target -> "read-m0".equals(target.key()))
                .singleElement().satisfies(target -> assertThat(target.hint()).contains(player.getName(), first.getSubject()));
        probe.select(0);
        assertThat(probe.choice.options()).hasSize(2);
        probe.select(1);
        assertThat(probe.choice.options()).hasSize(3);
        probe.select(0);
        assertThat(probe.choice.options()).hasSize(9);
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
        mail.setContent("Please collect this surprise before sunset.");
        mail.setItems("payload");
        var custom = new ItemStack(Material.BOOK);
        var meta = custom.getItemMeta();
        meta.displayName(Component.text("My\nBook", NamedTextColor.BLACK, TextDecoration.UNDERLINED));
        custom.setItemMeta(meta);
        when(service.getInbox(any())).thenReturn(java.util.List.of(mail));
        when(service.attachmentPreview(mail)).thenReturn(new ItemStack[]{new ItemStack(Material.DIAMOND, 3), custom});
        new MailboxGUI(probe.ui, new TestScheduler(), messages, player, service).open();
        assertThat(probe.layout.theme()).isEqualTo(Theme.DARK);
        assertThat(probe.choice.explicitTheme()).isEqualTo(Theme.DARK);
        assertThat(probe.layout.footer()).isNull();
        var grid = (Node.Grid<?>) ((Node.Flow<?>) probe.layout.root()).children().getLast();
        var target = (Node.Target<?>) grid.children().getFirst();
        var row = (Node.Flow<?>) ((Node.Box<?>) target.child()).child();
        assertThat(((Node.Icon<?>) row.children().getFirst()).icon()).isEqualTo(UiIcon.item(Material.BUNDLE));
        var resolved = new ArrayList<Component>();
        java.util.function.Function<com.ultikits.ultitools.text.Text, Component> resolve = text -> {
            Component value = messages.render(text, Locale.ENGLISH);
            resolved.add(value);
            return value;
        };
        var list = TestLayout.record(probe.layout, TestLayout.scope(probe.layout, Locale.ENGLISH, resolve));
        assertThat(resolved).contains(Component.text("● Unread"));
        assertThat(list.targets().getFirst().hint()).contains("[Has Items]\nTime:", "&nGift\nBox");
        mail.setItems(null);
        new MailboxGUI(probe.ui, new TestScheduler(), messages, player, service).open();
        grid = (Node.Grid<?>) ((Node.Flow<?>) probe.layout.root()).children().getLast();
        target = (Node.Target<?>) grid.children().getFirst();
        row = (Node.Flow<?>) ((Node.Box<?>) target.child()).child();
        assertThat(((Node.Icon<?>) row.children().getFirst()).icon()).isEqualTo(UiIcon.item(Material.PAPER));
        mail.setItems("payload");
        probe.select(0);
        assertThat(probe.layout.theme()).isEqualTo(Theme.DARK);
        assertThat(probe.choice.explicitTheme()).isEqualTo(Theme.DARK);
        var scope = TestLayout.scope(probe.layout, Locale.ENGLISH, resolve);
        var detail = TestLayout.record(probe.layout, scope);
        assertThat(resolved).contains(Component.text("Gift Box"), Component.text("Claim attachments"),
                Component.text("Back to list"), Component.text("My Book × 1"));
        assertThat(detail.lines()).contains("Gift Box", "Diamond × 3", "My Book × 1")
                .noneMatch(line -> line.contains("item.minecraft.") || line.contains("block.minecraft."))
                .anyMatch(line -> line.contains("surprise"));
        assertThat(detail.targets()).anyMatch(t -> t.hint() != null && t.hint().contains("My\nBook"));
        assertThat(probe.choice.body()).extracting(t -> TestMessages.plainOf(t, messages))
                .anyMatch(line -> line.contains("My\nBook"));
    }
}
