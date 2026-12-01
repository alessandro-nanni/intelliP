package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.DataPackLayout;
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
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Drives the {@link EditorTabsView}: one tab, with its own {@link EditorView}, per open document. Each document gets
 * the active language support, is re-analyzed off the UI thread after edits, and gets its diagnostics pushed back.
 * The language support handed to an editor is the active Minecraft version's, extended with the open project's data
 * pack files ({@link #setDataPackFiles}) so completion suggests the project's own functions, advancements, loot tables
 * and tags, and chosen for the document's file ({@link LanguageSupport#forFile}): functions, JSON that knows which kind
 * of data pack file it is, or plain text.
 *
 * <p>The public methods act on the <em>active</em> document, the selected tab's ({@link #text}, {@link #save},
 * {@link #goToLine} …). Like JetBrains IDEs, a modified file is saved when its tab is left or closed. The bundled sample
 * shows in a tab of its own until the first file is opened.
 */
@Component
public class EditorPresenter implements EditorTabsView.Listener {

    /** Follows the active document: which file it is and every change of its text. Called on the UI thread. */
    public interface DocumentObserver {
        /**
         * Another document became active (a file, or null for the sample or when no tab is left, then with an empty
         * text), or the active document's file was renamed or moved.
         */
        void documentOpened(Path file, String text);

        void textChanged(String text);
    }

    /** Receives caret positions (1-based line and column). */
    @FunctionalInterface
    public interface CaretObserver {
        void caretMoved(int line, int column);
    }

    private static final String SAMPLE = "/samples/example.mcfunction";
    private static final String SAMPLE_TITLE = "example.mcfunction";
    /** Larger files are not opened: the editor re-analyzes the whole text on every edit. */
    private static final long MAX_FILE_BYTES = 4L * 1024 * 1024;

    /** One open tab. Fields read by the analysis thread are volatile. */
    private final class Document implements EditorView.Listener {
        final EditorView view;
        /** The file, or null for the sample. */
        volatile Path file;
        volatile String text;
        /** The text as it is on disk; the document is modified while {@link #text} differs from it. */
        String savedText;
        volatile LanguageSupport language;
        /** The file was deleted: the text stays, but leaving the tab no longer writes it back. */
        boolean deleted;
        /** Needs (re-)analysis. */
        volatile boolean stale;
        int problems;
        int line = 1;
        int column = 1;
        /** When it was last activated, to pick the tab to show when the active one closes. */
        long activated;

        Document(EditorView view, Path file, String text) {
            this.view = view;
            this.file = file;
            this.text = text;
            this.savedText = text;
        }

        boolean modified() {
            return file != null && !text.equals(savedText);
        }

        String name() {
            return file == null ? SAMPLE_TITLE : nameOf(file);
        }

        String title() {
            return deleted ? name() + " (deleted)" : name();
        }

        String tooltip() {
            return file == null ? "The bundled sample; not a file" : file.toString();
        }

        void showTab() {
            EditorPresenter.this.view.setTab(view, name(), tooltip(), deleted);
        }

        @Override
        public void onTextChanged(String newText) {
            text = newText;
            scheduleAnalysis(this);
            if (this == active) {
                documentObserver.textChanged(newText);
            }
        }

        @Override
        public void onCaretMoved(int newLine, int newColumn) {
            line = newLine;
            column = newColumn;
            showTabHint(this);
            if (this == active) {
                caretObserver.caretMoved(newLine, newColumn);
            }
        }

        @Override
        public void onLinkActivated(DocumentLink link) {
            linkObserver.accept(link);
        }

        @Override
        public boolean onTabPressed(String newText, int caret) {
            return expandFunctionWord(this, newText, caret);
        }
    }

    /** What Tab would do: replace {@code word} with {@code replacement}, creating {@code create} first if not null. */
    private record TabExpansion(LanguageSupport.Word word, String replacement, Path create) {
    }

    /**
     * Tab shortcuts in a function argument: {@code this} becomes the open function's id, and {@code /name} the id of a
     * sibling function (same folder), which is created if missing.
     */
    private Optional<TabExpansion> tabExpansion(Document document, String text, int caret) {
        Path file = document.file;
        if (file == null || document.language == null) {
            return Optional.empty();
        }
        Optional<LanguageSupport.Word> word = document.language.functionWordAt(text, caret);
        DataPackLayout layout = document.language.dataPackLayout();
        Optional<DataPackLayout.ResourceFile> own = layout.dataPath(file.toString()).flatMap(layout::locate)
                .filter(resource -> !resource.tag() && DataPackLayout.FUNCTION.equals(resource.kind().id()));
        if (word.isEmpty() || own.isEmpty()) {
            return Optional.empty();
        }
        String id = own.get().id();
        String written = word.get().text();
        if (written.equals("this")) {
            return Optional.of(new TabExpansion(word.get(), id, null));
        }
        if (!written.startsWith("/") || written.length() < 2 || written.endsWith("/")) {
            return Optional.empty();
        }
        int colon = id.indexOf(':');
        int slash = id.lastIndexOf('/');
        String folder = slash > colon ? id.substring(0, slash + 1) : id.substring(0, colon + 1);
        String name = written.substring(1);
        Path sibling = file.resolveSibling(name + own.get().kind().extension());
        return Optional.of(new TabExpansion(word.get(), folder + name, Files.notExists(sibling) ? sibling : null));
    }

    private boolean expandFunctionWord(Document document, String text, int caret) {
        Optional<TabExpansion> expansion = tabExpansion(document, text, caret);
        if (expansion.isEmpty()) {
            return false;
        }
        TabExpansion tab = expansion.get();
        if (tab.create() != null) {
            try {
                Files.createDirectories(tab.create().getParent());
                Files.createFile(tab.create());
            } catch (IOException | RuntimeException e) {
                messageObserver.accept("Could not create " + tab.create().getFileName() + ": " + e.getMessage());
                return false;
            }
        }
        document.view.showHint(null);
        document.view.replaceRange(tab.word().start(), tab.word().end(), tab.replacement());
        document.view.setCaret(tab.word().start() + tab.replacement().length());
        return true;
    }

    /** Tells the editor what Tab would do at the caret, so it can show it. */
    private void showTabHint(Document document) {
        String text = document.text;
        int offset = 0;
        for (int i = 1; i < document.line && offset >= 0; i++) {
            int newline = text.indexOf('\n', offset);
            offset = newline < 0 ? -1 : newline + 1;
        }
        EditorView.Hint hint = null;
        if (offset >= 0 && offset + document.column - 1 <= text.length()) {
            int caret = offset + document.column - 1;
            hint = tabExpansion(document, text, caret).map(tab -> new EditorView.Hint(tab.word().start(),
                    tab.word().end(), (tab.create() != null ? "Tab: create function " : "Tab: insert ") + tab.replacement(),
                    tab.create() != null)).orElse(null);
        }
        document.view.showHint(hint);
    }

    private final LanguageSupportProvider languages;
    private final UiExecutor ui;
    private final Debouncer analysis;

    private volatile EditorTabsView view;
    /** The active Minecraft version's language support, without project files. */
    private volatile LanguageSupport baseSupport;
    private volatile Collection<String> dataPackFiles = List.of();
    private volatile Collection<String> assetFiles = List.of();
    /** {@link #baseSupport} with {@link #dataPackFiles} and {@link #assetFiles}. */
    private volatile LanguageSupport projectSupport;
    /** The open documents in tab order. Changed on the UI thread, read by the analysis thread too. */
    private final List<Document> documents = new CopyOnWriteArrayList<>();
    /** The selected tab's document, or null when no tab is open. */
    private volatile Document active;
    private long activations;
    private boolean wordWrap;
    private CaretObserver caretObserver = (line, column) -> { };
    private IntConsumer problemObserver = count -> { };
    private Consumer<DocumentLink> linkObserver = link -> { };
    private Consumer<String> messageObserver = message -> { };
    private Consumer<Path> newFileObserver = folder -> { };
    private Runnable tabsObserver = () -> { };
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

    /** Binds the view and opens the sample in its first tab. Must be called on the UI thread. */
    public void attach(EditorTabsView view) {
        this.view = view;
        this.baseSupport = languages.languageSupport();
        this.projectSupport = withProjectFiles(baseSupport);
        view.setListener(this);
        activate(add(0, null, loadSample()));
    }

    /**
     * Shows {@code path} in the editor: selects its tab if it is open, else opens it in a new tab next to the active
     * one (the sample's tab closes). Later saves write back to it. Like JetBrains IDEs, the tab that is left is saved
     * first if it was modified. Must be called on the UI thread.
     *
     * @throws IOException if the file cannot be read or is not text; the active tab stays active
     */
    public void openFile(Path path) throws IOException {
        Optional<Document> open = find(path);
        if (open.isPresent()) {
            activate(open.get());
            return;
        }
        String content = readText(path);
        Document current = active;
        int index = current == null ? documents.size() : documents.indexOf(current) + 1;
        Document opened = add(index, path, content);
        activate(opened);
        documents.stream().filter(document -> document.file == null).toList().forEach(this::remove);
    }

    /** The open files in tab order (the sample is not a file). */
    public List<Path> openFiles() {
        return documents.stream().map(document -> document.file).filter(Objects::nonNull).toList();
    }

    /** The active document's text now; empty when no tab is open. */
    public String text() {
        Document current = active;
        return current == null ? "" : current.text;
    }

    /** The active tab's title (the file name, marked when deleted), or empty when no tab is open. */
    public Optional<String> activeTitle() {
        return Optional.ofNullable(active).map(Document::title);
    }

    /**
     * Replaces the active document's text with {@code newText} from another source (misode), as the smallest edit so
     * the caret, undo history and untouched lines stay. Must be called on the UI thread.
     */
    public void replaceText(String newText) {
        Document current = active;
        if (current == null) {
            return;
        }
        String normalized = newText.replace("\r\n", "\n");
        JsonSync.edit(current.text, normalized)
                .ifPresent(edit -> current.view.replaceRange(edit.start(), edit.end(), edit.replacement()));
    }

    /** The text of {@code file}'s tab now, or empty if no tab has it open. */
    public Optional<String> text(Path file) {
        return find(file).map(document -> document.text);
    }

    /**
     * Replaces the text of {@code file}'s tab with {@code newText} from another source (the translation table), as the
     * smallest edit, and saves it, as leaving the tab would. Returns false if no tab has the file open. Must be called on
     * the UI thread.
     */
    public boolean replaceText(Path file, String newText) {
        Optional<Document> open = find(file);
        if (open.isEmpty()) {
            return false;
        }
        Document document = open.get();
        JsonSync.edit(document.text, newText.replace("\r\n", "\n"))
                .ifPresent(edit -> document.view.replaceRange(edit.start(), edit.end(), edit.replacement()));
        saveQuietly(document);
        return true;
    }

    /** Moves the caret to a 1-based line of the active document. Must be called on the UI thread. */
    public void goToLine(int line) {
        Document current = active;
        if (current != null && line > 0) {
            current.view.goToLine(line);
        }
    }

    /** The active document's file, or empty for the sample or when no tab is open. */
    public Optional<Path> currentFile() {
        Document current = active;
        return current == null ? Optional.empty() : Optional.ofNullable(current.file);
    }

    /**
     * Writes the active document to its file, recreating it if it was deleted. Returns the file, or empty if there is
     * nothing to save to (the sample, no tab).
     */
    public Optional<Path> save() throws IOException {
        Document current = active;
        return current == null || current.file == null ? Optional.empty() : Optional.of(save(current));
    }

    private Path save(Document document) throws IOException {
        Path target = document.file;
        String content = document.text;
        Files.writeString(target, content, StandardCharsets.UTF_8);
        document.savedText = content;
        if (document.deleted) {
            document.deleted = false;
            document.showTab();
        }
        return target;
    }

    /** Saves the active document if its text differs from what was last read or saved. */
    public void saveIfModified() throws IOException {
        Document current = active;
        if (current != null && current.modified()) {
            save(current);
        }
    }

    /** Saves {@code document} if modified; reports a failure and returns false. */
    private boolean saveQuietly(Document document) {
        if (!document.modified()) {
            return true;
        }
        try {
            save(document);
            return true;
        } catch (IOException e) {
            messageObserver.accept("Could not save " + document.title() + ": " + e.getMessage());
            return false;
        }
    }

    /**
     * Follows a rename or move of open files, or of a folder above them. Returns whether an open file was affected.
     */
    public boolean fileMoved(Path from, Path to) {
        boolean affected = false;
        for (Document document : documents) {
            Path current = document.file;
            if (current == null || !current.startsWith(from)) {
                continue;
            }
            affected = true;
            document.file = to.resolve(from.relativize(current).toString());
            document.showTab();
            // A rename can change the language (tick.txt -> tick.mcfunction) or the kind (moved into loot_table/).
            updateLanguage(document);
            scheduleAnalysis(document);
            if (document == active) {
                documentObserver.documentOpened(document.file, document.text);
            }
        }
        return affected;
    }

    /**
     * Open files, or a folder above them, were deleted. Their text stays in their tabs, but leaving or closing a tab
     * no longer writes it back (an explicit save still does). Returns whether an open file was affected.
     */
    public boolean fileDeleted(Path path) {
        boolean affected = false;
        for (Document document : documents) {
            Path current = document.file;
            if (current == null || !current.startsWith(path)) {
                continue;
            }
            affected = true;
            document.savedText = document.text;
            document.deleted = true;
            document.showTab();
        }
        return affected;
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

    /** Receives problems for the status bar, e.g. that a file could not be saved when its tab was left. */
    public void setMessageObserver(Consumer<String> observer) {
        this.messageObserver = observer;
    }

    /** Called when the open files ({@link #openFiles}) or the active one changed. */
    public void setTabsObserver(Runnable observer) {
        this.tabsObserver = observer;
    }

    /** Follows the active document and its text, e.g. to mirror it in misode. */
    public void setDocumentObserver(DocumentObserver observer) {
        this.documentObserver = observer;
    }

    @Override
    public void onTabSelected(EditorView editor) {
        byView(editor).ifPresent(this::activate);
    }

    @Override
    public void onTabCloseRequested(EditorView editor) {
        byView(editor).ifPresent(this::close);
    }

    @Override
    public void onCloseOthersRequested(EditorView editor) {
        byView(editor).ifPresent(keep -> {
            activate(keep);
            documents.stream().filter(document -> document != keep).toList().forEach(this::close);
        });
    }

    @Override
    public void onCloseAllRequested() {
        List.copyOf(documents).forEach(this::close);
    }

    @Override
    public void onTabMoved(EditorView editor, int index) {
        byView(editor).ifPresent(document -> {
            documents.remove(document);
            documents.add(Math.clamp(index, 0, documents.size()), document);
            tabsObserver.run();
        });
    }

    @Override
    public void onNewFileRequested(EditorView editor) {
        byView(editor).map(document -> document.file).map(Path::getParent).ifPresent(newFileObserver);
    }

    /** Receives the folder of the tab on which the user chose New File. */
    public void setNewFileObserver(Consumer<Path> observer) {
        this.newFileObserver = observer;
    }

    /** Saves {@code document} if modified and closes its tab; a file that cannot be saved stays open. */
    private void close(Document document) {
        if (!document.deleted && !saveQuietly(document)) {
            return;
        }
        if (document == active) {
            Document next = documents.stream().filter(other -> other != document)
                    .max(Comparator.comparingLong(other -> other.activated)).orElse(null);
            if (next != null) {
                activate(next);
            } else {
                active = null;
                problemObserver.accept(0);
                documentObserver.documentOpened(null, "");
            }
        }
        remove(document);
    }

    private void remove(Document document) {
        documents.remove(document);
        view.closeTab(document.view);
        tabsObserver.run();
    }

    /** Opens a tab for {@code text} at {@code index} without selecting it. */
    private Document add(int index, Path file, String text) {
        EditorView editor = view.addTab(index, file == null ? SAMPLE_TITLE : nameOf(file), null);
        Document document = new Document(editor, file, text);
        document.showTab();
        editor.setListener(document);
        editor.setWordWrap(wordWrap);
        // The language goes first, so the text is never highlighted as another language.
        updateLanguage(document);
        editor.setText(text);
        documents.add(index, document);
        scheduleAnalysis(document);
        return document;
    }

    /** Makes {@code document} the active one, saving the document that is left if it was modified. */
    private void activate(Document document) {
        document.activated = ++activations;
        Document previous = active;
        view.selectTab(document.view);
        if (previous == document) {
            return;
        }
        if (previous != null && !previous.deleted) {
            saveQuietly(previous);
        }
        active = document;
        caretObserver.caretMoved(document.line, document.column);
        problemObserver.accept(document.problems);
        documentObserver.documentOpened(document.file, document.text);
        tabsObserver.run();
    }

    private Optional<Document> find(Path file) {
        return documents.stream().filter(document -> file.equals(document.file)).findFirst();
    }

    private Optional<Document> byView(EditorView editor) {
        return documents.stream().filter(document -> document.view == editor).findFirst();
    }

    private static String nameOf(Path file) {
        Path name = file.getFileName();
        return name == null ? file.toString() : name.toString();
    }

    /** Re-selects the language for {@code document}'s file and hands it to its editor. */
    private void updateLanguage(Document document) {
        LanguageSupport project = projectSupport;
        if (project == null) {
            return;
        }
        Path file = document.file;
        document.language = project.forFile(file == null ? null : file.toString());
        document.view.setLanguageSupport(document.language);
    }

    private void updateLanguages() {
        documents.forEach(this::updateLanguage);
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
        updateLanguages();
    }

    /** Wraps long lines in every tab, and in the tabs opened later, or stops wrapping them. */
    public void setWordWrap(boolean wordWrap) {
        this.wordWrap = wordWrap;
        documents.forEach(document -> document.view.setWordWrap(wordWrap));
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
        updateLanguages();
    }

    private LanguageSupport withProjectFiles(LanguageSupport base) {
        return base.withDataPackFiles(dataPackFiles).withResourcePackFiles(assetFiles);
    }

    @EventListener
    public void onMinecraftDataChanged(MinecraftDataChangedEvent event) {
        baseSupport = event.languageSupport();
        if (view == null) {
            return;
        }
        ui.execute(() -> {
            projectSupport = withProjectFiles(baseSupport);
            updateLanguages();
            documents.forEach(this::scheduleAnalysis);
        });
    }

    /**
     * Marks {@code document} for analysis. One debounced job analyzes every marked document, so a quick switch to
     * another tab never drops the analysis of the one that was edited.
     */
    private void scheduleAnalysis(Document document) {
        document.stale = true;
        analysis.submit(() -> {
            for (Document stale : documents) {
                if (!stale.stale) {
                    continue;
                }
                stale.stale = false;
                List<Diagnostic> diagnostics = stale.language.diagnose(stale.text);
                ui.execute(() -> {
                    stale.view.showDiagnostics(diagnostics);
                    stale.problems = diagnostics.size();
                    if (stale == active) {
                        problemObserver.accept(diagnostics.size());
                    }
                });
            }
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
