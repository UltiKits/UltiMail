package com.ultikits.plugins.mail.gui;

import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.UiIcon;
import com.ultikits.ultitools.ui.layout.Canvas;
import com.ultikits.ultitools.ui.layout.FontSize;
import com.ultikits.ultitools.ui.layout.Node;
import com.ultikits.ultitools.ui.layout.Style;
import org.bukkit.Material;

import static com.ultikits.ultitools.ui.layout.Node.Alignment.*;

/** Immutable scenery and drawing primitives for the harbor stationery. */
final class Harbor<A> {
    static final int INK = 0x151929, CARD = 0x252c41, MUTED = 0xc0c9df, WHITE = 0xfff9ee,
            ACCENT = 0xffca80, GOLD = 0xffdb87, GREEN = 0x91edb4, LOW = 0xafbcd4;
    private static final int SKY = 0x463444, FAR = 0x82505a, SUN = 0xffba78;
    private final Node<A> compact = vista(55, 21);
    private final Node<A> full = vista(66, 25);
    private final Node<A> narrow = vista(55, 25);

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

    Node<A> button(int width, Text title, A action, String key, boolean primary) {
        int bg = action == null ? 0x242b40 : primary ? ACCENT : 0x38435c;
        var c = Canvas.<A>builder(width, 18);
        c.at(0, 0, tile(width, 18, 0x0d1120, 1)).at(0, 0, tile(width, 16, bg, 1));
        rect(c, 2, 0, width - 4, 1, primary ? 0xffee97 : 0x57647d);
        rect(c, 1, 15, width - 2, 1, primary ? 0xb58f5b : 0x283041);
        c.at(3, 5, label(title, width - 6, FontSize.BODY, action == null ? MUTED : primary ? INK : WHITE, primary, CENTER));
        return action == null ? c.build() : Node.target(title, action, c.build()).key(key);
    }

    Node<A> arrow(boolean next, A action, Text title) {
        return arrow(next, action, title, next ? "next" : "previous");
    }

    Node<A> arrow(boolean next, A action, Text title, String key) {
        var c = Canvas.<A>builder(27, 16);
        c.at(0, 0, tile(27, 16, action == null ? CARD : 0x30394f, 1));
        for (int i = 0; i < 5; i++) {
            int w = i == 0 || i == 4 ? 1 : 2;
            int dx = i == 2 ? 1 : 0;
            rect(c, 12 + (next ? dx : 3 - w - dx), 6 + i, w, 1, action == null ? LOW : ACCENT);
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
