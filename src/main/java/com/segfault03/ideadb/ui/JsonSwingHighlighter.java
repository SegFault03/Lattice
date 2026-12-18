package com.segfault03.ideadb.ui;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.ui.JBColor;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import javax.swing.text.*;
import java.awt.*;

/** Colors JSON in a text pane by token: property keys, strings, numbers and true/false/null, in the editor scheme's colors. */
final class JsonSwingHighlighter {
    /** Larger documents keep plain text: restyling them on every keystroke would stall typing. */
    static final int MAX_LENGTH = 200_000;
    private JsonSwingHighlighter() {}

    /** Colors the text now in the pane. Call again whenever the text changes; text that is not JSON is colored as far as its tokens allow. */
    static void apply(JTextPane pane) {
        StyledDocument document = pane.getStyledDocument();
        String text;
        try { text = document.getText(0, document.getLength()); } catch (BadLocationException unexpected) { return; }
        clear(pane);
        if (text.length() > MAX_LENGTH) return;
        EditorColorsScheme scheme = scheme();
        AttributeSet key = style(DefaultLanguageHighlighterColors.INSTANCE_FIELD, scheme, new JBColor(0x871094, 0xC77DBB));
        AttributeSet string = style(DefaultLanguageHighlighterColors.STRING, scheme, new JBColor(0x067D17, 0x6AAB73));
        AttributeSet number = style(DefaultLanguageHighlighterColors.NUMBER, scheme, new JBColor(0x1750EB, 0x2AACB8));
        AttributeSet keyword = style(DefaultLanguageHighlighterColors.KEYWORD, scheme, new JBColor(0x0033B3, 0xCF8E6D));
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                int end = i + 1;
                while (end < text.length() && text.charAt(end) != '"' && text.charAt(end) != '\n') end += text.charAt(end) == '\\' ? 2 : 1;
                end = Math.min(end, text.length() - 1);
                int after = end + 1;
                while (after < text.length() && Character.isWhitespace(text.charAt(after))) after++;
                boolean isKey = after < text.length() && text.charAt(after) == ':';
                document.setCharacterAttributes(i, end + 1 - i, isKey ? key : string, false);
                i = end;
            } else if (c == '-' || Character.isDigit(c)) {
                int end = i + 1;
                while (end < text.length() && "0123456789.eE+-".indexOf(text.charAt(end)) >= 0) end++;
                document.setCharacterAttributes(i, end - i, number, false);
                i = end - 1;
            } else if (Character.isLetter(c)) {
                int end = i + 1;
                while (end < text.length() && Character.isLetter(text.charAt(end))) end++;
                String word = text.substring(i, end);
                if (word.equals("true") || word.equals("false") || word.equals("null")) document.setCharacterAttributes(i, end - i, keyword, false);
                i = end - 1;
            }
        }
    }

    static void clear(JTextPane pane) {
        SimpleAttributeSet plain = new SimpleAttributeSet();
        StyleConstants.setForeground(plain, pane.getForeground() != null ? pane.getForeground() : JBColor.foreground());
        StyleConstants.setBold(plain, false);
        StyleConstants.setItalic(plain, false);
        pane.getStyledDocument().setCharacterAttributes(0, pane.getDocument().getLength(), plain, true);
    }

    private static AttributeSet style(TextAttributesKey key, @Nullable EditorColorsScheme scheme, Color fallback) {
        SimpleAttributeSet style = new SimpleAttributeSet();
        TextAttributes attributes = scheme == null ? null : scheme.getAttributes(key);
        Color color = attributes != null && attributes.getForegroundColor() != null ? attributes.getForegroundColor() : fallback;
        StyleConstants.setForeground(style, color);
        if (attributes != null) {
            StyleConstants.setBold(style, (attributes.getFontType() & Font.BOLD) != 0);
            StyleConstants.setItalic(style, (attributes.getFontType() & Font.ITALIC) != 0);
        }
        return style;
    }

    /** The editor scheme when it is as dark as the IDE theme; the value area sits on a theme background, not the scheme's. */
    private static @Nullable EditorColorsScheme scheme() {
        if (ApplicationManager.getApplication() == null) return null;
        try {
            EditorColorsScheme scheme = EditorColorsManager.getInstance().getGlobalScheme();
            Color background = scheme.getDefaultBackground();
            if (background != null && com.intellij.ui.ColorUtil.isDark(background) == JBColor.isBright()) return null;
            return scheme;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }
}
