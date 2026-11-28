package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.language.LanguageSupportProvider;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import com.asdrucorp.intellip.misode.JsonSync;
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
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Drives one {@link EditorView}: gives it the active language support, re-analyzes the text off the UI
 * thread after edits, and pushes diagnostics back. The language support it hands the view is the active Minecraft
 * version's, extended with the open project's data pack files ({@link #setDataPackFiles}) so completion suggests the
 * project's own functions, advancements, loot tables and tags, and chosen for the open file
 * ({@link LanguageSupport#forFile}): functions, JSON that knows which kind of data pack file it is, or plain text.
 */
@Component
public class EditorPresenter implements EditorView.Listener {

    /** Follows the document: which file is open and every change of its text. Called on the UI thread. */
    public interface DocumentObserver {
        /** A file (null for the sample) was opened, or the open file was renamed or moved. */
        void documentOpened(Path file, String text);

        void textChanged(String text);
    }

    /** Receives caret positions (1-based line and column). */
    @FunctionalInterface
    public interface CaretObserver {
        void caretMoved(int line, int column);
    }

    private static final String SAMPLE = "/samples/example.mcfunction";
    /** Larger files are not opened: the editor re-analyzes the whole text on every edit. */
    private static final long MAX_FILE_BYTES = 4L * 1024 * 1024;

    private final LanguageSupportProvider languages;
    private final UiExecutor ui;
    private final Debouncer analysis;

    private volatile EditorView view;
    /** The active Minecraft version's language support, without project files. */
    private volatile LanguageSupport baseSupport;
    private volatile Collection<String> dataPackFiles = List.of();
    private volatile Collection<String> assetFiles = List.of();
    /** {@link #baseSupport} with {@link #dataPackFiles} and {@link #assetFiles}. */
    private volatile LanguageSupport projectSupport;
    /** {@link #projectSupport} for the open file's language: what the view uses. */
    private volatile LanguageSupport languageSupport;
    private volatile String text = "";
    private volatile Path file;
    /** The text as it is on disk; the editor is modified while {@link #text} differs from it. */
    private volatile String savedText = "";
    private CaretObserver caretObserver = (line, column) -> { };
    private IntConsumer problemObserver = count -> { };
    private Consumer<DocumentLink> linkObserver = link -> { };
    private DocumentObserver documentObserver = new DocumentObserver() {
        @Override
        public void documentOpened(Path file, String text) {
        }

        @Override
        public void textChanged(String text) {
        }
    };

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
        this.baseSupport = languages.languageSupport();
        this.projectSupport = withProjectFiles(baseSupport);
        this.languageSupport = projectSupport.forFile(filePath());
        view.setListener(this);
        view.setLanguageSupport(languageSupport);
        String sample = loadSample();
        this.text = sample;
        view.setText(sample);
        documentObserver.documentOpened(null, sample);
    }

    /**
     * Shows {@code path} in the editor; later saves write back to it. Like JetBrains IDEs, the file that was open
     * is saved first if it was modified. Must be called on the UI thread.
     *
     * @throws IOException if the file cannot be read or is not text; the open file stays open and unsaved
     */
    public void openFile(Path path) throws IOException {
        String content = readText(path);
        saveIfModified();
        this.file = path;
        this.text = content;
        this.savedText = content;
        // The language goes first, so the new text is never highlighted as the previous file's language.
        updateLanguage();
        view.setText(content);
        scheduleAnalysis();
        documentObserver.documentOpened(path, content);
    }

    /** The editor's text now. */
    public String text() {
        return text;
    }

    /**
     * Replaces the editor's text with {@code newText} from another source (misode), as the smallest edit so the caret,
     * undo history and untouched lines stay. Must be called on the UI thread.
     */
    public void replaceText(String newText) {
        String normalized = newText.replace("\r\n", "\n");
        JsonSync.edit(text, normalized).ifPresent(edit -> view.replaceRange(edit.start(), edit.end(), edit.replacement()));
    }

    /** The language support the view uses now. */
    public LanguageSupport languageSupport() {
        return languageSupport;
    }

    private String filePath() {
        Path current = file;
        return current == null ? null : current.toString();
    }

    /** Re-selects the language for the open file and hands it to the view. */
    private void updateLanguage() {
        LanguageSupport project = projectSupport;
        EditorView current = view;
        if (project == null || current == null) {
            return;
        }
        languageSupport = project.forFile(filePath());
        current.setLanguageSupport(languageSupport);
    }

    /** Moves the caret to a 1-based line of the open document. Must be called on the UI thread. */
    public void goToLine(int line) {
        if (view != null && line > 0) {
            view.goToLine(line);
        }
    }

    /** The file being edited, or empty for the sample. */
    public Optional<Path> currentFile() {
        return Optional.ofNullable(file);
    }

    /** Writes the editor text to the open file. Returns the file, or empty if the text has no file (the sample). */
    public Optional<Path> save() throws IOException {
        Path target = file;
        if (target == null) {
            return Optional.empty();
        }
        String content = text;
        Files.writeString(target, content, StandardCharsets.UTF_8);
        savedText = content;
        return Optional.of(target);
    }

    /** Saves the open file if its text differs from what was last read or saved. */
    public void saveIfModified() throws IOException {
        if (file != null && !text.equals(savedText)) {
            save();
        }
    }

    /**
     * Follows a rename or move of the open file, or of a folder above it. Returns whether the open file was
     * affected.
     */
    public boolean fileMoved(Path from, Path to) {
        Path current = file;
        if (current == null || !current.startsWith(from)) {
            return false;
        }
        file = to.resolve(from.relativize(current).toString());
        // A rename can change the language (tick.txt -> tick.mcfunction) or the kind (moved into loot_table/).
        updateLanguage();
        scheduleAnalysis();
        documentObserver.documentOpened(file, text);
        return true;
    }

    /**
     * The open file, or a folder above it, was deleted. The text stays in the editor, but switching to another
     * file no longer writes it back (an explicit save still does). Returns whether the open file was affected.
     */
    public boolean fileDeleted(Path path) {
        Path current = file;
        if (current == null || !current.startsWith(path)) {
            return false;
        }
        savedText = text;
        return true;
    }

    public void setCaretObserver(CaretObserver observer) {
        this.caretObserver = observer;
    }

    public void setProblemObserver(IntConsumer observer) {
        this.problemObserver = observer;
    }

    /** Receives the links the user activates; the observer opens their target. */
    public void setLinkObserver(Consumer<DocumentLink> observer) {
        this.linkObserver = observer;
    }

    /** Follows the open file and its text, e.g. to mirror it in misode. */
    public void setDocumentObserver(DocumentObserver observer) {
        this.documentObserver = observer;
    }

    @Override
    public void onTextChanged(String newText) {
        this.text = newText;
        scheduleAnalysis();
        documentObserver.textChanged(newText);
    }

    @Override
    public void onCaretMoved(int line, int column) {
        caretObserver.caretMoved(line, column);
    }

    @Override
    public void onLinkActivated(DocumentLink link) {
        linkObserver.accept(link);
    }

    /**
     * The files of the open project's data packs changed (paths relative to {@code data/}, see
     * {@code DataPackScanner.Result#files}). Must be called on the UI thread.
     */
    public void setDataPackFiles(Collection<String> files) {
        dataPackFiles = List.copyOf(files);
        LanguageSupport base = baseSupport;
        if (base == null) {
            return;
        }
        projectSupport = withProjectFiles(base);
        updateLanguage();
    }

    /**
     * The files of the open project's resource packs changed (paths relative to {@code assets/}, see
     * {@code DataPackScanner.Result#assetFiles}). Must be called on the UI thread.
     */
    public void setResourcePackFiles(Collection<String> files) {
        assetFiles = List.copyOf(files);
        LanguageSupport base = baseSupport;
        if (base == null) {
            return;
        }
        projectSupport = withProjectFiles(base);
        updateLanguage();
    }

    private LanguageSupport withProjectFiles(LanguageSupport base) {
        return base.withDataPackFiles(dataPackFiles).withResourcePackFiles(assetFiles);
    }

    @EventListener
    public void onMinecraftDataChanged(MinecraftDataChangedEvent event) {
        baseSupport = event.languageSupport();
        EditorView current = view;
        if (current == null) {
            return;
        }
        ui.execute(() -> {
            projectSupport = withProjectFiles(baseSupport);
            updateLanguage();
            scheduleAnalysis();
        });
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

    private static String readText(Path path) throws IOException {
        if (Files.size(path) > MAX_FILE_BYTES) {
            throw new IOException("the file is larger than " + MAX_FILE_BYTES / (1024 * 1024) + " MB");
        }
        byte[] bytes = Files.readAllBytes(path);
        for (int i = 0; i < Math.min(bytes.length, 8000); i++) {
            if (bytes[i] == 0) {
                throw new IOException("it is a binary file");
            }
        }
        return new String(bytes, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static String loadSample() {
        try (InputStream in = EditorPresenter.class.getResourceAsStream(SAMPLE)) {
            return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
