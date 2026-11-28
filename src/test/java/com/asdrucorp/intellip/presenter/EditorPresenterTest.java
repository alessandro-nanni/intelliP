package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.FallbackGrammar;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EditorPresenterTest {

    /** Hand-written fake view: records what the presenter pushes. */
    static final class FakeEditorView implements EditorView {
        Listener listener;
        String text;
        LanguageSupport languageSupport;
        List<Diagnostic> diagnostics = List.of();

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void setText(String text) {
            this.text = text;
        }

        @Override
        public void setLanguageSupport(LanguageSupport languageSupport) {
            this.languageSupport = languageSupport;
        }

        @Override
        public void showDiagnostics(List<Diagnostic> diagnostics) {
            this.diagnostics = diagnostics;
        }

        @Override
        public void applyTheme(Theme theme) {
        }
    }

    private final LanguageSupport fallback = FallbackGrammar.languageSupport();
    private final FakeEditorView view = new FakeEditorView();
    private final EditorPresenter presenter = new EditorPresenter(() -> fallback, Runnable::run, Runnable::run);

    @Test
    void attachInstallsLanguageSupportAndSampleText() {
        presenter.attach(view);
        assertThat(view.listener).isSameAs(presenter);
        assertThat(view.languageSupport).isSameAs(fallback);
        assertThat(view.text).contains("scoreboard objectives add");
    }

    @Test
    void textChangesProduceDiagnosticsAndProblemCount() {
        List<Integer> counts = new ArrayList<>();
        presenter.setProblemObserver(counts::add);
        presenter.attach(view);

        view.listener.onTextChanged("say ok\nnotacommand");

        assertThat(view.diagnostics).singleElement()
                .satisfies(d -> assertThat(d.message()).contains("Unknown command"));
        assertThat(counts).containsExactly(1);
    }

    @Test
    void newGrammarIsPushedToTheViewAndReanalyzes() {
        presenter.attach(view);
        view.listener.onTextChanged("say ok");
        LanguageSupport other = FallbackGrammar.languageSupport();

        presenter.onMinecraftDataChanged(new MinecraftDataChangedEvent(other));

        assertThat(view.languageSupport).isSameAs(other);
        assertThat(view.diagnostics).isEmpty();
    }

    @Test
    void caretMovesAreForwarded() {
        List<String> positions = new ArrayList<>();
        presenter.setCaretObserver((line, column) -> positions.add(line + ":" + column));
        presenter.attach(view);
        view.listener.onCaretMoved(3, 7);
        assertThat(positions).containsExactly("3:7");
    }
}
