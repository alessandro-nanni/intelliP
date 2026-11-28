package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.LanguageSupportProvider;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.IntConsumer;

/**
 * Drives one {@link EditorView}: gives it the active language support, re-analyzes the text off the UI
 * thread after edits, and pushes diagnostics back.
 */
@Component
public class EditorPresenter implements EditorView.Listener {

    /** Receives caret positions (1-based line and column). */
    @FunctionalInterface
    public interface CaretObserver {
        void caretMoved(int line, int column);
    }

    private static final String SAMPLE = "/samples/example.mcfunction";

    private final LanguageSupportProvider languages;
    private final UiExecutor ui;
    private final Debouncer analysis;

    private volatile EditorView view;
    private volatile LanguageSupport languageSupport;
    private volatile String text = "";
    private volatile Path file;
    private CaretObserver caretObserver = (line, column) -> { };
    private IntConsumer problemObserver = count -> { };

    @Autowired
    public EditorPresenter(LanguageSupportProvider languages, UiExecutor ui) {
        this(languages, ui, Debouncer.delayed(Duration.ofMillis(250), "editor-analysis"));
    }

    EditorPresenter(LanguageSupportProvider languages, UiExecutor ui, Debouncer analysis) {
        this.languages = languages;
        this.ui = ui;
        this.analysis = analysis;
    }

    /** Binds the view. Must be called on the UI thread. */
    public void attach(EditorView view) {
        this.view = view;
        this.languageSupport = languages.languageSupport();
        view.setListener(this);
        view.setLanguageSupport(languageSupport);
        view.setText(loadSample());
    }

    /** Shows {@code path} in the editor; later saves write back to it. Must be called on the UI thread. */
    public void openFile(Path path) throws IOException {
        String content = Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n");
        this.file = path;
        this.text = content;
        view.setText(content);
        scheduleAnalysis();
    }

    /** Writes the editor text to the open file. Returns the file, or empty if the text has no file (the sample). */
    public Optional<Path> save() throws IOException {
        Path target = file;
        if (target == null) {
            return Optional.empty();
        }
        Files.writeString(target, text, StandardCharsets.UTF_8);
        return Optional.of(target);
    }

    public void setCaretObserver(CaretObserver observer) {
        this.caretObserver = observer;
    }

    public void setProblemObserver(IntConsumer observer) {
        this.problemObserver = observer;
    }

    @Override
    public void onTextChanged(String newText) {
        this.text = newText;
        scheduleAnalysis();
    }

    @Override
    public void onCaretMoved(int line, int column) {
        caretObserver.caretMoved(line, column);
    }

    @EventListener
    public void onMinecraftDataChanged(MinecraftDataChangedEvent event) {
        languageSupport = event.languageSupport();
        EditorView current = view;
        if (current == null) {
            return;
        }
        ui.execute(() -> current.setLanguageSupport(event.languageSupport()));
        scheduleAnalysis();
    }

    private void scheduleAnalysis() {
        analysis.submit(() -> {
            EditorView current = view;
            if (current == null) {
                return;
            }
            List<Diagnostic> diagnostics = languageSupport.diagnose(text);
            ui.execute(() -> {
                current.showDiagnostics(diagnostics);
                problemObserver.accept(diagnostics.size());
            });
        });
    }

    private static String loadSample() {
        try (InputStream in = EditorPresenter.class.getResourceAsStream(SAMPLE)) {
            return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
