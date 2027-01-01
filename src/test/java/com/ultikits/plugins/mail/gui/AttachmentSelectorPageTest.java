package com.ultikits.plugins.mail.gui;

import com.ultikits.plugins.mail.utils.TestMessages;
import com.ultikits.plugins.mail.utils.TestScheduler;
import com.ultikits.ultitools.abstracts.gui.declarative.widgets.Container;
import com.ultikits.ultitools.abstracts.gui.declarative.widgets.ItemDisplay;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.ui.ClickKind;
import com.ultikits.ultitools.ui.ContainerSnapshot;
import com.ultikits.ultitools.ui.GridClick;
import com.ultikits.ultitools.ui.GridSession;
import com.ultikits.ultitools.ui.SlotContainer;
import com.ultikits.ultitools.ui.UiService;

import com.ultikits.plugins.mail.utils.MockBukkitHelper;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Attachment selector custody on 7.x: the framework container is the item store while the screen
 * is open, and the module is the single custodian once it ends. These tests pin the behaviours the
 * 6.x suite pinned against {@code obliviate} screens, now measured against the {@code UiService}
 * container seam: a confirm hands the selection over (capped at {@code maxItems}, excess returned),
 * and EVERY other ending hands everything back through the player's inventory (UltiKits/UltiMail#27
 * regression class: items lost because a return path forgot them).
 */
@DisplayName("AttachmentSelectorPage (7.x custody)")
class AttachmentSelectorPageTest {

    private org.mockbukkit.mockbukkit.ServerMock server;
    private UiService ui;
    private Scheduler scheduler;
    private TestMessages messages;
    private Player player;
    private SlotContainer container;
    private GridSession session;

    @BeforeEach
    void setUp() {
        // A MockBukkit server, not a bare mock player: item stacks and the Bukkit registries only
        // initialise on a live (mock) server, exactly like the 6.x selector tests did.
        server = MockBukkitHelper.bootstrapServer();
        server.addSimpleWorld("selector");
        ui = mock(UiService.class);
        scheduler = new TestScheduler();
        messages = TestMessages.forCode("en");
        player = server.addPlayer("selector-player");
        container = mock(SlotContainer.class);
        session = mock(GridSession.class);
        lenient().when(ui.container(any())).thenReturn(container);
        lenient().when(container.contents()).thenReturn(emptyContents());
    }

    @AfterEach
    void tearDown() {
        AttachmentSelectorPage.settleOnQuit(player.getUniqueId());
        MockBukkitHelper.safeUnmock();
    }

