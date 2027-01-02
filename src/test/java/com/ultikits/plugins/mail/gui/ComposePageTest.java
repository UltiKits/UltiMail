package com.ultikits.plugins.mail.gui;

import com.ultikits.plugins.mail.UltiMail;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.plugins.mail.utils.TestMessages;
import com.ultikits.plugins.mail.utils.TestScheduler;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.exceptions.DataAccessException;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.testkit.ui.TestDialogs;
import com.ultikits.ultitools.testkit.ui.TestLayout;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.UiService;
import com.ultikits.ultitools.ui.layout.FormPage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** The page that writes a mail, on the framework's real sessions and storage. Attached items exist exactly once. */
@UltiToolsTest(UltiMail.class)
class ComposePageTest {
    private static final String SEND = "ultimail.send";
    private static int players;

    @Autowired private UiService ui;
    @Autowired private Scheduler scheduler;
    @Autowired private Messages messages;
    @Autowired private MailService service;
    @Autowired private UltiMail plugin;

    private ServerMock server;
    private TestDialogs dialogs;
    private TestTime time;
    private PlayerMock sender;
    private PlayerMock friend;

    @BeforeEach
    void setUp(ServerMock server, TestDialogs dialogs) {
        this.server = server;
        this.dialogs = dialogs;
        time = new TestTime(server);
        if (server.getWorlds().isEmpty()) server.addSimpleWorld("world");
        sender = server.addPlayer("writer" + ++players);
        sender.setLocale(Locale.ENGLISH);
        friend = server.addPlayer("friend" + players);
        allow(SEND);
        allow("ultimail.use");
    }

    private void allow(String permission) {
        sender.addAttachment(server.getPluginManager().getPlugin("UltiTools"), permission, true);
    }

    private void run(String command) {
        server.dispatchCommand(sender, command);
        time.advanceTicks(10);
    }

