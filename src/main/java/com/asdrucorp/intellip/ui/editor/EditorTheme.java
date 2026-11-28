package com.asdrucorp.intellip.ui.editor;

import com.asdrucorp.intellip.presenter.Theme;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.Style;
import org.fife.ui.rsyntaxtextarea.SyntaxScheme;
import org.fife.ui.rsyntaxtextarea.TokenTypes;
import org.fife.ui.rtextarea.Gutter;

import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Editor colors and font: the only place editor colors are defined. Dark follows Darcula, light
 * follows IntelliJ Light. Token types are the ones {@link McFunctionTokenMaker} maps
 * {@code TokenKind}s to.
 */
public final class EditorTheme {

    private record Palette(Color background, Color foreground, Color currentLine, Color selection, Color caret,
                           Color gutterBackground, Color lineNumbers, Color bracketMatch,
                           Color command, Color literal, Color selector, Color number, Color resource,
                           Color string, Color key, Color identifier, Color text, Color comment, Color macro,
                           Color error) {
    }

    private static final Palette DARCULA = new Palette(
            new Color(0x2B2B2B), new Color(0xA9B7C6), new Color(0x323232), new Color(0x214283), new Color(0xBBBBBB),
            new Color(0x313335), new Color(0x606366), new Color(0x3B514D),
            new Color(0xCC7832), new Color(0xCC7832), new Color(0x20999D), new Color(0x6897BB), new Color(0xFFC66D),
            new Color(0x6A8759), new Color(0x9876AA), new Color(0xBBB529), new Color(0x629755), new Color(0x808080),
            new Color(0xED94FF), new Color(0xFF6B68));

    private static final Palette INTELLIJ = new Palette(
            new Color(0xFFFFFF), new Color(0x080808), new Color(0xFCFAED), new Color(0xA6D2FF), new Color(0x000000),
            new Color(0xF0F0F0), new Color(0x999999), new Color(0x99CCFF),
            new Color(0x0033B3), new Color(0x0033B3), new Color(0x0E7C7B), new Color(0x1750EB), new Color(0x00627A),
            new Color(0x067D17), new Color(0x871094), new Color(0x9E880D), new Color(0x2D7A2D), new Color(0x8C8C8C),
            new Color(0xA626A4), new Color(0xE53935));

    private static final List<String> PREFERRED_FONTS = List.of("JetBrains Mono", "Cascadia Mono", "Consolas", "Menlo");

    private EditorTheme() {
    }

    public static Font editorFont() {
        Set<String> available = Set.copyOf(Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        String family = PREFERRED_FONTS.stream().filter(available::contains).findFirst().orElse(Font.MONOSPACED);
        return new Font(family, Font.PLAIN, 14);
    }

    public static Color errorColor(Theme theme) {
        return palette(theme).error();
    }

    public static void apply(Theme theme, RSyntaxTextArea area, Gutter gutter) {
        Palette p = palette(theme);
        Font font = editorFont();
        area.setFont(font);
        area.setBackground(p.background());
        area.setForeground(p.foreground());
        area.setCurrentLineHighlightColor(p.currentLine());
        area.setSelectionColor(p.selection());
        area.setCaretColor(p.caret());
        area.setMatchedBracketBGColor(p.bracketMatch());
        area.setMatchedBracketBorderColor(p.bracketMatch());
        area.setSelectedTextColor(null);
        area.setUseSelectedTextColor(false);

        if (gutter != null) {
            gutter.setBackground(p.gutterBackground());
            gutter.setLineNumberColor(p.lineNumbers());
            gutter.setLineNumberFont(font);
            gutter.setBorderColor(p.gutterBackground());
            gutter.setCurrentLineNumberColor(p.foreground());
        }

        SyntaxScheme scheme = new SyntaxScheme(font);
        for (int type = 0; type < TokenTypes.DEFAULT_NUM_TOKEN_TYPES; type++) {
            scheme.setStyle(type, new Style(p.foreground(), null, font));
        }
        Font bold = font.deriveFont(Font.BOLD);
        Font italic = font.deriveFont(Font.ITALIC);
        scheme.setStyle(TokenTypes.RESERVED_WORD, new Style(p.command(), null, bold));
        scheme.setStyle(TokenTypes.RESERVED_WORD_2, new Style(p.literal(), null, font));
        scheme.setStyle(TokenTypes.VARIABLE, new Style(p.selector(), null, font));
        scheme.setStyle(TokenTypes.LITERAL_NUMBER_DECIMAL_INT, new Style(p.number(), null, font));
        scheme.setStyle(TokenTypes.LITERAL_NUMBER_FLOAT, new Style(p.number(), null, italic));
        scheme.setStyle(TokenTypes.FUNCTION, new Style(p.resource(), null, font));
        scheme.setStyle(TokenTypes.LITERAL_STRING_DOUBLE_QUOTE, new Style(p.string(), null, font));
        scheme.setStyle(TokenTypes.MARKUP_TAG_ATTRIBUTE, new Style(p.key(), null, font));
        scheme.setStyle(TokenTypes.LITERAL_BOOLEAN, new Style(p.command(), null, font));
        scheme.setStyle(TokenTypes.OPERATOR, new Style(p.foreground(), null, bold));
        scheme.setStyle(TokenTypes.ANNOTATION, new Style(p.identifier(), null, font));
        scheme.setStyle(TokenTypes.LITERAL_CHAR, new Style(p.text(), null, italic));
        scheme.setStyle(TokenTypes.SEPARATOR, new Style(p.foreground(), null, font));
        scheme.setStyle(TokenTypes.COMMENT_EOL, new Style(p.comment(), null, italic));
        scheme.setStyle(TokenTypes.PREPROCESSOR, new Style(p.macro(), null, bold));
        scheme.setStyle(TokenTypes.ERROR_IDENTIFIER, new Style(p.error(), null, font));
        area.setSyntaxScheme(scheme);
    }

    private static Palette palette(Theme theme) {
        return theme == Theme.INTELLIJ ? INTELLIJ : DARCULA;
    }
}
