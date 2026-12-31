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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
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
 * and marks this page settled, so the later {@code onGuiClose} performs no second return.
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
    private final BiConsumer<Player, ItemStack[]> giveBack;
    private final SlotContainer container;

    /**
     * Every selector currently open, by viewer, so the quit listener can settle one within the
     * quit event. One page per player: opening a second selector closes the first inventory, the
     * same per-player tracking 6.x's {@code AttachmentGUIListener#openPages} kept.
     */
    private static final Map<UUID, AttachmentSelectorPage> OPEN_PAGES = new ConcurrentHashMap<>();

    /**
     * Settles the selector {@code viewerId} may have open, from within {@code PlayerQuitEvent}.
     *
     * @return the page that was settled, or {@code null} when this viewer had none open
     */
    public static AttachmentSelectorPage settleOnQuit(UUID viewerId) {
        AttachmentSelectorPage page = OPEN_PAGES.remove(viewerId);
        if (page != null) {
            page.settleOnQuit();
        }
        return page;
    }

    private List<ItemStack> escrow;
    private boolean confirmed;
    private boolean cancelled;
    private boolean settled;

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
        super(ui, scheduler, player, "attachment-selector",
              Text.of(messages.key("mail.gui.selector.title"), Arg.number("max", selectionLimit(maxItems))), 6);
        this.maxItems = selectionLimit(maxItems);
        this.messages = messages;
        this.onConfirmCallback = onConfirmCallback;
        this.onCancelCallback = onCancelCallback;
        this.giveBack = giveBack;
        List<ItemStack> baseline = new ArrayList<>(Collections.nCopies(CONTENT_SIZE, ItemStack.empty()));
        this.container = ui.container(ContainerSpec.storage(CONTENT_SIZE)
                .baseline(baseline)
                .policy(this::limitPlacements)
                .onChange(change -> markNeedsBuild())
                .disposition(Disposition.COMMIT)
                .store(this::settle)
                .undelivered((playerId, items) -> {
                    throw new IllegalStateException(
                            "Attachment selector escrow must not refund through the framework");
                })
                .build());
        OPEN_PAGES.put(player.getUniqueId(), this);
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

    @Override
    public Widget build(BuildContext context) {
        var root = Container.builder().child(ItemSlotArea.builder(container)
                .count(CONTENT_SIZE).mode(BindingMode.EDITABLE).build());
        var confirm = ItemSpec.builder(Material.EMERALD)
                .name(Text.of(messages.key("mail.gui.selector.confirm"))).build();
        root.child(ItemDisplay.builder(confirm).slot(CONFIRM_SLOT)
                .onClick(click -> confirm(click.session())).build());
        var cancel = ItemSpec.builder(Material.BARRIER)
                .name(Text.of(messages.key("mail.gui.selector.cancel"))).build();
        root.child(ItemDisplay.builder(cancel).slot(CANCEL_SLOT)
                .onClick(click -> cancel(click.session())).build());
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
     * The items stay in the container until the screen ends; from {@link #settle(ContainerSnapshot)}
     * on, this class is their only custodian, and {@link #onGuiClose(UiResult)} returns them for
     * every ending except a confirm. If the callback itself fails, the kept items are handed back
     * before its failure propagates -- the same rule 6.x enforced by draining slots first.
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
        List<ItemStack> kept = all;
        if (all.size() > maxItems) {
            messages.send(viewer(), messages.key("mail.gui.selector.limit"),
                    Arg.number("max", maxItems));
            List<ItemStack> excess = new ArrayList<>(all.subList(maxItems, all.size()));
            kept = new ArrayList<>(all.subList(0, maxItems));
            giveBack.accept(viewer(), excess.toArray(new ItemStack[0]));
        }
        confirmed = true;
        session.close();
        boolean handedOver = false;
        try {
            onConfirmCallback.accept(kept.toArray(new ItemStack[0]));
            handedOver = true;
        } finally {
            if (!handedOver) {
                giveBack.accept(viewer(), kept.toArray(new ItemStack[0]));
            }
        }
    }

    private boolean canChoose() {
        return !confirmed && !cancelled && !settled && OPEN_PAGES.get(viewer().getUniqueId()) == this;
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
        OPEN_PAGES.remove(viewer().getUniqueId(), this);
        if (settled) {
            // Quit already handed the items back inside the quit event; the container's COMMIT
            // settlement already swallowed the same stacks, so a second return would duplicate.
            return;
        }
        settled = true;
        if (!confirmed) {
            List<ItemStack> leftover = nonEmpty(escrow != null ? escrow : container.contents());
            if (!leftover.isEmpty()) {
                giveBack.accept(viewer(), leftover.toArray(new ItemStack[0]));
            }
            if (cancelled && onCancelCallback != null) {
                onCancelCallback.run();
            }
        }
    }

    /**
     * Quit settlement, run by {@link #settleOnQuit(UUID)} inside {@code PlayerQuitEvent}: items
     * still held by an unconfirmed selector go back to the player while their save can still
     * record them. The cancel callback does not run — its notice would go to a leaving player.
     */
    void settleOnQuit() {
        if (settled) {
            return;
        }
        settled = true;
        if (confirmed) {
            return; // The confirm callback already owns the selection; nothing is owed back.
        }
        List<ItemStack> leftover = nonEmpty(escrow != null ? escrow : container.contents());
        if (!leftover.isEmpty()) {
            giveBack.accept(viewer(), leftover.toArray(new ItemStack[0]));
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
