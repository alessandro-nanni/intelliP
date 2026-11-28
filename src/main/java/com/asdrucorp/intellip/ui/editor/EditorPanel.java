package com.asdrucorp.intellip.ui.editor;

import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.presenter.EditorView;
import com.asdrucorp.intellip.presenter.Theme;
import org.fife.ui.autocomplete.AutoCompletion;
import org.fife.ui.autocomplete.DescWindowVisibility;
import org.fife.ui.rsyntaxtextarea.ErrorStrip;
import org.fife.ui.rsyntaxtextarea.LinkGeneratorResult;
import org.fife.ui.rsyntaxtextarea.RSyntaxDocument;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.HyperlinkEvent;
import javax.swing.text.BadLocationException;
import java.awt.BorderLayout;
import java.awt.Rectangle;
import java.util.List;

/**
 * The code editor view: RSyntaxTextArea with a token maker and completion popup driven by the language support the
 * presenter picks for the open file (functions, JSON, plain text), squiggles, and an error strip. Passive: it renders what the presenter pushes and reports edits, caret moves and link clicks.
 * Ctrl+hover underlines the links the language support reports; the click goes to the presenter, which opens the target.
 * One per editor tab, created by {@link EditorTabsPanel}.
 */
public class EditorPanel extends JPanel implements EditorView {

    private final RSyntaxTextArea area = new RSyntaxTextArea(30, 100);
    private final RTextScrollPane scrollPane;
    private final McFunctionTokenMaker tokenMaker = new McFunctionTokenMaker();
    private final McFunctionCompletionProvider completions = new McFunctionCompletionProvider();
    private final DiagnosticsParser diagnostics = new DiagnosticsParser();
    private final AutoCompletion autoCompletion;
    private LanguageSupport languageSupport;

    private Listener listener = new Listener() {
        @Override
        public void onTextChanged(String text) {
        }

        @Override
        public void onCaretMoved(int line, int column) {
        }

        @Override
        public void onLinkActivated(DocumentLink link) {
        }
    };

    public EditorPanel() {
        super(new BorderLayout());
        ((RSyntaxDocument) area.getDocument()).setSyntaxStyle(tokenMaker);
        area.setCodeFoldingEnabled(false);
        area.setAntiAliasingEnabled(true);
        area.setHighlightCurrentLine(true);
        area.setBracketMatchingEnabled(true);
        area.setAnimateBracketMatching(false);
        area.setMarkOccurrences(false);
        area.setTabSize(4);
        area.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 0));
        area.addParser(diagnostics);

        area.setTabsEmulated(true);
        autoCompletion = new AutoCompletion(completions);
        autoCompletion.setAutoActivationEnabled(true);
        autoCompletion.setAutoActivationDelay(120);
        autoCompletion.setAutoCompleteSingleChoices(false);
        autoCompletion.setDescWindowVisibility(DescWindowVisibility.NEVER);
        autoCompletion.setListCellRenderer(new CompletionCellRenderer());
        autoCompletion.setChoicesWindowSize(460, 260);
        autoCompletion.install(area);

        scrollPane = new RTextScrollPane(area, true);
        scrollPane.setBorder(BorderFactory.createEmptyBorder());
        add(scrollPane, BorderLayout.CENTER);
        add(new ErrorStrip(area), BorderLayout.EAST);

        area.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                listener.onTextChanged(area.getText());
                completeAfterPair(e);
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                listener.onTextChanged(area.getText());
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        area.setLinkGenerator((textArea, offset) -> languageSupport == null ? null
                : languageSupport.linkAt(textArea.getText(), offset).map(this::linkResult).orElse(null));
        area.addCaretListener(_ -> listener.onCaretMoved(area.getCaretLineNumber() + 1,
                area.getCaretOffsetFromLineStart() + 1));
    }

    /**
     * Typing {@code "} or {@code [} also inserts the closing character and puts the caret back between the two. That
     * caret move cancels the completion library's own auto-popup, so when the closing half of such a pair arrives,
     * completion opens here once the caret has settled between them, like typing the opening character alone would
     * (no popup, and no beep, when there is nothing to suggest).
     */
    private void completeAfterPair(DocumentEvent e) {
        int closing = e.getOffset();
        if (e.getLength() != 1 || closing == 0) {
            return;
        }
        try {
            String pair = area.getDocument().getText(closing - 1, 2);
            if (!pair.equals("\"\"") && !pair.equals("[]")) {
                return;
            }
        } catch (BadLocationException ex) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            if (area.getCaretPosition() == closing && !completions.getCompletions(area).isEmpty()) {
                autoCompletion.doCompletion();
            }
        });
    }

    /** RSyntaxTextArea underlines the token that starts at the result's source offset. */
    private LinkGeneratorResult linkResult(DocumentLink link) {
        return new LinkGeneratorResult() {
            @Override
            public HyperlinkEvent execute() {
                listener.onLinkActivated(link);
                return null;
            }

            @Override
            public int getSourceOffset() {
                return link.start();
            }
        };
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void setText(String text) {
        area.setText(text);
        area.setCaretPosition(0);
        area.discardAllEdits();
    }

    @Override
    public void replaceRange(int start, int end, String replacement) {
        int length = area.getDocument().getLength();
        area.beginAtomicEdit();
        try {
            area.replaceRange(replacement, Math.clamp(start, 0, length), Math.clamp(end, 0, length));
        } finally {
            area.endAtomicEdit();
        }
    }

    @Override
    public void setLanguageSupport(LanguageSupport languageSupport) {
        this.languageSupport = languageSupport;
        tokenMaker.setLanguageSupport(languageSupport);
        completions.setLanguageSupport(languageSupport);
        // JSON indents its blocks by two spaces, like the vanilla files.
        area.setTabSize(languageSupport.indentsBlocks() ? 2 : 4);
        // Re-installing the token maker makes the document drop cached line state and re-highlight.
        ((RSyntaxDocument) area.getDocument()).setSyntaxStyle(tokenMaker);
        area.repaint();
    }

    @Override
    public void showDiagnostics(List<Diagnostic> problems) {
        diagnostics.setDiagnostics(problems);
        area.forceReparsing(diagnostics);
    }

    @Override
    public void goToLine(int line) {
        try {
            int offset = area.getLineStartOffset(Math.clamp(line - 1, 0, Math.max(0, area.getLineCount() - 1)));
            area.setCaretPosition(offset);
            // Center the line, like JetBrains' navigation does.
            Rectangle target = area.modelToView2D(offset).getBounds();
            Rectangle visible = area.getVisibleRect();
            target.y = Math.max(0, target.y - (visible.height - target.height) / 2);
            target.height = visible.height;
            area.scrollRectToVisible(target);
        } catch (BadLocationException e) {
            area.setCaretPosition(0);
        }
    }

    @Override
    public void applyTheme(Theme theme) {
        EditorTheme.apply(theme, area, scrollPane.getGutter());
        diagnostics.setColor(EditorTheme.errorColor(theme));
        area.forceReparsing(diagnostics);
    }

    @Override
    public boolean requestFocusInWindow() {
        return area.requestFocusInWindow();
    }

    /** Releases the completion popup windows once the tab is closed. */
    void dispose() {
        autoCompletion.uninstall();
    }
}
