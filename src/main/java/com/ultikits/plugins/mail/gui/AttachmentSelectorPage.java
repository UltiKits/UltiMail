package com.ultikits.plugins.mail.gui;

import com.ultikits.ultitools.abstracts.gui.declarative.core.BuildContext;
import com.ultikits.ultitools.abstracts.gui.declarative.core.Widget;
import com.ultikits.ultitools.abstracts.gui.declarative.engine.DeclarativeGui;
import com.ultikits.ultitools.abstracts.gui.declarative.widgets.Container;
import com.ultikits.ultitools.abstracts.gui.declarative.widgets.ItemDisplay;
import com.ultikits.ultitools.abstracts.gui.declarative.widgets.ItemSlotArea;
import com.ultikits.ultitools.item.ItemSpec;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.BindingMode;
import com.ultikits.ultitools.ui.ClickKind;
import com.ultikits.ultitools.ui.CloseReason;
import com.ultikits.ultitools.ui.ContainerSnapshot;
import com.ultikits.ultitools.ui.ContainerSpec;
import com.ultikits.ultitools.ui.Disposition;
import com.ultikits.ultitools.ui.GridSession;
import com.ultikits.ultitools.ui.SlotContainer;
import com.ultikits.ultitools.ui.StoreAnswer;
import com.ultikits.ultitools.ui.TransferDecision;
import com.ultikits.ultitools.ui.TransferKind;
import com.ultikits.ultitools.ui.TransferRequest;
import com.ultikits.ultitools.ui.UiResult;
import com.ultikits.ultitools.ui.UiService;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Screen for selecting multiple attachments.
 * <p>
 * Players place items into the 45-slot content area to add them as attachments (plain click,
 * shift-move, or drag, all as the framework's {@code EDITABLE} binding and transfer policy allow);
 * the bottom row holds the confirm and cancel buttons and never takes an item. This screen is
 * reached by senders holding the {@code ultimail.admin.multiattach} permission.
 * <p>
 * <b>Item custody on 7.x.</b> The content area is a framework {@link SlotContainer} whose
 * disposition is {@code COMMIT}: whenever the screen ends, the framework hands the container's
 * final contents to {@link #settle(ContainerSnapshot)} exactly once. This class then owns those
 * items: a confirm passes them to the confirm callback, every other ending (cancel button, Esc,
 * interrupt, quit, module unload) hands them back through {@code MailService#giveBack} and, for
 * an explicit cancel, runs the cancel callback. There is no second return path to duplicate them.
 * <p>
 * <b>Quit settles inside the quit event, not in {@code onGuiClose} (P1-2).</b> The framework
 * completes a quitting viewer's result in a later tick (the viewer's entity context is gone, so
 * the close runs on the global pump), while Paper 26.3 saves the player inside the same
 * {@code PlayerQuitEvent} dispatch — an item handed back from {@code onGuiClose} would land on an
 * already-saved, removed player and be lost. {@link #settleOnQuit(UUID)} therefore runs from the
 * module's quit listener WITHIN the event: it takes the container's contents back to the player
 * for every pending page, so the later {@code onGuiClose} performs no second return.
 *
 * @author wisdomme
 * @version 2.0.0
 */
public class AttachmentSelectorPage extends DeclarativeGui {

    /**
     * Content area size (5 rows x 9 columns = 45 slots)
     */
    static final int CONTENT_SIZE = 45;

    static final int CONFIRM_SLOT = 53;
    static final int CANCEL_SLOT = 45;
    static final int COUNT_SLOT = 49;

    private final int maxItems;
    private final Messages messages;
    private final Consumer<ItemStack[]> onConfirmCallback;
    private final Runnable onCancelCallback;
    private final Consumer<CloseReason> onReturned;
    private final BiConsumer<Player, ItemStack[]> giveBack;
    private final SlotContainer container;

    // A replaced page still owes its contents until its close result arrives. Removing the
    // newest page must never make an older one clickable again. Removal claims settlement,
    // so no callbacks or inventory operations need to run under the registry lock.
    private static final class PendingPages {
        final LinkedHashSet<AttachmentSelectorPage> pages = new LinkedHashSet<>();
        AttachmentSelectorPage current;
    }

    private static final Map<UUID, PendingPages> OPEN_PAGES = new HashMap<>();

    /**
     * Detach the whole group before callbacks. A late close can only remove its own page,
     * even if a new group has already been registered for this player.
     *
     * @return the current page at quit, or null if only displaced pages (or none) remained
     */
    public static AttachmentSelectorPage settleOnQuit(UUID viewerId) {
        PendingPages pending;
        synchronized (OPEN_PAGES) {
            pending = OPEN_PAGES.remove(viewerId);
        }
        if (pending == null) return null;

        Throwable failure = null;
        for (AttachmentSelectorPage page : pending.pages) {
            try {
                page.finish(true, null);
            } catch (RuntimeException | Error ex) {
                // A failed return must not strand the other pages or retry a partial delivery.
                if (failure == null) failure = ex;
                else if (failure != ex) failure.addSuppressed(ex);
            }
        }
        if (failure instanceof RuntimeException exception) throw exception;
        if (failure instanceof Error error) throw error;
        return pending.current;
    }

    private List<ItemStack> escrow;
    private boolean confirmed;
    private boolean cancelled;

    /**
     * Creates a new attachment selector page.
     *
     * @param ui                the module's UI service owning the chest screen
     * @param scheduler         the module's scheduler
     * @param messages          the module's message service
     * @param player            the player opening the GUI
     * @param maxItems          maximum number of items allowed
     * @param onConfirmCallback called when confirm button is clicked, receives the selected items
     * @param onCancelCallback  called when the cancel button is clicked
     * @param giveBack          returns items to the player; what it is given must not be lost
     */
    public AttachmentSelectorPage(UiService ui, Scheduler scheduler, Messages messages,
                                  Player player, int maxItems,
                                  Consumer<ItemStack[]> onConfirmCallback,
                                  Runnable onCancelCallback,
                                  BiConsumer<Player, ItemStack[]> giveBack) {
        this(ui, scheduler, messages, player, maxItems, List.of(), onConfirmCallback, onCancelCallback, null, giveBack);
    }

    /**
     * @param attached   items the sender has attached already; from here on they are the page's to hand over or return
     * @param onReturned called after the items were returned for any reason but a quit, with
     *                   {@link CloseReason#PLAYER} if the sender cancelled or closed the page
     */
    AttachmentSelectorPage(UiService ui, Scheduler scheduler, Messages messages, Player player, int maxItems,
                           List<ItemStack> attached, Consumer<ItemStack[]> onConfirmCallback,
                           Consumer<CloseReason> onReturned, BiConsumer<Player, ItemStack[]> giveBack) {
        this(ui, scheduler, messages, player, maxItems, attached, onConfirmCallback, null, onReturned, giveBack);
    }

    private AttachmentSelectorPage(UiService ui, Scheduler scheduler, Messages messages, Player player, int maxItems,
                                   List<ItemStack> attached, Consumer<ItemStack[]> onConfirmCallback,
                                   Runnable onCancelCallback, Consumer<CloseReason> onReturned,
                                   BiConsumer<Player, ItemStack[]> giveBack) {
        super(ui, scheduler, player, "attachment-selector",
              Text.of(messages.key("mail.gui.selector.title"), Arg.number("max", selectionLimit(maxItems))), 6);
        this.maxItems = selectionLimit(maxItems);
        this.messages = messages;
        this.onConfirmCallback = onConfirmCallback;
        this.onCancelCallback = onCancelCallback;
        this.onReturned = onReturned;
        this.giveBack = giveBack;
        List<ItemStack> initial = new ArrayList<>(Collections.nCopies(CONTENT_SIZE, ItemStack.empty()));
        for (int slot = 0; slot < attached.size(); slot++) {
            initial.set(slot, attached.get(slot));
        }
        this.container = ui.container(ContainerSpec.storage(CONTENT_SIZE)
                // Not a baseline: a container that differs in nothing from its baseline ends without calling the store.
                .initial(player.getUniqueId(), initial)
                .policy(this::limitPlacements)
                .onChange(change -> markNeedsBuild())
                .disposition(Disposition.COMMIT)
                .store(this::settle)
                .undelivered((playerId, items) -> {
                    throw new IllegalStateException(
                            "Attachment selector escrow must not refund through the framework");
                })
                .build());
        synchronized (OPEN_PAGES) {
            PendingPages pending = OPEN_PAGES.computeIfAbsent(player.getUniqueId(), id -> new PendingPages());
            pending.pages.add(this);
            pending.current = this;
        }
    }

    /**
     * How many attachments this page accepts: the configured limit, at most the content area —
     * the same cap 6.x's {@code acceptedCount} applied at placement time.
     */
    private static int selectionLimit(int configured) {
        return Math.min(configured, CONTENT_SIZE);
    }

    int acceptedAttachments() {
        return maxItems;
    }

    /**
     * Restores the 6.x placement-time cap (UltiKits/UltiMail#26, #32; 75 review P2-5): once the
     * page holds as many attachments as it accepts, a further PUT_IN is refused WHOLE with the
     * limit notice and the stack stays in the sender's inventory. The framework decides each
     * transfer of a gesture in order against {@link SlotContainer#contents()}, so a multi-slot
     * drag cannot bypass the cap; the confirm-time truncation below stays as the defensive net.
     */
    private TransferDecision limitPlacements(TransferRequest request) {
        if (request.kind() == TransferKind.PUT_IN
                && nonEmpty(container.contents()).size() >= acceptedAttachments()) {
            return TransferDecision.refuse(Text.of(messages.key("mail.gui.selector.limit"),
                    Arg.number("max", maxItems)));
        }
        return TransferDecision.allow();
    }

    private static boolean plainClick(ClickKind kind) {
        return kind == ClickKind.LEFT || kind == ClickKind.RIGHT;
    }

    @Override
    public Widget build(BuildContext context) {
        var root = Container.builder().child(ItemSlotArea.builder(container)
                .count(CONTENT_SIZE).mode(BindingMode.EDITABLE).build());
        var confirm = ItemSpec.builder(Material.EMERALD)
                .name(Text.of(messages.key("mail.gui.selector.confirm"))).build();
        root.child(ItemDisplay.builder(confirm).slot(CONFIRM_SLOT)
                .onClick(click -> {
                    if (plainClick(click.kind())) confirm(click.session());
                }).build());
        var cancel = ItemSpec.builder(Material.BARRIER)
                .name(Text.of(messages.key("mail.gui.selector.cancel"))).build();
        root.child(ItemDisplay.builder(cancel).slot(CANCEL_SLOT)
                .onClick(click -> {
                    if (plainClick(click.kind())) cancel(click.session());
                }).build());
        int stacks = nonEmpty(container.contents()).size();
        var count = ItemSpec.builder(Material.PAPER)
                .name(Text.of(messages.key("mail.gui.selector.count"),
                        Arg.number("stacks", stacks), Arg.number("max", maxItems)));
        if (stacks > maxItems) {
            count.addLore(Text.of(messages.key("mail.gui.selector.excess"),
                    Arg.number("excess", stacks - maxItems)));
        }
        root.child(ItemDisplay.builder(count.build()).slot(COUNT_SLOT).build());
        var glass = ItemSpec.builder(Material.GRAY_STAINED_GLASS_PANE).name(Text.plain(" ")).build();
        for (int slot = CONTENT_SIZE; slot < 54; slot++) {
            if (slot != CONFIRM_SLOT && slot != CANCEL_SLOT && slot != COUNT_SLOT) {
                root.child(ItemDisplay.builder(glass).slot(slot).build());
            }
        }
        return root.build();
    }

    /**
     * Hands the selection to the confirm callback, keeping at most {@code maxItems} of it and
     * giving the rest back.
     * <p>
     * After a successful close request, claim the selection before calling out. The later
     * close result cannot refund it again, even if the confirm callback throws and we
     * return the kept items here.
     */
    void confirm(GridSession session) {
        if (!canChoose()) {
            return;
        }
        if (viewer().isDead() || onConfirmCallback == null) {
            session.close();
            return;
        }
        List<ItemStack> all = nonEmpty(container.contents());
        int limit = Math.min(maxItems, all.size());
        if (all.size() > limit) {
            messages.send(viewer(), messages.key("mail.gui.selector.limit"), Arg.number("max", maxItems));
        }
        // GridSession completes its result later. If close throws, nothing has changed hands.
        session.close();
        if (!canChoose()) return;
        confirmed = true;
        List<ItemStack> kept = all.subList(0, limit);
        boolean handedOver = false;
        try {
            if (all.size() > limit) {
                giveBack.accept(viewer(), all.subList(limit, all.size()).toArray(new ItemStack[0]));
            }
            onConfirmCallback.accept(kept.toArray(new ItemStack[0]));
            handedOver = true;
        } finally {
            if (!handedOver) {
                giveBack.accept(viewer(), kept.toArray(new ItemStack[0]));
            }
        }
    }

    private boolean canChoose() {
        synchronized (OPEN_PAGES) {
            PendingPages pending = OPEN_PAGES.get(viewer().getUniqueId());
            return !confirmed && !cancelled && pending != null && pending.current == this;
        }
    }

    /** Cancel button: records the explicit cancel and ends the screen; settlement returns items. */
    void cancel(GridSession session) {
        if (!canChoose()) {
            return;
        }
        cancelled = true;
        session.close();
    }

    /** Test seam for the close callback the framework runs when the viewer's screen ends. */
    void guiClosed() {
        onGuiClose(null);
    }

    /** Takes custody of the container's final contents exactly once when the screen ends. */
    private CompletableFuture<StoreAnswer> settle(ContainerSnapshot snapshot) {
        escrow = snapshot.contents();
        return CompletableFuture.completedFuture(StoreAnswer.written());
    }

    @Override
    protected void onGuiClose(UiResult<com.ultikits.ultitools.ui.Ack> result) {
        UUID id = viewer().getUniqueId();
        synchronized (OPEN_PAGES) {
            PendingPages pending = OPEN_PAGES.get(id);
            if (pending == null || !pending.pages.remove(this)) return;
            if (pending.current == this) pending.current = null;
            if (pending.pages.isEmpty()) OPEN_PAGES.remove(id);
        }
        finish(false, result instanceof UiResult.Closed<?> closed ? closed.reason() : null);
    }

    private void finish(boolean quitting, CloseReason reason) {
        if (confirmed) return;

        List<ItemStack> leftover = nonEmpty(escrow != null ? escrow : container.contents());
        if (!leftover.isEmpty()) {
            giveBack.accept(viewer(), leftover.toArray(new ItemStack[0]));
        }
        if (!quitting && cancelled && onCancelCallback != null) {
            onCancelCallback.run();
        }
        if (!quitting && onReturned != null) {
            onReturned.accept(cancelled ? CloseReason.PLAYER : reason);
        }
    }

    private static List<ItemStack> nonEmpty(List<ItemStack> contents) {
        List<ItemStack> result = new ArrayList<>();
        for (ItemStack item : contents) {
            if (item != null && !item.isEmpty() && !item.getType().isAir()) {
                result.add(item);
            }
        }
        return result;
    }

    /**
     * Checks if any items are currently placed in the content area.
     */
    public boolean hasItems() {
        return !nonEmpty(container.contents()).isEmpty();
    }

    /**
     * Gets the content area size.
     */
    public static int getContentSize() {
        return CONTENT_SIZE;
    }

    /** Test seam: the framework container backing the content area. */
    SlotContainer container() {
        return container;
    }
}