    private String plain(net.kyori.adventure.text.Component component) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(component);
    }

    private static List<ItemStack> emptyContents() {
        List<ItemStack> contents = new ArrayList<>();
        for (int i = 0; i < AttachmentSelectorPage.CONTENT_SIZE; i++) {
            contents.add(ItemStack.empty());
        }
        return contents;
    }

    private static ItemStack item(Material material, int amount) {
        return new ItemStack(material, amount);
    }

    private AttachmentSelectorPage page(int maxItems, Consumer<ItemStack[]> onConfirm, Runnable onCancel) {
        return new AttachmentSelectorPage(ui, scheduler, messages, player, maxItems, onConfirm, onCancel,
                (owner, items) -> owner.getInventory().addItem(items));
    }

    private static List<ItemStack> contentsWith(ItemStack... items) {
        List<ItemStack> contents = emptyContents();
        for (int i = 0; i < items.length; i++) {
            contents.set(i, items[i]);
        }
        return contents;
    }

    /** The plain text of a rendered catalogue line, for console-free assertions. */
    private String rendered(String key) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(messages.render(messages.key(key), (java.util.Locale) null));
    }

    private List<String> playerMessages() {
        List<String> received = new ArrayList<>();
        String line;
        while ((line = ((org.mockbukkit.mockbukkit.entity.PlayerMock) player).nextMessage()) != null) {
            received.add(line);
        }
        return received;
    }

    private static int countType(org.bukkit.inventory.Inventory inventory, Material material) {
        int total = 0;
        for (ItemStack stack : inventory.getStorageContents()) {
            if (stack != null && stack.getType() == material) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    private ItemDisplay button(AttachmentSelectorPage page, int slot) {
        return ((Container) page.build(null)).getChildren().stream()
                .filter(ItemDisplay.class::isInstance).map(ItemDisplay.class::cast)
                .filter(icon -> icon.getSlot() == slot).findFirst().orElseThrow();
    }

    @Test
    void toolbarCountsStacksAcrossAllSlots() {
        var page = page(1, items -> { }, () -> { });
        assertThat(button(page, 45).getIcon().itemType()).isEqualTo(Material.BARRIER.getKey());
        assertThat(button(page, 53).getIcon().itemType()).isEqualTo(Material.EMERALD.getKey());
        for (int slot : List.of(46, 47, 48, 50, 51, 52)) {
            var filler = button(page, slot);
            assertThat(filler.getIcon().itemType()).isEqualTo(Material.GRAY_STAINED_GLASS_PANE.getKey());
            assertThat(filler.getClickHandler()).isNull();
        }
        var paper = button(page, 49);
        assertThat(paper.getClickHandler()).isNull();
        assertThat(paper.getIcon().itemType()).isEqualTo(Material.PAPER.getKey());
        assertThat(plain(messages.shared(paper.getIcon().name()))).contains("0/1");
        var contents = contentsWith(item(Material.STONE, 64));
        contents.set(44, item(Material.DIRT, 4));
        when(container.contents()).thenReturn(contents);
        var over = button(page, 49).getIcon();
        assertThat(plain(messages.shared(over.name()))).contains("2/1");
        assertThat(plain(messages.shared(over.lore().getFirst()))).contains("1");
        contents.set(0, ItemStack.empty());
        assertThat(plain(messages.shared(button(page, 49).getIcon().name()))).contains("1/1");
    }

    @Test
    void defaultsUseWhiteButtonTextAndShortChestTitles() {
        for (String lang : List.of("en", "zh")) {
            var catalogue = TestMessages.forCode(lang);
            for (String key : List.of("mail.gui.entry", "mail.gui.pending", "mail.lore.read",
                    "mail.gui.claim", "mail.gui.previous_page", "mail.gui.next_page", "mail.gui.back",
                    "mail.lore.from", "mail.lore.to", "mail.lore.time", "mail.gui.empty",
                    "mail.lore.unread", "mail.sent.status.read", "mail.sent.status.unread")) {
                assertThat(catalogue.template(key)).contains("<white>").doesNotContain("<green>", "<gray>", "<gold>");
            }
            String title = plain(catalogue.render(catalogue.key("mail.gui.selector.title"),
                    (java.util.Locale) null, com.ultikits.ultitools.text.Arg.number("max", 45)));
            assertThat(title.codePoints().map(c -> c < 128 ? 6 : 10).sum()).isLessThanOrEqualTo(160);
            assertThat(catalogue.template("mail.gui.selector.title")).startsWith("<#243651>");
        }
    }

    @Test
    void completedTransferRequestsRebuild() {
        var rebuild = mock(Runnable.class);
        new AttachmentSelectorPage(ui, scheduler, messages, player, 27, items -> { }, () -> { },
                (owner, items) -> { }) {
            @Override
            protected void markNeedsBuild() {
                rebuild.run();
            }
        };
        var spec = ArgumentCaptor.forClass(com.ultikits.ultitools.ui.ContainerSpec.class);
        verify(ui).container(spec.capture());
        spec.getValue().onChange().accept(null);
        verify(rebuild).run();
    }

    @ParameterizedTest
    @EnumSource(ClickKind.class)
    void confirmRequiresPlainClick(ClickKind kind) {
        checkButton(kind, 53);
    }

    @ParameterizedTest
    @EnumSource(ClickKind.class)
    void cancelRequiresPlainClick(ClickKind kind) {
        checkButton(kind, 45);
    }

    private void checkButton(ClickKind kind, int slot) {
        boolean plain = kind == ClickKind.LEFT || kind == ClickKind.RIGHT;
        var click = mock(GridClick.class);
        when(click.kind()).thenReturn(kind);
        when(click.session()).thenReturn(session);
        var sent = new ArrayList<ItemStack>();
        var cancelled = mock(Runnable.class);
        var page = page(2, items -> sent.addAll(List.of(items)), cancelled);
        when(container.contents()).thenReturn(contentsWith(item(Material.STONE, 3)));
        var action = button(page, slot).getClickHandler();
        action.onClick(click);
        action.onClick(click);
        page.guiClosed(); // Esc for ignored clicks
        page.guiClosed();
        int submitted = sent.stream().mapToInt(ItemStack::getAmount).sum();
        assertThat(submitted).as("%s submitted", kind).isEqualTo(plain && slot == 53 ? 3 : 0);
        assertThat(submitted + countType(player.getInventory(), Material.STONE)).isEqualTo(3);
        verify(cancelled, times(plain && slot == 45 ? 1 : 0)).run();
        verify(session, times(plain ? 1 : 0)).close();
    }

    @Test
    void closeExceptionBeforeHandoffReturnsSelectionOnce() {
        when(container.contents()).thenReturn(contentsWith(item(Material.STONE, 3)));
        var page = page(2, items -> failConfirm(), () -> { });
        doThrow(new IllegalStateException("close failed")).when(session).close();
        assertThatThrownBy(() -> page.confirm(session)).hasMessage("close failed");
        page.guiClosed();
        assertThat(countType(player.getInventory(), Material.STONE)).isEqualTo(3);
    }

    @Test
    void quitDrainsEveryPendingPageEvenWhenOneReturnThrowsAfterDelivery() {
        var old = new AttachmentSelectorPage(ui, scheduler, messages, player, 2,
                items -> failConfirm(), () -> { }, (owner, items) -> {
                    owner.getInventory().addItem(items);
                    throw new IllegalStateException("after delivery");
                });
        when(container.contents()).thenReturn(contentsWith(item(Material.STONE, 3)));
        var next = mock(SlotContainer.class);
        when(ui.container(any())).thenReturn(next);
        when(next.contents()).thenReturn(contentsWith(item(Material.STONE, 5)));
        var current = page(2, items -> failConfirm(), () -> { });
        current.cancel(session);
        assertThatThrownBy(() -> AttachmentSelectorPage.settleOnQuit(player.getUniqueId()))
                .hasMessage("after delivery");
        assertThat(countType(player.getInventory(), Material.STONE)).isEqualTo(8);
        current.guiClosed();
        old.guiClosed();
        assertThat(AttachmentSelectorPage.settleOnQuit(player.getUniqueId())).isNull();
        assertThat(countType(player.getInventory(), Material.STONE)).isEqualTo(8);
    }

    @Test
    void quitRethrowsFirstErrorOnlyAfterReturningAllPages() {
        var first = new LinkageError("first return");
        var second = new IllegalStateException("second return");
        when(container.contents()).thenReturn(contentsWith(item(Material.STONE, 3)));
        var old = new AttachmentSelectorPage(ui, scheduler, messages, player, 2,
                items -> failConfirm(), () -> { }, (owner, items) -> {
                    owner.getInventory().addItem(items);
                    throw first;
                });
        var next = mock(SlotContainer.class);
        when(ui.container(any())).thenReturn(next);
        when(next.contents()).thenReturn(contentsWith(item(Material.STONE, 5)));
        var current = new AttachmentSelectorPage(ui, scheduler, messages, player, 2,
                items -> failConfirm(), () -> { }, (owner, items) -> {
                    owner.getInventory().addItem(items);
                    throw second;
                });

        assertThatThrownBy(() -> AttachmentSelectorPage.settleOnQuit(player.getUniqueId())).isSameAs(first);
        assertThat(countType(player.getInventory(), Material.STONE)).isEqualTo(8);
        assertThat(first.getSuppressed()).containsExactly(second);
        old.guiClosed();
        current.guiClosed();
        assertThat(countType(player.getInventory(), Material.STONE)).isEqualTo(8);
    }

    @Test
    void deferredCloseAfterQuitCannotRemoveReconnectedPlayersPage() {
        when(container.contents()).thenReturn(contentsWith(item(Material.STONE, 3)));
        var old = page(2, items -> failConfirm(), () -> { });
        assertThat(AttachmentSelectorPage.settleOnQuit(player.getUniqueId())).isSameAs(old);
        var next = mock(SlotContainer.class);
        when(ui.container(any())).thenReturn(next);
        when(next.contents()).thenReturn(contentsWith(item(Material.STONE, 5)));
        var current = page(2, items -> failConfirm(), () -> { });
        old.guiClosed();
        assertThat(AttachmentSelectorPage.settleOnQuit(player.getUniqueId())).isSameAs(current);
        current.guiClosed();
        assertThat(countType(player.getInventory(), Material.STONE)).isEqualTo(8);
    }

    @Test
    void lateCloseCannotUnregisterNewPageOrReactivateOldOne() {
        when(container.contents()).thenReturn(contentsWith(item(Material.STONE, 2)));
        var oldest = page(2, items -> failConfirm(), () -> { });
        var middle = page(2, items -> failConfirm(), () -> { });
        var sent = new ArrayList<ItemStack>();
        var current = page(2, items -> sent.addAll(List.of(items)), () -> { });
        middle.guiClosed();
        current.confirm(session);
        current.guiClosed();
        oldest.confirm(session);
        oldest.guiClosed();
        assertThat(sent).singleElement().satisfies(stack -> assertThat(stack.getAmount()).isEqualTo(2));
        assertThat(countType(player.getInventory(), Material.STONE)).isEqualTo(4);
        assertThat(AttachmentSelectorPage.settleOnQuit(player.getUniqueId())).isNull();
    }

    @Test
    void replacedPageCanOnlyRefundItsContents() {
        var old = page(2, items -> { throw new AssertionError("stale confirmation"); },
                () -> { throw new AssertionError("stale cancellation"); });
        when(container.contents()).thenReturn(contentsWith(item(Material.STONE, 3)));
        page(2, items -> { }, () -> { });
        old.confirm(session);
        old.cancel(session);
        old.guiClosed();
        verifyNoInteractions(session);
        assertThat(countType(player.getInventory(), Material.STONE)).isEqualTo(3);
    }

    @Test
    void serverTitleKeepsCustomColourAndText() {
        messages.overridePanelLabels("<red>My vault <max>");
        var grid = ArgumentCaptor.forClass(com.ultikits.ultitools.ui.Grid.class);
        when(ui.show(eq(player), grid.capture(), any())).thenReturn(session);
        when(session.result()).thenReturn(new java.util.concurrent.CompletableFuture<>());
        page(7, items -> { }, () -> { }).open();
        var title = messages.shared(grid.getValue().title());
        assertThat(plain(title)).isEqualTo("My vault 7");
        assertThat(title.color()).isEqualTo(net.kyori.adventure.text.format.NamedTextColor.RED);
    }

    @Test
    void deadViewerCannotConfirmAndCloseRefundsOnlyOnce() {
        var page = page(2, items -> failConfirm(), () -> { });
        when(container.contents()).thenReturn(contentsWith(item(Material.STONE, 3)));
        player.setHealth(0);
        page.confirm(session);
        page.guiClosed();
        page.guiClosed();
        assertThat(countType(player.getInventory(), Material.STONE)).isEqualTo(3);
    }

    private static void failConfirm() {
        throw new AssertionError("unexpected confirmation");
    }

    @Nested
    @DisplayName("confirm")
    class Confirm {

        @Test
        @DisplayName("hands the whole selection to the callback and ends the screen")
        void confirmHandsOverSelection() {
            when(container.contents()).thenReturn(contentsWith(
                    item(Material.STONE, 3), ItemStack.empty(), item(Material.DIRT, 1)));
            AtomicReference<ItemStack[]> handed = new AtomicReference<>();
            AttachmentSelectorPage page = page(27, handed::set, () -> { });

            page.confirm(session);
            page.confirm(session);

            assertThat(handed.get()).hasSize(2);
            assertThat(handed.get()[0].getType()).isEqualTo(Material.STONE);
            assertThat(handed.get()[1].getType()).isEqualTo(Material.DIRT);
            verify(session).close();
            // The selection went to the mail; the settlement on close must not also return it.
            page.guiClosed();
            assertThat(countType(player.getInventory(), Material.STONE)).isZero();
        }

        @Test
        @DisplayName("caps the selection at maxItems, returns the excess, tells the player (UltiKits/UltiMail#32)")
        void confirmCapsAndReturnsExcess() {
            when(container.contents()).thenReturn(contentsWith(
                    item(Material.STONE, 1), item(Material.DIRT, 1), item(Material.SAND, 1)));
            AtomicReference<ItemStack[]> handed = new AtomicReference<>();
            AttachmentSelectorPage page = page(2, handed::set, () -> { });

            page.confirm(session);

            assertThat(handed.get()).hasSize(2);
            // The excess SAND went back to the player: it is in their inventory now.
            assertThat(countType(player.getInventory(), Material.SAND)).isEqualTo(1);
            assertThat(playerMessages()).anyMatch(m -> m.contains("up to") || m.contains("limit")
                    || m.contains(plain(messages.render(messages.key("mail.gui.selector.limit"),
                            (java.util.Locale) null, com.ultikits.ultitools.text.Arg.number("max", 2)))));
        }

        @Test
        @DisplayName("a throwing callback gets its items back before the failure propagates")
        void throwingCallbackReturnsKeptItems() {
            when(container.contents()).thenReturn(contentsWith(item(Material.STONE, 1)));
            AttachmentSelectorPage page = page(27, items -> {
                throw new IllegalStateException("conversation gone");
            }, () -> { });

            assertThatThrownBy(() -> page.confirm(session))
                    .isInstanceOf(IllegalStateException.class);
            page.guiClosed();
            AttachmentSelectorPage.settleOnQuit(player.getUniqueId());
            assertThat(countType(player.getInventory(), Material.STONE)).isEqualTo(1);
        }

        @Test
        @DisplayName("confirm passes an empty array for text-only mail")
        void emptySelectionContinuesWithoutAttachments() {
            AtomicReference<ItemStack[]> handed = new AtomicReference<>();
            AttachmentSelectorPage page = page(27, handed::set, () -> { throw new AssertionError("Unexpected cancellation"); });

            page.confirm(session);
            page.guiClosed();

            verify(session).close();
            assertThat(handed.get()).isEmpty();
            assertThat(countType(player.getInventory(), Material.STONE)).isZero();
        }
    }

    @Nested
    @DisplayName("every ending that is not a confirm returns the items (UltiKits/UltiMail#27)")
    class EndingsReturnItems {

        @Test
        @DisplayName("closing the screen without confirming returns everything")
        void closeWithoutConfirmReturnsEverything() {
            when(container.contents()).thenReturn(contentsWith(
                    item(Material.STONE, 2), item(Material.DIRT, 1)));
            AtomicReference<ItemStack[]> handed = new AtomicReference<>();
            AtomicReference<Boolean> cancelled = new AtomicReference<>(false);
            AttachmentSelectorPage page = page(27, handed::set, () -> cancelled.set(true));

            page.guiClosed();

            assertThat(countType(player.getInventory(), Material.STONE)).isEqualTo(2);
            assertThat(countType(player.getInventory(), Material.DIRT)).isEqualTo(1);
            assertThat(handed.get()).isNull();
            assertThat(cancelled.get()).isFalse();
        }

        @Test
        @DisplayName("the cancel button returns everything AND runs the cancel callback once")
        void cancelButtonReturnsAndNotifies() {
            when(container.contents()).thenReturn(contentsWith(item(Material.STONE, 1)));
            AtomicReference<Boolean> cancelled = new AtomicReference<>(false);
            AttachmentSelectorPage page = page(27, items -> { }, () -> cancelled.set(true));

            page.cancel(session);
            page.guiClosed();

            verify(session).close();
            assertThat(countType(player.getInventory(), Material.STONE)).isEqualTo(1);
            assertThat(cancelled.get()).isTrue();
        }

        @Test
        @DisplayName("after a confirm the settlement finds nothing left to return")
        void confirmThenCloseReturnsNothing() {
            when(container.contents()).thenReturn(contentsWith(item(Material.STONE, 1)));
            AttachmentSelectorPage page = page(27, items -> { }, () -> { });

            page.confirm(session);
            page.guiClosed();

            assertThat(countType(player.getInventory(), Material.STONE)).isZero();
        }

        @Test
        @DisplayName("quitting with an unconfirmed open selector returns the items inside the quit event (P1-2)")
        void quitReturnsItemsInsideTheQuitEvent() {
            when(container.contents()).thenReturn(contentsWith(
                    item(Material.STONE, 2), item(Material.DIRT, 1)));
            AtomicReference<ItemStack[]> handed = new AtomicReference<>();
            AttachmentSelectorPage page = page(27, handed::set, () -> { });

            // The quit listener runs within PlayerQuitEvent, while Paper's save of the quitting
            // player is still ahead (75 review P1-2); the framework's own close callback only
            // completes on a LATER tick, simulated by the deferred guiClosed() below.
            new com.ultikits.plugins.mail.listener.AttachmentSelectorQuitListener()
                    .onPlayerQuit(new org.bukkit.event.player.PlayerQuitEvent(player, "bye"));

            assertThat(handed.get()).isNull();
            assertThat(countType(player.getInventory(), Material.STONE)).isEqualTo(2);
            assertThat(countType(player.getInventory(), Material.DIRT)).isEqualTo(1);

            // The framework's later close must not return the same items a second time.
            page.guiClosed();
            assertThat(countType(player.getInventory(), Material.STONE)).isEqualTo(2);
            assertThat(countType(player.getInventory(), Material.DIRT)).isEqualTo(1);
        }

        @Test
        @DisplayName("quitting after a confirm hands nothing back and does not duplicate the send")
        void quitAfterConfirmReturnsNothing() {
            when(container.contents()).thenReturn(contentsWith(item(Material.STONE, 1)));
            AtomicReference<ItemStack[]> handed = new AtomicReference<>();
            AttachmentSelectorPage page = page(27, handed::set, () -> { });

            page.confirm(session);
            new com.ultikits.plugins.mail.listener.AttachmentSelectorQuitListener()
                    .onPlayerQuit(new org.bukkit.event.player.PlayerQuitEvent(player, "bye"));
            page.guiClosed();

            assertThat(handed.get()).hasSize(1); // the mail took the selection
            assertThat(countType(player.getInventory(), Material.STONE)).isZero();
        }
    }

    @Nested
    @DisplayName("placement cap: the container's TransferPolicy refuses PUT_IN past maxItems (P2-5)")
    class PlacementCap {

        private com.ultikits.ultitools.ui.ContainerSpec capturedSpec(int maxItems) {
            page(maxItems, items -> { }, () -> { });
            ArgumentCaptor<com.ultikits.ultitools.ui.ContainerSpec> spec =
                    ArgumentCaptor.forClass(com.ultikits.ultitools.ui.ContainerSpec.class);
            verify(ui).container(spec.capture());
            return spec.getValue();
        }

        private com.ultikits.ultitools.ui.TransferRequest putIn(int amount) {
            return new com.ultikits.ultitools.ui.TransferRequest(player,
                    com.ultikits.ultitools.ui.TransferKind.PUT_IN, 0, item(Material.STONE, amount), amount);
        }

        @Test
        @DisplayName("a PUT_IN that still fits is allowed in full")
        void placementWithinTheLimitIsAllowed() {
            when(container.contents()).thenReturn(contentsWith(item(Material.STONE, 1)));
            var decision = capturedSpec(3).policy().decide(putIn(2));
            assertThat(decision.allowedAmount(2)).isEqualTo(2);
        }

        @Test
        @DisplayName("a PUT_IN once the page already holds maxItems is refused whole, with the limit notice (6.x parity)")
        void placementAtTheLimitIsRefusedWithNotice() {
            when(container.contents()).thenReturn(contentsWith(
                    item(Material.STONE, 1), item(Material.DIRT, 1), item(Material.SAND, 1)));
            var decision = capturedSpec(3).policy().decide(putIn(4));
            assertThat(decision.allowedAmount(4)).as("the whole stack stays in the sender's inventory").isZero();
            assertThat(decision.message()).as("the player is told the limit").isPresent();
        }

        @Test
        @DisplayName("taking items out is never capped")
        void takeOutIsNeverCapped() {
            when(container.contents()).thenReturn(contentsWith(
                    item(Material.STONE, 1), item(Material.DIRT, 1), item(Material.SAND, 1)));
            var decision = capturedSpec(3).policy().decide(new com.ultikits.ultitools.ui.TransferRequest(
                    player, com.ultikits.ultitools.ui.TransferKind.TAKE_OUT, 0, item(Material.STONE, 1), 1));
            assertThat(decision.allowedAmount(1)).isEqualTo(1);
        }

        @Test
        @DisplayName("the cap is min(maxItems, 45): maxItems above the content area caps at 45")
        void capIsCappedByContentArea() {
            List<ItemStack> full = new ArrayList<>();
            for (int slot = 0; slot < AttachmentSelectorPage.CONTENT_SIZE; slot++) {
                full.add(item(Material.STONE, 1));
            }
            when(container.contents()).thenReturn(full);
            var fullPage = page(54, null, null);
            assertThat(plain(messages.shared(button(fullPage, 49).getIcon().name()))).contains("45/45");
            clearInvocations(ui);
            var decision = capturedSpec(64).policy().decide(putIn(1));
            assertThat(decision.allowedAmount(1)).isZero();
        }
    }

    @Nested
    @DisplayName("state and wiring")
    class StateAndWiring {

        @Test
        @DisplayName("hasItems reflects the container contents")
        void hasItemsFollowsContainer() {
            AttachmentSelectorPage emptyPage = page(27, items -> { }, () -> { });
            assertThat(emptyPage.hasItems()).isFalse();

            when(container.contents()).thenReturn(contentsWith(item(Material.STONE, 1)));
            assertThat(emptyPage.hasItems()).isTrue();
        }

        @Test
        @DisplayName("the page registers one COMMIT container of the content size (45 slots)")
        void registersCommitContainer() {
            page(27, items -> { }, () -> { });
            verify(ui).container(argThat(spec -> spec != null));
            assertThat(AttachmentSelectorPage.getContentSize()).isEqualTo(45);
        }

        @Test
        @DisplayName("title renders with the configured limit")
        void titleCarriesLimit() {
            // The super() title is built eagerly from the catalogue; building the page with
            // maxItems=5 must not throw and the catalogue must hold the title with <max>.
            String title = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                    .serialize(messages.render(messages.key("mail.gui.selector.title"),
                            (java.util.Locale) null,
                            com.ultikits.ultitools.text.Arg.number("max", 5)));
            assertThat(title).contains("5");
            page(5, items -> { }, () -> { });
        }
    }
}
