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
import static org.mockito.Mockito.*;

/** The two pages that write a mail, on the framework's real sessions and storage. Attached items exist exactly once. */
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

    private static Map<String, String> address(String receiver, String subject) {
        return Map.of("receiver", receiver, "subject", subject);
    }

    private static Map<String, String> message(String content) {
        return Map.of("content", content);
    }

    private boolean onFirstPage() {
        return everything().contains("Next");
    }

    private boolean onSecondPage() {
        return everything().contains("Edit subject and attachments");
    }

    private void next(String receiver, String subject) {
        assertThat(onFirstPage()).as(this::everything).isTrue();
        dialogs.submit(sender, address(receiver, subject));
        await(this::onSecondPage);
    }

    private void send(String content) {
        assertThat(onSecondPage()).as(this::everything).isTrue();
        dialogs.submit(sender, message(content));
        time.advanceTicks(10);
    }

    /** From either page, as a sender would: back to the first one if needed, then both. */
    private void submit(String receiver, String subject, String content) {
        if (onSecondPage()) edit(content);
        next(receiver, subject);
        send(content);
    }

    private void edit(String content) {
        dialogs.clickKey(sender, "edit", message(content));
        await(this::onFirstPage);
    }

    private Map<String, Object> values() {
        return dialogs.current(sender).orElseThrow().values();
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
        assertThat(told()).contains("/sendmail [<player>] - Write a mail in a window",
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
            assertThat(values()).isEqualTo(message(""));
            assertThat(shown()).contains("To " + friend.getName() + ": Hello there");
            assertThat(dialogs.current(sender).orElseThrow().buttons()).contains("Send", "Edit subject and attachments");
        }
        edit("Draft text");
        if (!pack) {
            assertThat(values()).isEqualTo(address(friend.getName(), "Hello there"));
            assertThat(dialogs.current(sender).orElseThrow().buttons()).contains("Next", "Add attachments");
        }
        next(friend.getName(), "Hello there");
        if (!pack) assertThat(values()).isEqualTo(message("Draft text"));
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
    void receiverFromTheCommandIsFilledIn(boolean pack) {
        dialogs.panelPack(sender, pack);
        run("sendmail " + friend.getName());
        assertThat(onFirstPage()).isTrue();
        if (!pack) assertThat(values()).isEqualTo(address(friend.getName(), ""));
        sender.nextComponentMessage();
        submit(friend.getName(), "Hello", "text");
        assertThat(service.getInbox(friend.getUniqueId())).singleElement()
                .satisfies(mail -> assertThat(mail.getSubject()).isEqualTo("Hello"));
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
        // The command does not check the receiver, so the send does, and the name can be corrected.
        dialogs.submit(sender, message("text"));
        await(() -> explained("Player nobody not found!"));
        assertThat(onFirstPage()).isTrue();

        var addresses = new java.util.LinkedHashMap<Map<String, String>, String>();
        addresses.put(address(" ", "Gift"), "Enter a player name.");
        addresses.put(address(friendName, ""), "Enter a subject.");
        addresses.put(address("NeverJoined", "Gift"), "Player NeverJoined not found!");
        addresses.put(address(friendName, "s".repeat(51)), "Subject too long! Maximum 50 characters");
        addresses.forEach((values, reason) -> refused(values, reason, pack, true));
        next(friendName, "Gift");
        if (!pack) assertThat(values()).isEqualTo(message("text"));

        refused(message(" \n "), "Enter a message.", pack, false);
        refused(message(longText), "Content too long! Maximum 500 characters", pack, false);
        send("text");
        assertThat(mailed()).isEqualTo(3);
        assertThat(carried()).isZero();

        // The cooldown after that mail.
        sender.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 2));
        run("sendmail " + friendName + " Again attach");
        refused(message("text"), "Sending mail too frequently, please wait!", pack, false);
        dialogs.close(sender);
        time.advanceTicks(5);
        assertThat(carried()).isEqualTo(2);
        assertThat(mailed()).isEqualTo(3);
    }

    private boolean explained(String reason) {
        // The panel wraps a long reason.
        return shown().replaceAll("\\s", "").contains(reason.replace(" ", ""));
    }

    private void refused(Map<String, String> values, String reason, boolean pack, boolean first) {
        dialogs.submit(sender, values);
        await(() -> explained(reason));
        assertThat(onFirstPage()).isEqualTo(first);
        assertThat(onSecondPage()).isEqualTo(!first);
        if (!pack) assertThat(values()).isEqualTo(values);
        assertThat(carried()).isZero();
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
                send("text");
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
        openSelector("bob");
    }

    private void openSelector(String receiver) {
        if (onSecondPage()) edit("My text");
        dialogs.clickKey(sender, "attach", address(receiver, "My subject"));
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
        assertThat(values()).isEqualTo(address("bob", "My subject"));
        assertThat(carried()).isEqualTo(end.equals("confirm") ? 0 : 3);
        assertThat(everything().contains("Attachments: 1")).isEqualTo(end.equals("confirm"));
        next(friend.getName(), "My subject");
        assertThat(values()).isEqualTo(message("My text"));
        assertThat(everything().contains("Edit subject and attachments (1)")).isEqualTo(end.equals("confirm"));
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
        assertThat(onSecondPage()).isTrue();
    }

    private void openWith(MailService mail) {
        openWith(mail, ComposePage.Draft.BLANK);
    }

    private void openWith(MailService mail, ComposePage.Draft draft) {
        ItemStack gift = new ItemStack(Material.DIAMOND, 3);
        new ComposePage(ui, scheduler, messages, sender, mail).open(draft, gift);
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

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void nameFoundAfterThePageClosedSendsNothing(boolean sending) {
        var slow = spy(service);
        var found = new ArrayList<Consumer<UUID>>();
        doAnswer(call -> found.add(call.getArgument(2))).when(slow)
                .resolveReceiver(any(), any(), any(), any());
        openWith(slow, sending ? new ComposePage.Draft(friend.getName(), "Gift", "") : ComposePage.Draft.BLANK);
        if (sending) send("text");
        else dialogs.submit(sender, address(friend.getName(), "Gift"));
        time.advanceTicks(10);
        assertThat(found).hasSize(1);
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
        await(this::onSecondPage);
        if (!pack) assertThat(shown()).contains("To " + friend.getName() + ": Re: Hi");
        told();
        send("Fine");
        await(() -> everything().contains("Mail sent to " + friend.getName()));
        assertThat(service.getInbox(friend.getUniqueId())).singleElement()
                .satisfies(mail -> assertThat(mail.getContent()).isEqualTo("Fine"));
        assertThat(told()).containsExactly("Mail sent to " + friend.getName() + "!");
    }

    /** The sender of the letter was renamed, and another player has the old name now. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void replyReachesTheSenderOfTheLetterUnlessTheNameIsChanged(boolean changed) {
        var renamed = server.addPlayer("renamed" + players);
        var former = spy(renamed);
        doReturn(friend.getName()).when(former).getName();
        assertThat(service.sendMail(former, sender.getUniqueId(), sender.getName(), "Hi", "How are you?", null)).isTrue();
        String id = service.getInbox(sender.getUniqueId()).getFirst().getId();
        holdDiamonds();
        run("mail read");
        await(() -> everything().contains("Hi"));
        dialogs.clickKey(sender, "read-" + id);
        await(() -> everything().contains("How are you?"));
        dialogs.clickKey(sender, "reply-" + id);
        await(this::onSecondPage);
        // Going through the first page and the attachments keeps the receiver.
        openSelector(friend.getName());
        place(1);
        click(AttachmentSelectorPage.CONFIRM_SLOT, ClickType.LEFT);
        time.advanceTicks(10);
        // A changed name is looked up, also when it is the same player's.
        next(changed ? friend.getName().toUpperCase(Locale.ROOT) : friend.getName(), "Re: Hi");
        clear(renamed);
        clear(friend);
        send("Fine");
        await(() -> everything().contains("Mail sent to"));
        var receiver = changed ? friend : renamed;
        var other = changed ? renamed : friend;
        assertThat(service.getInbox(receiver.getUniqueId())).singleElement().satisfies(mail -> assertThat(mail.hasItems()).isTrue());
        assertThat(service.getInbox(other.getUniqueId())).isEmpty();
        // Only the receiver is told that mail has arrived.
        assertThat(receiver.nextComponentMessage()).isNotNull();
        assertThat(other.nextComponentMessage()).isNull();
    }

    private static void clear(PlayerMock player) {
        while (player.nextComponentMessage() != null) { }
    }

    @Test
    void itemsBeyondTheCurrentPermissionAreNotSent() {
        var permission = sender.addAttachment(server.getPluginManager().getPlugin("UltiTools"),
                "ultimail.admin.multiattach", true);
        new ComposePage(ui, scheduler, messages, sender, service).open(
                new ComposePage.Draft(friend.getName(), "Gift", ""),
                new ItemStack(Material.DIAMOND, 1), new ItemStack(Material.DIAMOND, 2));
        time.advanceTicks(10);
        permission.remove();
        refused(message("text"), "Too many attachments! Stack limit: 1", true, false);
        assertThat(mailed()).isZero();
        assertThat(everything()).contains("(2)");
        allow("ultimail.admin.multiattach");
        send("text");
        assertThat(mailed()).isEqualTo(3);
        assertThat(carried()).isZero();
    }

    /** The command that chat offers takes the item from the main hand, so that is where it has to be again. */
    @Test
    void changingToChatTakesTheAttachmentAlong() {
        for (int slot = 0; slot < 4; slot++) sender.getInventory().setItem(slot, new ItemStack(Material.STONE, 64));
        sender.getInventory().setHeldItemSlot(6);
        holdDiamonds();
        run("sendmail " + friend.getName() + " Gift attach");
        assertThat(carried()).isZero();
        run("sendmail --chat " + friend.getName() + " Gift attach");
        assertThat(sender.isConversing()).isTrue();
        assertThat(carried()).isZero();
        sender.acceptConversationInput("text");
        time.advanceTicks(10);
        assertThat(mailed()).isEqualTo(3);
        assertThat(carried()).isZero();
    }

    /** A hand that holds something else by now is left alone. */
    @Test
    void returnedItemsDoNotReplaceTheHeldItem() {
        holdDiamonds();
        run("sendmail " + friend.getName() + " Gift attach");
        sender.getInventory().setItemInMainHand(new ItemStack(Material.STONE));
        dialogs.close(sender);
        time.advanceTicks(5);
        assertThat(sender.getInventory().getItemInMainHand().getType()).isEqualTo(Material.STONE);
        assertThat(carried()).isEqualTo(3);
    }

    /** Both pages without and with a refusal, at 1280x720 and GUI scale 3, where a form has 174 pixels. */
    @ParameterizedTest
    @ValueSource(strings = {"en", "zh", "long"})
    void drawsEveryStateWithinTheLimits(String code) {
        String language = code.equals("zh") ? "zh" : "en";
        boolean overridden = code.equals("long");
        var texts = TestMessages.forCode(language);
        if (overridden) texts.overridePanelLabels("&n" + "Long label ".repeat(32));
        var name = com.ultikits.ultitools.text.Arg.string("player", "W".repeat(16));
        var unknown = Text.of(texts.key("mail.send.lookup_failed"), name);
        var tooLarge = Text.of(texts.key("mail.send.attachments_too_large"));
        var mail = spy(service);
        var found = new boolean[1];
        doAnswer(call -> {
            if (found[0]) call.<Consumer<UUID>>getArgument(2).accept(friend.getUniqueId());
            else call.<Consumer<Text>>getArgument(3).accept(unknown);
            return null;
        }).when(mail).resolveReceiver(any(), any(), any(), any());
        doAnswer(call -> {
            call.<Consumer<Text>>getArgument(6).accept(tooLarge);
            return false;
        }).when(mail).sendMail(any(), any(UUID.class), any(), any(), any(), any(), any());
        var probe = new DialogProbe();
        new ComposePage(probe.ui, new TestScheduler(), texts, sender, mail)
                .open(new ComposePage.Draft("W".repeat(16), "字".repeat(50), "字".repeat(500)), new ItemStack(Material.DIAMOND));
        boolean en = language.equals("en");

        check(probe, texts, language, code + " message", null, 166, 1);
        press(probe);
        check(probe, texts, language, code + " address refused", unknown, 173, 2);
        found[0] = true;
        press(probe);
        press(probe);
        check(probe, texts, language, code + " message refused", tooLarge, 166, 1);
        if (!overridden) {
            assertThat(labels(probe, texts, language)).contains("字".repeat(50),
                    en ? "Edit subject and attachments (1)" : "改标题和附件（附件 1 组）");
        }
        probe.selectAction(secondary(probe).action());
        check(probe, texts, language, code + " address", null, 173, 2);
        if (!overridden) {
            assertThat(labels(probe, texts, language)).contains(en ? "Write mail" : "写信",
                    en ? "Attachments: 1" : "附件 1 组");
        }
        ComposePage.cancel(sender);
    }

    /** A refusal takes the place of the scenery, so the button below the form stays in view. */
    @ParameterizedTest
    @CsvSource({"en,mail.compose.no_receiver,true", "zh,mail.compose.no_receiver,true",
            "en,mail.send.player_not_found,true", "zh,mail.send.player_not_found,true",
            "en,mail.send.cooldown,false", "zh,mail.send.cooldown,false",
            "en,mail.send.items_too_many,false", "zh,mail.send.items_too_many,false"})
    void aRefusalNeedsNoScrolling(String code, String key, boolean first) {
        var texts = TestMessages.forCode(code);
        var reason = Text.of(texts.key(key), com.ultikits.ultitools.text.Arg.string("player", "Nobody_4821"),
                com.ultikits.ultitools.text.Arg.number("max", 1));
        var mail = spy(service);
        doAnswer(call -> {
            if (first) call.<Consumer<Text>>getArgument(3).accept(reason);
            else call.<Consumer<UUID>>getArgument(2).accept(friend.getUniqueId());
            return null;
        }).when(mail).resolveReceiver(any(), any(), any(), any());
        doAnswer(call -> {
            call.<Consumer<Text>>getArgument(6).accept(reason);
            return false;
        }).when(mail).sendMail(any(), any(UUID.class), any(), any(), any(), any(), any());
        var probe = new DialogProbe();
        boolean missing = key.endsWith("no_receiver");
        new ComposePage(probe.ui, new TestScheduler(), texts, sender, mail)
                .open(new ComposePage.Draft(missing ? "" : "Nobody_4821", "Gift", "text"));
        check(probe, texts, code, code + " before " + key, null, missing ? 173 : 166, missing ? 2 : 1);
        press(probe);
        check(probe, texts, code, code + " " + key, reason, first ? 173 : 166, first ? 2 : 1);
        assertThat(labels(probe, texts, code)).contains(first ? code.equals("en") ? "Write mail" : "写信"
                : code.equals("en") ? "To Nobody_4821" : "写给 Nobody_4821");
        ComposePage.cancel(sender);
    }

    private static com.ultikits.ultitools.ui.layout.BuildScope scope(DialogProbe probe, TestMessages texts, String language) {
        var locale = Locale.forLanguageTag(language);
        return TestLayout.scope(probe.layout, locale, text -> texts.render(text, locale));
    }

    /** What the header and the button below the form say. */
    private static List<String> labels(DialogProbe probe, TestMessages texts, String language) {
        var scope = scope(probe, texts, language);
        var found = new ArrayList<String>();
        for (var part : List.of(((FormPage<?>) probe.layout.root()).header(), secondary(probe))) {
            MailboxPageTest.collectLabels(part, scope, found);
        }
        return found;
    }

    private static com.ultikits.ultitools.ui.layout.Node.Target<?> secondary(DialogProbe probe) {
        return (com.ultikits.ultitools.ui.layout.Node.Target<?>) ((FormPage<?>) probe.layout.root()).controls().values()
                .iterator().next();
    }

    private static void press(DialogProbe probe) {
        var form = (FormPage<?>) probe.layout.root();
        probe.selectAction(form.submit(com.ultikits.ultitools.ui.FormResponse.of(form.form(), values(form))));
    }

    private static void check(DialogProbe probe, TestMessages texts, String language, String page, Text refusal,
                              int height, int inputs) {
        var scope = scope(probe, texts, language);
        var form = (FormPage<?>) probe.layout.root();
        int bytes = MailboxPageTest.jsonBytes(probe.layout.root(), scope);
        System.out.println(page + " layout JSON bytes " + bytes);
        assertThat(bytes).isGreaterThan(2000).isLessThan(120 * 1024);
        assertThat(form.form().inputs()).hasSize(inputs);
        assertThat(probe.leave(texts)).isEqualTo(TestMessages.plainOf(Text.of(texts.key("mail.gui.leave")), texts));
        assertThat(probe.layout.parts().style(probe.layout.theme(), com.ultikits.ultitools.ui.layout.LayoutPart.PLATE,
                probe.layout.partState()).fill()).isEqualTo(0x151929);

        // The framework rounds the header up to rows of 9 and puts 10 pixels above every field.
        var header = ((com.ultikits.ultitools.ui.layout.UiComponent<?>) form.header()).build(scope);
        int top = 9 * Math.ceilDiv(((com.ultikits.ultitools.ui.layout.Node.Stack<?>) header).height(), 9);
        int fields = form.form().inputs().stream().mapToInt(input -> ((com.ultikits.ultitools.ui.TextInput) input).maxLines() > 1
                ? 79 : 43).sum();
        assertThat(top + fields + 38 + 22).as(page).isEqualTo(height);
        assertThat(height).as(page).isLessThanOrEqualTo(174);

        // A secondary button is the module's own face: no border around it.
        var face = (com.ultikits.ultitools.ui.layout.Node.Stack<?>) secondary(probe).child();
        assertThat(face.width()).isEqualTo(278);
        assertThat(face.layers()).noneMatch(layer -> layer.child() instanceof com.ultikits.ultitools.ui.layout.Node.Box<?> box
                && box.style().border() != null);

        var shown = new ArrayList<String>();
        MailboxPageTest.collectFittingLabels(header, scope, shown);
        if (refusal != null) {
            String reason = scope.plain(refusal).replace(" ", "");
            assertThat(String.join("", shown).replace(" ", "")).as(page).contains(reason);
        }
    }

    private static Map<com.ultikits.ultitools.ui.FormInput<?>, Object> values(FormPage<?> page) {
        var values = new java.util.IdentityHashMap<com.ultikits.ultitools.ui.FormInput<?>, Object>();
        page.form().inputs().forEach(input -> values.put(input, ((com.ultikits.ultitools.ui.TextInput) input).initial()));
        return values;
    }
}
