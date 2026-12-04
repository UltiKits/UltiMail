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
import com.ultikits.ultitools.ui.UiResult;
import com.ultikits.ultitools.ui.UiService;

import com.ultikits.plugins.mail.util.ItemReturns;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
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
 * interrupt, quit, module unload) hands them back through {@link ItemReturns#giveOrDrop} and, for
 * an explicit cancel, runs the cancel callback. There is no second return path to duplicate them.
 *
 * @author wisdomme
 * @version 2.0.0
 */
public class AttachmentSelectorPage extends DeclarativeGui {

    /**
     * Content area size (5 rows x 9 columns = 45 slots)
     */
    static final int CONTENT_SIZE = 45;

    static final int CONFIRM_SLOT = 48;
    static final int CANCEL_SLOT = 50;

    private final int maxItems;
    private final Messages messages;
    private final Consumer<ItemStack[]> onConfirmCallback;
    private final Runnable onCancelCallback;
    private final SlotContainer container;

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
     */
    public AttachmentSelectorPage(UiService ui, Scheduler scheduler, Messages messages,
                                  Player player, int maxItems,
                                  Consumer<ItemStack[]> onConfirmCallback,
                                  Runnable onCancelCallback) {
        super(ui, scheduler, player, "attachment-selector",
              Text.of(messages.key("mail.gui.selector.title"), Arg.number("max", maxItems)), 6);
        this.maxItems = maxItems;
        this.messages = messages;
        this.onConfirmCallback = onConfirmCallback;
        this.onCancelCallback = onCancelCallback;
        List<ItemStack> baseline = new ArrayList<>(Collections.nCopies(CONTENT_SIZE, ItemStack.empty()));
        this.container = ui.container(ContainerSpec.storage(CONTENT_SIZE)
                .baseline(baseline)
                .disposition(Disposition.COMMIT)
                .store(this::settle)
                .undelivered((playerId, items) -> {
                    throw new IllegalStateException(
                            "Attachment selector escrow must not refund through the framework");
                })
                .build());
    }

    @Override
    public Widget build(BuildContext context) {
        var root = Container.builder().child(ItemSlotArea.builder(container)
                .count(CONTENT_SIZE).mode(BindingMode.EDITABLE).build());
        var confirm = ItemSpec.builder(Material.EMERALD)
                .name(Text.of(messages.key("mail.gui.selector.confirm"))).build();
        root.child(ItemDisplay.builder(confirm).slot(CONFIRM_SLOT)
                .onClick(click -> confirm(click.session())).build());
        var cancel = ItemSpec.builder(Material.REDSTONE)
                .name(Text.of(messages.key("mail.gui.selector.cancel"))).build();
        root.child(ItemDisplay.builder(cancel).slot(CANCEL_SLOT)
                .onClick(click -> cancel(click.session())).build());
        var glass = ItemSpec.builder(Material.BLACK_STAINED_GLASS_PANE).name(Text.plain(" ")).build();
        for (int slot = CONTENT_SIZE; slot < 54; slot++) {
            if (slot != CONFIRM_SLOT && slot != CANCEL_SLOT) {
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
        List<ItemStack> all = nonEmpty(container.contents());
        List<ItemStack> kept = all;
        if (all.size() > maxItems) {
            messages.send(viewer(), messages.key("mail.gui.selector.limit"),
                    Arg.number("max", maxItems));
            List<ItemStack> excess = new ArrayList<>(all.subList(maxItems, all.size()));
            kept = new ArrayList<>(all.subList(0, maxItems));
            ItemReturns.giveOrDrop(viewer(), excess.toArray(new ItemStack[0]));
        }
        confirmed = true;
        session.close();
        if (onConfirmCallback != null && !kept.isEmpty()) {
            boolean handedOver = false;
            try {
                onConfirmCallback.accept(kept.toArray(new ItemStack[0]));
                handedOver = true;
            } finally {
                if (!handedOver) {
                    ItemReturns.giveOrDrop(viewer(), kept.toArray(new ItemStack[0]));
                }
            }
        }
    }

    /** Cancel button: records the explicit cancel and ends the screen; settlement returns items. */
    void cancel(GridSession session) {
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
        if (!confirmed) {
            List<ItemStack> leftover = nonEmpty(escrow != null ? escrow : container.contents());
            if (!leftover.isEmpty()) {
                ItemReturns.giveOrDrop(viewer(), leftover.toArray(new ItemStack[0]));
            }
            if (cancelled && onCancelCallback != null) {
                onCancelCallback.run();
            }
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
