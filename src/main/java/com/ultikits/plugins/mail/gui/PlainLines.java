package com.ultikits.plugins.mail.gui;

import java.util.ArrayList;
import java.util.List;

/** Line breaks for a native dialog. The server cannot measure the client's font, so this takes its widest glyphs. */
final class PlainLines {
    /** The text of a dialog is 200 pixels wide. */
    private static final int WIDTH = 196;

    private PlainLines() {}

    /** Breaks after a space where possible. The lines put together are the paragraph. */
    static List<String> wrap(String paragraph) {
        var lines = new ArrayList<String>();
        int start = 0;
        int space = -1;
        int width = 0;
        for (int i = 0; i < paragraph.length();) {
            int cp = paragraph.codePointAt(i);
            int glyph = cp == '@' || cp == '~' ? 7 : cp < 0x80 ? 6 : 9;
            if (width + glyph > WIDTH && cp != ' ') {
                int end = space > start ? space : i;
                lines.add(paragraph.substring(start, end));
                start = end;
                i = end;
                space = -1;
                width = 0;
                continue;
            }
            width += glyph;
            i += Character.charCount(cp);
            if (cp == ' ') space = i;
        }
        lines.add(paragraph.substring(start));
        return lines;
    }
}
