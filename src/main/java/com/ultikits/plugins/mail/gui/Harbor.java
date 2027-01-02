package com.ultikits.plugins.mail.gui;

import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.UiIcon;
import com.ultikits.ultitools.ui.layout.Canvas;
import com.ultikits.ultitools.ui.layout.FontSize;
import com.ultikits.ultitools.ui.layout.Node;
import com.ultikits.ultitools.ui.layout.Style;
import org.bukkit.Material;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

import static com.ultikits.ultitools.ui.layout.Node.Alignment.*;

/** Immutable scenery and drawing primitives for the harbor stationery. */
final class Harbor<A> {
    static final int INK = 0x151929, CARD = 0x252c41, MUTED = 0xc0c9df, WHITE = 0xfff9ee,
            ACCENT = 0xffca80, GOLD = 0xffdb87, GREEN = 0x91edb4, LOW = 0xafbcd4, DANGER = 0xffa39b;
    private static final int SKY = 0x463444, FAR = 0x82505a, SUN = 0xffba78;
    private final Node<A> compact = vista(55, 21);
    private final Node<A> full = vista(66, 25);
    private final Node<A> narrow = vista(55, 25);

    // UltiTools-API 7.15.0 silently omits item icons without a matching static sprite.
    private static final Set<String> SPRITES;
    static {
        try (var input = Harbor.class.getResourceAsStream("/mail-icons.txt")) {
            String names = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            SPRITES = Set.copyOf(Arrays.asList(names.substring(names.indexOf('\n') + 1).split("\\s+")));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    Node<A> attachmentIcon(Material item) {
        String key = item.name().toLowerCase(Locale.ROOT);
        if (SPRITES.contains(key)) return Node.icon(UiIcon.item(item), 16);
        var c = Canvas.<A>builder(16, 16);
        if (item == Material.CLOCK || key.endsWith("compass")) {
            boolean clock = item == Material.CLOCK;
            c.at(1, 1, tile(14, 14, clock ? GOLD : MUTED, 7));
            c.at(3, 3, tile(10, 10, clock ? WHITE : INK, 5));
            rect(c, 7, 4, 2, 5, clock ? INK : 0xff5252);
            if (clock) rect(c, 8, 7, 4, 2, INK);
            else rect(c, 7, 9, 2, 3, WHITE);
        } else if (item == Material.SHIELD) {
            rect(c, 2, 1, 12, 10, MUTED);
            rect(c, 4, 11, 8, 2, MUTED);
            rect(c, 6, 13, 4, 2, MUTED);
            rect(c, 4, 3, 8, 7, FAR);
            rect(c, 7, 3, 2, 9, GOLD);
        } else if (key.endsWith("chest") || item == Material.BARREL || key.endsWith("shulker_box")) {
            rect(c, 1, 3, 14, 11, 0xb56a32);
            rect(c, 1, 3, 14, 3, SUN);
            rect(c, 1, 6, 14, 1, INK);
            rect(c, 7, 5, 2, 4, WHITE);
        } else if (key.endsWith("_bed")) {
            rect(c, 1, 5, 14, 5, 0xe45656);
            rect(c, 1, 4, 5, 4, WHITE);
            rect(c, 1, 10, 14, 1, ACCENT);
            rect(c, 1, 11, 2, 2, ACCENT);
            rect(c, 13, 11, 2, 2, ACCENT);
        } else if (key.endsWith("_banner")) {
            rect(c, 7, 1, 2, 14, ACCENT);
            rect(c, 3, 2, 10, 10, 0x518bcc);
            rect(c, 3, 8, 10, 2, WHITE);
        } else if (key.endsWith("_head") || key.endsWith("_skull")) {
            rect(c, 2, 2, 12, 12, ACCENT);
            rect(c, 2, 2, 12, 3, FAR);
            rect(c, 4, 7, 2, 2, INK);
            rect(c, 10, 7, 2, 2, INK);
            rect(c, 6, 11, 4, 1, FAR);
        } else {
            return Node.icon(UiIcon.item(Material.BUNDLE), 16);
        }
        return c.build();
    }

    Node<A> tile(int width, int height, int color, int radius) {
        return Node.box(Style.builder().fill(color).radius(radius).build(), Node.space(width, height));
    }

    void rect(Canvas.Builder<A> c, int x, int y, int w, int h, int color) {
        c.at(x, y, tile(w, h, color, 0));
    }

    Node<A> label(Text text, int width, FontSize size, int color, boolean bold, Node.Alignment align) {
        return Node.box(Style.builder().width(width).textAlign(align).build(),
                Node.<A>text(text).size(size).color(color).bold(bold).overflow(Node.Overflow.ELLIPSIS));
    }

    /**
     * A sheet of paper, or a bundle for a mail with a gift, in 8 by 8 pixels. The framework can only draw an item this
     * small on a text line, and no row height that fits a full page puts every row on one.
     */
    Node<A> rowIcon(boolean gift) {
        var c = Canvas.<A>builder(8, 8);
        if (gift) {
            rect(c, 3, 0, 3, 1, 0xa85b3a);
            rect(c, 2, 1, 4, 1, GOLD);
            rect(c, 1, 2, 6, 6, 0xa85b3a);
            rect(c, 2, 3, 2, 2, 0xd48a5f);
            rect(c, 1, 7, 6, 1, 0x6e3626);
        } else {
            rect(c, 2, 1, 6, 4, WHITE);
            rect(c, 1, 2, 6, 4, WHITE);
            rect(c, 0, 4, 6, 3, WHITE);
            rect(c, 3, 3, 3, 1, LOW);
            rect(c, 2, 5, 3, 1, LOW);
        }
        return c.build();
    }

    void header(Canvas.Builder<A> c, Text title, Text tip, boolean inbox, boolean wide) {
        int h = inbox ? 22 : 26;
        c.at(0, 0, tile(288, h, SKY, 2));
        if (!inbox || !wide) c.at(inbox ? 106 : wide ? 151 : 133, 0, inbox ? compact : wide ? narrow : full);
        rect(c, 1, h - 1, 286, 1, ACCENT);
        rect(c, 1, h - 2, 38, 1, ACCENT);
        c.at(6, inbox ? 4 : 5, Node.icon(UiIcon.item(Material.FEATHER), 16));
        var text = label(title, inbox ? 27 : wide ? 123 : 105, inbox ? FontSize.BODY : FontSize.TITLE, WHITE, true, START);
        c.at(27, 9, tip == null ? text : Node.hover(title, tip, text));
    }

    void sentHeader(Canvas.Builder<A> c, Text title, Text owner, boolean compact, boolean longName) {
        int h = compact ? 22 : 26;
        c.at(0, 0, tile(288, h, SKY, 2));
        if (!longName) c.at(compact ? 83 : 108, 0, compact ? this.compact : full);
        rect(c, 1, h - 1, 286, 1, ACCENT);
        rect(c, 1, h - 2, 38, 1, ACCENT);
        c.at(6, compact ? 4 : 5, Node.icon(UiIcon.item(Material.FEATHER), 16));
        c.at(27, 9, label(title, compact ? 56 : 78, compact ? FontSize.BODY : FontSize.TITLE, WHITE, true, START));
        int x = longName ? (compact ? 85 : 106) : compact ? 139 : 175;
        c.at(x, compact ? 9 : 11, Node.hover(owner, owner, label(owner, (compact ? 201 : 281) - x,
                compact ? FontSize.SMALL : FontSize.BODY, ACCENT, false, END)));
    }

    /** The face of a secondary button in the 278 by 15 pixels that a form leaves for it. */
    Node<A> formButton(Text title, A action) {
        var c = Canvas.<A>builder(278, 15);
        c.at(0, 0, tile(278, 15, 0x0d1120, 1)).at(0, 0, tile(278, 14, 0x38435c, 1));
        rect(c, 2, 0, 274, 1, 0x57647d);
        rect(c, 1, 13, 276, 1, 0x283041);
        c.at(3, 4, label(title, 272, FontSize.BODY, WHITE, false, CENTER));
        return Node.target(title, action, c.build());
    }

    /** A header that only has room for its title. */
    Node<A> titleBar(int height) {
        var c = Canvas.<A>builder(288, height);
        c.at(0, 0, tile(288, height, SKY, 1));
        rect(c, 1, height - 1, 286, 1, ACCENT);
        return c.build();
    }

    /** The strip that says how an action ended. */
    Node<A> strip(int width, int height, boolean success) {
        return tile(width, height, success ? SKY : 0x4a2a35, 1);
    }

    Node<A> button(int width, Text title, A action, String key, boolean primary) {
        int bg = action == null ? 0x242b40 : primary ? ACCENT : 0x38435c;
        var c = Canvas.<A>builder(width, 18);
        c.at(0, 0, tile(width, 18, 0x0d1120, 1)).at(0, 0, tile(width, 16, bg, 1));
        rect(c, 2, 0, width - 4, 1, primary ? 0xffee97 : 0x57647d);
        rect(c, 1, 15, width - 2, 1, primary ? 0xb58f5b : 0x283041);
        c.at(3, 5, label(title, width - 6, FontSize.BODY, action == null ? MUTED : primary ? INK : WHITE, primary, CENTER));
        return action == null ? c.build() : Node.target(title, action, c.build()).key(key);
    }

    /** Opens a question about something that cannot be undone, or with {@code confirm} answers it. */
    Node<A> danger(int width, Text title, A action, String key, boolean confirm) {
        if (action == null) return button(width, title, null, key, false);
        var c = Canvas.<A>builder(width, 18);
        c.at(0, 0, tile(width, 18, 0x0d1120, 1)).at(0, 0, tile(width, 16, confirm ? 0x60333f : 0x4a2a38, 1));
        rect(c, 2, 0, width - 4, 1, confirm ? DANGER : 0x6b3d4c);
        rect(c, 1, 15, width - 2, 1, 0x35202a);
        c.at(3, 5, label(title, width - 6, FontSize.BODY, confirm ? 0xffcbc4 : DANGER, false, CENTER));
        return Node.target(title, action, c.build()).key(key);
    }

    Node<A> arrow(boolean next, A action, Text title) {
        return arrow(next, action, title, next ? "next" : "previous");
    }

    Node<A> arrow(boolean next, A action, Text title, String key) {
        var c = Canvas.<A>builder(27, 16);
        c.at(0, 0, tile(27, 16, action == null ? CARD : 0x30394f, 1));
        for (int i = 0; i < 7; i++) {
            int tip = Math.min(i, 6 - i);
            rect(c, 11 + (next ? tip : 3 - tip), 4 + i, 2, 1, action == null ? LOW : ACCENT);
        }
        return action == null ? c.build() : Node.target(title, action, c.build()).key(key);
    }

    private Node<A> vista(int w, int h) {
        var c = Canvas.<A>builder(w, h);
        int mid = w / 2;
        rect(c, 5, h - 11, w - 10, 5, FAR);
        rect(c, 11, h - 8, w - 22, 2, 0xbe7666);
        for (int i = 0; i < 7; i++) {
            rect(c, 3 + (i * 17 + 7) % (w - 6), 2 + i * 7 % (h - 9), i % 2 + 1, 1,
                    i % 2 == 0 ? 0xbe7666 : ACCENT);
        }
        c.at(mid - 2, 3, tile(8, 8, 0xffedba, 1));
        rect(c, 0, h - 6, w, 6, FAR);
        rect(c, mid - 9, h - 6, 15, 1, SUN);
        rect(c, mid - 6, h - 4, 10, 1, ACCENT);
        rect(c, mid - 2, h - 2, 5, 1, SUN);
        int mast = mid + 12;
        rect(c, mast, h - 16, 1, 11, INK);
        for (int j = 0; j < 4; j++) rect(c, mast - 2*j - 2, h - 15 + 2*j, 2*j + 1, 2, 0xffebc8);
        rect(c, mast + 1, h - 12, 3, 4, SUN);
        rect(c, mast - 10, h - 7, 17, 2, INK);
        rect(c, mast - 8, h - 5, 13, 1, INK);
        rect(c, 0, h - 4, 19, 4, INK);
        rect(c, 14, h - 2, 9, 2, INK);
        rect(c, 11, h - 15, 5, 12, 0xf0cfac);
        rect(c, 11, h - 11, 5, 3, 0xb35351);
        rect(c, 10, h - 16, 7, 2, INK);
        rect(c, 12, h - 19, 3, 3, 0xffe698);
        rect(c, 11, h - 20, 5, 1, INK);
        rect(c, w - 18, h - 2, 18, 2, INK);
        pine(c, w - 11, h, 10);
        pine(c, w - 6, h, 16);
        return c.build();
    }

    private void pine(Canvas.Builder<A> c, int x, int bottom, int height) {
        int step = (height - 3) / 3;
        rect(c, x - 1, bottom - height, 2, height, INK);
        for (int i = 1; i <= 3; i++) rect(c, x - i, bottom - height + 2 + (i - 1)*step, i*2, step, INK);
    }
}
