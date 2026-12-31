package com.ultikits.plugins.mail.gui;

import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.layout.BuildScope;
import com.ultikits.ultitools.ui.layout.FontSize;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;

/** Lines on a sheet. An empty row separates paragraphs, never wrapped lines. */
final class LetterSheets {
    static final int WIDTH = 267;

    private LetterSheets() {}

    static List<List<String>> paginate(BuildScope scope, List<String> paragraphs, int rows) {
        var sheets = new ArrayList<List<String>>();
        List<String> sheet = new ArrayList<>();
        sheets.add(sheet);
        var breaks = BreakIterator.getLineInstance(scope.locale());
        for (String paragraph : paragraphs) {
            if (paragraph.isBlank()) continue;
            breaks.setText(paragraph);
            if (!sheet.isEmpty() && sheet.size() + 1 < rows) sheet.add("");
            for (int start = 0; start < paragraph.length();) {
                if (sheet.size() == rows) {
                    sheet = new ArrayList<>();
                    sheets.add(sheet);
                }
                int end = fit(scope, paragraph, start, WIDTH, FontSize.BODY);
                if (end < paragraph.length()) {
                    int boundary = breaks.preceding(end + 1);
                    if (boundary > start) end = boundary;
                    while (end > start && closingPunctuation(paragraph.codePointAt(end))) {
                        int previous = paragraph.offsetByCodePoints(end, -1);
                        if (previous == start) break;
                        end = previous;
                    }
                }
                sheet.add(paragraph.substring(start, end));
                start = end;
            }
        }
        return sheets;
    }

    private static boolean closingPunctuation(int cp) {
        return switch (Character.getType(cp)) {
            case Character.END_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION -> true;
            case Character.OTHER_PUNCTUATION -> Character.UnicodeBlock.of(cp) == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION
                    || Character.UnicodeBlock.of(cp) == Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS;
            default -> false;
        };
    }

    // Bound each probe to the current line, even for a single very long word.
    static int fit(BuildScope scope, String text, int start, int width, FontSize size) {
        int low = 1;
        int high = Math.min(64, text.length() - start);
        while (high < text.length() - start && fits(scope, text, start, high, width, size)) {
            low = high;
            high = Math.min(high * 2, text.length() - start);
        }
        while (low < high) {
            int mid = (low + high + 1) / 2;
            if (fits(scope, text, start, mid, width, size)) low = mid;
            else high = mid - 1;
        }
        int end = start + low;
        if (end < text.length() && Character.isLowSurrogate(text.charAt(end))
                && Character.isHighSurrogate(text.charAt(end - 1))) end--;
        return end == start ? text.offsetByCodePoints(start, 1) : end;
    }

    private static boolean fits(BuildScope scope, String text, int start, int length, int width, FontSize size) {
        int end = start + length;
        if (end < text.length() && Character.isLowSurrogate(text.charAt(end))
                && Character.isHighSurrogate(text.charAt(end - 1))) end++;
        return scope.width(Text.plain(text.substring(start, end)), size, false) <= width;
    }
}
