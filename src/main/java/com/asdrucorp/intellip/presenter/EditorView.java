package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.LanguageSupport;

import java.util.List;

/** A passive code editor. */
public interface EditorView {

    interface Listener {
        /** The document changed. Called on the UI thread with the full new text. */
        void onTextChanged(String text);

        /** The caret moved. {@code line} and {@code column} are 1-based. */
        void onCaretMoved(int line, int column);

        /** The user Ctrl+clicked a link the language support reported ({@link LanguageSupport#linkAt}). */
        void onLinkActivated(DocumentLink link);
    }

    void setListener(Listener listener);

    void setText(String text);

    /**
     * Replaces {@code [start, end)} of the text with {@code replacement} as one undoable edit, keeping the caret where
     * it can stay. Reported through {@link Listener#onTextChanged} like typing.
     */
    void replaceRange(int start, int end, String replacement);

    /** Language port used synchronously for highlighting and completion. */
    void setLanguageSupport(LanguageSupport languageSupport);

    /** Replaces the problems shown as squiggles and error-strip marks. */
    void showDiagnostics(List<Diagnostic> diagnostics);

    /** Moves the caret to the start of a 1-based line and scrolls it into view; out-of-range lines are clamped. */
    void goToLine(int line);

    void applyTheme(Theme theme);
}
