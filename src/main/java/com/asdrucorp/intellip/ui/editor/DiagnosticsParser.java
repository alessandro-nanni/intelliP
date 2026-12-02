package com.asdrucorp.intellip.ui.editor;

import com.asdrucorp.intellip.language.Diagnostic;
import org.fife.ui.rsyntaxtextarea.RSyntaxDocument;
import org.fife.ui.rsyntaxtextarea.parser.AbstractParser;
import org.fife.ui.rsyntaxtextarea.parser.DefaultParseResult;
import org.fife.ui.rsyntaxtextarea.parser.DefaultParserNotice;
import org.fife.ui.rsyntaxtextarea.parser.ParseResult;
import org.fife.ui.rsyntaxtextarea.parser.ParserNotice;

import java.awt.Color;
import java.util.List;

/**
 * Shows diagnostics pushed by the presenter as squiggles. It computes nothing: RSyntaxTextArea's parser
 * API is only the rendering channel for problems found off the UI thread.
 */
final class DiagnosticsParser extends AbstractParser {

    private volatile List<Diagnostic> diagnostics = List.of();
    private volatile Color color = Color.RED;
    private volatile Color weakColor = Color.GRAY;

    void setDiagnostics(List<Diagnostic> diagnostics) {
        this.diagnostics = List.copyOf(diagnostics);
    }

    void setColor(Color color) {
        this.color = color;
    }

    /** The squiggle of weak warnings: a hint, quieter than a warning. */
    void setWeakColor(Color weakColor) {
        this.weakColor = weakColor;
    }

    @Override
    public ParseResult parse(RSyntaxDocument document, String style) {
        DefaultParseResult result = new DefaultParseResult(this);
        int length = document.getLength();
        for (Diagnostic diagnostic : diagnostics) {
            if (diagnostic.start() > length) {
                continue;
            }
            int end = Math.min(diagnostic.end(), length);
            DefaultParserNotice notice = new DefaultParserNotice(this, diagnostic.message(), diagnostic.line(),
                    diagnostic.start(), Math.max(1, end - diagnostic.start()));
            notice.setLevel(switch (diagnostic.severity()) {
                case ERROR -> ParserNotice.Level.ERROR;
                case WARNING -> ParserNotice.Level.WARNING;
                case WEAK_WARNING -> ParserNotice.Level.INFO;
            });
            notice.setColor(diagnostic.severity() == Diagnostic.Severity.WEAK_WARNING ? weakColor : color);
            result.addNotice(notice);
        }
        return result;
    }
}