    private void holdDiamonds() {
        sender.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 3));
    }

    private Map<String, String> typed(String receiver, String subject, String content) {
        return Map.of("receiver", receiver, "subject", subject, "content", content);
    }

    private void submit(String receiver, String subject, String content) {
        dialogs.submit(sender, typed(receiver, subject, content));
        time.advanceTicks(10);
    }

    private int carried() {
        int count = 0;
        for (ItemStack item : sender.getInventory().getContents()) {
            if (item != null && item.getType() == Material.DIAMOND) count += item.getAmount();
        }
        return count + sender.getWorld().getEntitiesByClass(Item.class).stream().map(Item::getItemStack)
                .filter(item -> item.getType() == Material.DIAMOND).mapToInt(ItemStack::getAmount).sum();
    }

    @ParameterizedTest
    @ValueSource(strings = {"sendmail help", "sendmail --chat", "sendmail --chat someone"})
    void explainsTheCommand(String command) {
        run(command);
        assertThat(told()).contains("/sendmail - Write a mail in a window",
                "/sendmail --chat <player> <subject> - Write the message in chat");
        assertThat(dialogs.current(sender)).isEmpty();
    }

    private int mailed() {
        return service.getInbox(friend.getUniqueId()).stream().filter(MailData::hasItems)
                .flatMap(mail -> java.util.Arrays.stream(service.attachmentPreview(mail))).mapToInt(ItemStack::getAmount).sum();
    }

    private List<String> told() {
        var lines = new ArrayList<String>();
        for (var line = sender.nextComponentMessage(); line != null; line = sender.nextComponentMessage()) {
            lines.add(PlainTextComponentSerializer.plainText().serialize(line));
        }
        return lines;
    }

    private String shown() {
        return String.join("\n", dialogs.current(sender).orElseThrow().body());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void sendsWhatWasTyped(boolean pack) {
        dialogs.panelPack(sender, pack);
        run("sendmail " + friend.getName() + " Hello there");
        assertThat(told()).contains("No window? Click to write in chat.");
        if (!pack) {
            assertThat(dialogs.current(sender).orElseThrow().values())
                    .isEqualTo(typed(friend.getName(), "Hello there", ""));
            assertThat(dialogs.current(sender).orElseThrow().buttons()).contains("Send", "Add attachments");
        }
        submit(friend.getName(), "Hello again", "First line\nSecond line");

        assertThat(dialogs.current(sender)).isEmpty();
        assertThat(told()).containsExactly("Mail sent to " + friend.getName() + "!");
        assertThat(service.getInbox(friend.getUniqueId())).singleElement().satisfies(mail -> {
            assertThat(mail.getSubject()).isEqualTo("Hello again");
            assertThat(mail.getContent()).isEqualTo("First line\nSecond line");
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void refusalsAreExplainedAndKeepTextAndItems(boolean pack) {
        dialogs.panelPack(sender, pack);
        run("sendmail");
        dialogs.close(sender);
        time.advanceTicks(5);
        holdDiamonds();
        run("sendmail nobody Gift attach");
        assertThat(carried()).isZero();
        String friendName = friend.getName();
        String longText = "x".repeat(501);
        var refusals = new java.util.LinkedHashMap<Map<String, String>, String>();
        refusals.put(typed(" ", "Gift", "text"), "Enter a player name.");
        refusals.put(typed(friendName, "", "text"), "Enter a subject.");
        refusals.put(typed(friendName, "Gift", " \n "), "Enter a message.");
        refusals.put(typed("NeverJoined", "Gift", "text"), "Player NeverJoined not found!");
        refusals.put(typed(friendName, "s".repeat(51), "text"), "Subject too long! Maximum 50 characters");
        refusals.put(typed(friendName, "Gift", longText), "Content too long! Maximum 500 characters");
        refusals.forEach((values, reason) -> {
            dialogs.submit(sender, values);
            // The panel wraps a long reason.
            await(() -> shown().replaceAll("\\s", "").contains(reason.replace(" ", "")));
            if (!pack) assertThat(dialogs.current(sender).orElseThrow().values()).isEqualTo(values);
            assertThat(carried()).isZero();
        });
        submit(friendName, "Gift", "text");
        assertThat(mailed()).isEqualTo(3);
        assertThat(carried()).isZero();

        // The cooldown after that mail.
        sender.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 2));
        run("sendmail " + friendName + " Again attach");
        submit(friendName, "Again", "text");
        await(() -> shown().replaceAll("\\s", "").contains("toofrequently"));
        dialogs.close(sender);
        time.advanceTicks(5);
        assertThat(carried()).isEqualTo(2);
        assertThat(mailed()).isEqualTo(3);
    }

    /**
     * Names that are not cached and the mailbox are read on a worker. One tick at a time, because the page gives up
     * after 200 ticks. A new page ignores clicks for its first six.
     */
    private void await(java.util.function.BooleanSupplier done) {
        for (int tick = 0; tick < 190 && !done.getAsBoolean(); tick++) {
            time.advanceTicks(1);
            java.util.concurrent.locks.LockSupport.parkNanos(10_000_000);
        }
        time.advanceTicks(10);
        assertThat(done.getAsBoolean()).as(() -> "shown: " + everything() + " told: " + told()).isTrue();
    }

    private String everything() {
        return dialogs.current(sender).map(shown -> shown.title() + shown.body() + shown.buttons()).orElse("")
                + dialogs.layout(sender).map(layout -> layout.lines().toString()).orElse("");
    }

    @ParameterizedTest
    @ValueSource(strings = {"close", "quit", "death", "another", "chat", "stop", "permission"})
    void everyEndReturnsTheItemsOnce(String end) {
        holdDiamonds();
        run("sendmail " + friend.getName() + " Gift attach");
        assertThat(carried()).isZero();
        assertThat(shown()).isNotEmpty();
        told();
        switch (end) {
            case "close" -> dialogs.close(sender);
            case "quit" -> {
                sender.disconnect();
                // The server saves the player in the same call.
                assertThat(carried()).isEqualTo(3);
            }
            case "death" -> sender.setHealth(0);
            case "another" -> run("sendmail " + friend.getName() + " Other");
            case "chat" -> run("sendmail --chat " + friend.getName() + " Other");
            case "stop" -> ComposePage.settleAll();
            default -> {
                sender.addAttachment(server.getPluginManager().getPlugin("UltiTools"), SEND, false);
                submit(friend.getName(), "Gift", "text");
            }
        }
        time.advanceTicks(10);
        assertThat(carried()).isEqualTo(3);
        assertThat(mailed()).isZero();
        if (!end.equals("quit")) assertThat(told()).containsOnlyOnce("Mail sending cancelled.");
        assertThat(sender.isConversing()).isEqualTo(end.equals("chat"));
        if (end.equals("another")) assertThat(dialogs.current(sender)).isPresent();
    }

    private void openSelector() {
        dialogs.clickKey(sender, "attach", typed("bob", "My subject", "My text"));
        time.advanceTicks(5);
        assertThat(sender.getOpenInventory().getTopInventory().getSize()).isEqualTo(54);
    }

    private void click(int slot, ClickType type) {
        sender.simulateInventoryClick(sender.getOpenInventory(), type, slot);
        time.advanceTicks(5);
    }

    /** Puts the whole stack from the sender's hand into the content area. */
    private void place(int expectedStacks) {
        sender.getOpenInventory().setCursor(sender.getInventory().getItemInMainHand());
        sender.getInventory().setItemInMainHand(ItemStack.empty());
        int slot = expectedStacks - 1;
        click(slot, ClickType.LEFT);
    }

    private ItemStack placed() {
        return sender.getOpenInventory().getTopInventory().getItem(0);
    }

    @ParameterizedTest
    @CsvSource({"confirm,false", "cancel,false", "escape,false", "quit,false", "death,false",
            "confirm,true", "cancel,true", "escape,true", "quit,true", "death,true"})
    void selectorReturnsToThePageWithTheTextAndTheItemsExistOnce(String end, boolean attached) {
        dialogs.panelPack(sender, false);
        holdDiamonds();
        run("sendmail " + friend.getName() + " Gift" + (attached ? " attach" : ""));
        openSelector();
        if (attached) {
            assertThat(placed().getAmount()).isEqualTo(3);
        } else {
            place(1);
            assertThat(placed()).isNotNull();
        }
        assertThat(carried()).isZero();
        switch (end) {
            case "confirm" -> click(AttachmentSelectorPage.CONFIRM_SLOT, ClickType.LEFT);
            case "cancel" -> click(AttachmentSelectorPage.CANCEL_SLOT, ClickType.LEFT);
            case "escape" -> sender.closeInventory(org.bukkit.event.inventory.InventoryCloseEvent.Reason.PLAYER);
            case "quit" -> {
                sender.disconnect();
                assertThat(carried()).isEqualTo(3);
            }
            default -> sender.setHealth(0);
        }
        time.advanceTicks(10);
        if (end.equals("quit") || end.equals("death")) {
            assertThat(dialogs.current(sender)).isEmpty();
            assertThat(carried()).isEqualTo(3);
            return;
        }
        assertThat(dialogs.current(sender).orElseThrow().values()).isEqualTo(typed("bob", "My subject", "My text"));
        assertThat(carried()).isEqualTo(end.equals("confirm") ? 0 : 3);
        assertThat(shown().contains("Attachments: 1")).isEqualTo(end.equals("confirm"));
        dialogs.close(sender);
        time.advanceTicks(5);
        assertThat(carried()).isEqualTo(3);
    }

    @Test
    void quitBetweenTheSelectorAndThePageReturnsTheItems() {
        holdDiamonds();
        run("sendmail " + friend.getName() + " Gift attach");
        openSelector();
        sender.simulateInventoryClick(sender.getOpenInventory(), ClickType.LEFT, AttachmentSelectorPage.CONFIRM_SLOT);
        assertThat(dialogs.current(sender)).isEmpty();
        sender.disconnect();
        assertThat(carried()).isEqualTo(3);
        time.advanceTicks(10);
        assertThat(carried()).isEqualTo(3);
    }

    @Test
    void oneStackWithoutThePermissionForMore() {
        holdDiamonds();
        run("sendmail");
        openSelector();
        place(1);
        assertThat(placed()).isNotNull();
        sender.getInventory().setItemInMainHand(new ItemStack(Material.EMERALD, 2));
        place(2);
        var second = sender.getOpenInventory().getTopInventory().getItem(1);
        assertThat(second == null || second.isEmpty()).isTrue();
        assertThat(sender.getOpenInventory().getCursor().getAmount()).isEqualTo(2);
    }

    @Test
    void permissionForMoreOpensTheSelectorFirst() {
        allow("ultimail.admin.multiattach");
        holdDiamonds();
        run("sendmail " + friend.getName() + " Gift attach");
        assertThat(sender.getOpenInventory().getTopInventory().getSize()).isEqualTo(54);
        assertThat(carried()).isEqualTo(3);
        click(AttachmentSelectorPage.CANCEL_SLOT, ClickType.LEFT);
        time.advanceTicks(5);
        assertThat(dialogs.current(sender)).isPresent();
    }

    private void openWith(MailService mail) {
        ItemStack gift = new ItemStack(Material.DIAMOND, 3);
        new ComposePage(ui, scheduler, messages, sender, mail).open(ComposePage.Draft.BLANK, gift);
        time.advanceTicks(5);
    }

    @Test
    void unknownDeliveryReturnsNothing() {
        var broken = spy(service);
        doAnswer(call -> {
            call.<Consumer<Text>>getArgument(6).accept(Text.plain("could not be confirmed"));
            throw new DataAccessException("lost");
        }).when(broken).sendMail(any(), any(UUID.class), any(), any(), any(), any(), any());
        openWith(broken);
        submit(friend.getName(), "Gift", "text");
        assertThat(dialogs.current(sender)).isEmpty();
        assertThat(carried()).isZero();
        assertThat(told()).containsExactly("could not be confirmed");
    }

    @Test
    void failedStorageKeepsTheItemsAttached() {
        var broken = spy(service);
        doAnswer(call -> {
            call.<Consumer<Text>>getArgument(6).accept(Text.plain("storage failed"));
            return false;
        }).when(broken).sendMail(any(), any(UUID.class), any(), any(), any(), any(), any());
        openWith(broken);
        submit(friend.getName(), "Gift", "text");
        assertThat(shown()).contains("storage failed");
        assertThat(carried()).isZero();
        dialogs.close(sender);
        time.advanceTicks(5);
        assertThat(carried()).isEqualTo(3);
    }

    @Test
    void nameFoundAfterThePageClosedSendsNothing() {
        var slow = spy(service);
        var found = new ArrayList<Consumer<UUID>>();
        doAnswer(call -> found.add(call.getArgument(2))).when(slow)
                .resolveReceiver(any(), any(), any(), any());
        openWith(slow);
        submit(friend.getName(), "Gift", "text");
        sender.disconnect();
        assertThat(carried()).isEqualTo(3);
        found.getFirst().accept(friend.getUniqueId());
        time.advanceTicks(10);
        verify(slow, never()).sendMail(any(), any(UUID.class), any(), any(), any(), any(), any());
        assertThat(carried()).isEqualTo(3);
        assertThat(mailed()).isZero();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void replyGoesBackToTheInbox(boolean pack) {
        dialogs.panelPack(sender, pack);
        assertThat(service.sendMail(friend, sender.getUniqueId(), sender.getName(), "Hi", "How are you?", null)).isTrue();
        String id = service.getInbox(sender.getUniqueId()).getFirst().getId();
        run("mail read");
        await(() -> everything().contains("Hi"));
        if (pack) dialogs.clickKey(sender, "read-" + id);
        else dialogs.clickName(sender, dialogs.current(sender).orElseThrow().buttons().stream()
                .filter(name -> name.contains("Hi")).findFirst().orElseThrow());
        await(() -> everything().contains("How are you?"));
        if (pack) dialogs.clickKey(sender, "reply-" + id);
        else dialogs.clickName(sender, "Reply");
        await(() -> everything().contains("Write mail") && everything().contains("Add attachments"));
        if (!pack) assertThat(dialogs.current(sender).orElseThrow().values()).isEqualTo(typed(friend.getName(), "Re: Hi", ""));
        told();
        submit(friend.getName(), "Re: Hi", "Fine");
        await(() -> everything().contains("Mail sent to " + friend.getName()));
        assertThat(service.getInbox(friend.getUniqueId())).singleElement()
                .satisfies(mail -> assertThat(mail.getContent()).isEqualTo("Fine"));
        assertThat(told()).containsExactly("Mail sent to " + friend.getName() + "!");
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh", "long"})
    void drawsEveryStateWithinTheLimits(String code) {
        String language = code.equals("zh") ? "zh" : "en";
        var texts = TestMessages.forCode(language);
        if (code.equals("long")) texts.overridePanelLabels("&n" + "Long label ".repeat(32));
        var mail = spy(service);
        doAnswer(call -> {
            call.<Consumer<Text>>getArgument(3).accept(Text.of(texts.key("mail.send.lookup_failed"),
                    com.ultikits.ultitools.text.Arg.string("player", "W".repeat(16))));
            return null;
        }).when(mail).resolveReceiver(any(), any(), any(), any());
        var probe = new DialogProbe();
        new ComposePage(probe.ui, new TestScheduler(), texts, sender, mail)
                .open(new ComposePage.Draft("W".repeat(16), "字".repeat(50), "字".repeat(500)), new ItemStack(Material.DIAMOND));
        var locale = Locale.forLanguageTag(language);
        for (boolean refused : new boolean[]{false, true}) {
            var scope = TestLayout.scope(probe.layout, locale, text -> texts.render(text, locale));
            var drawing = TestLayout.record(probe.layout, scope);
            var form = (FormPage<?>) probe.layout.root();
            int bytes = MailboxPageTest.jsonBytes(probe.layout.root(), scope);
            System.out.println(code + " write mail layout JSON bytes " + bytes);
            assertThat(bytes).isGreaterThan(2000).isLessThan(120 * 1024);
            assertThat(form.form().inputs()).hasSize(3);
            if (!code.equals("long")) {
                assertThat(drawing.lines()).contains(language.equals("en") ? "Write mail" : "写信",
                        language.equals("en") ? "Attachments: 1" : "附件 1 组");
                assertThat(String.join("", drawing.lines()).contains(language.equals("en") ? "could not be looked up" : "无法查询"))
                        .isEqualTo(refused);
            }
            if (!refused) {
                probe.selectAction(form.submit(com.ultikits.ultitools.ui.FormResponse.of(form.form(), values(form))));
            }
        }
        ComposePage.cancel(sender);
    }

    private static Map<com.ultikits.ultitools.ui.FormInput<?>, Object> values(FormPage<?> page) {
        var values = new java.util.IdentityHashMap<com.ultikits.ultitools.ui.FormInput<?>, Object>();
        page.form().inputs().forEach(input -> values.put(input, ((com.ultikits.ultitools.ui.TextInput) input).initial()));
        return values;
    }
}
