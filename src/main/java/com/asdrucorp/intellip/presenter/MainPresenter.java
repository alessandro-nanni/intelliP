package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.LanguageSupportProvider;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import com.asdrucorp.intellip.minecraft.MinecraftDataStatusEvent;
import com.asdrucorp.intellip.project.CreatedProject;
import com.asdrucorp.intellip.project.RecentFolders;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Drives the main window and wires the editor and project tree presenters into it. On startup it reopens the folder
 * that was open last and the file that was last open in it ({@code intellip.projects.reopen-last}).
 */
@Component
public class MainPresenter implements MainView.Listener, ProjectTreePresenter.Host {

    private final EditorPresenter editorPresenter;
    private final NewProjectPresenter newProjectPresenter;
    private final ProjectTreePresenter projectTreePresenter;
    private final ConsolePresenter consolePresenter;
    private final MisodePresenter misodePresenter;
    private final DataPackIndexer dataPackIndexer;
    private final RecentFolders recentFolders;
    private final LanguageSupportProvider languages;
    private final UiExecutor ui;
    private final AppLifecycle lifecycle;
    private final Theme initialTheme;
    private final Path projectsLocation;
    private final boolean reopenLast;

    private volatile MainView view;

    public MainPresenter(EditorPresenter editorPresenter, NewProjectPresenter newProjectPresenter,
                         ProjectTreePresenter projectTreePresenter, ConsolePresenter consolePresenter,
                         MisodePresenter misodePresenter, DataPackIndexer dataPackIndexer,
                         RecentFolders recentFolders, LanguageSupportProvider languages, UiExecutor ui,
                         AppLifecycle lifecycle, IntelliPProperties properties) {
        this.editorPresenter = editorPresenter;
        this.newProjectPresenter = newProjectPresenter;
        this.projectTreePresenter = projectTreePresenter;
        this.consolePresenter = consolePresenter;
        this.misodePresenter = misodePresenter;
        this.dataPackIndexer = dataPackIndexer;
        this.recentFolders = recentFolders;
        this.languages = languages;
        this.ui = ui;
        this.lifecycle = lifecycle;
        this.initialTheme = Theme.fromConfig(properties.ui().theme());
        this.projectsLocation = properties.projects().resolvedLocation();
        this.reopenLast = properties.projects().reopenLast();
    }

    /** Binds the view and shows it. Must be called on the UI thread. */
    public void attach(MainView view) {
        this.view = view;
        view.setListener(this);
        view.applyTheme(initialTheme);
        view.setDocumentName("example.mcfunction");
        view.setGrammarDescription(languages.languageSupport().description());
        view.setCaretPosition(1, 1);
        editorPresenter.setCaretObserver(view::setCaretPosition);
        editorPresenter.setProblemObserver(view::setProblemCount);
        editorPresenter.setLinkObserver(this::openLink);
        misodePresenter.setStatusObserver(view::setBackgroundStatus);
        misodePresenter.attach(view.misode(), new MisodePresenter.Document() {
            @Override
            public String text() {
                return editorPresenter.text();
            }

            @Override
            public void replaceText(String text) {
                editorPresenter.replaceText(text);
            }
        });
        editorPresenter.setDocumentObserver(misodePresenter);
        editorPresenter.attach(view.editor());
        dataPackIndexer.setListener(files -> {
            editorPresenter.setDataPackFiles(files);
            consolePresenter.setDataPackFiles(files);
        });
        dataPackIndexer.setAssetListener(editorPresenter::setResourcePackFiles);
        projectTreePresenter.attach(view.projectTree(), this);
        consolePresenter.setLinkObserver(this::openConsoleLink);
        consolePresenter.attach(view.console());
        view.open();
        if (reopenLast) {
            recentFolders.list().stream().findFirst().ifPresent(folder -> {
                openFolder(folder);
                recentFolders.lastFile(folder).ifPresent(file -> openFile(file, false));
            });
        }
    }

    /** Remembers the editor's file as the open folder's last file, so the next startup reopens it. */
    private void rememberOpenFile() {
        Optional<Path> root = projectTreePresenter.root();
        Optional<Path> file = editorPresenter.currentFile();
        if (root.isPresent() && file.isPresent()) {
            recentFolders.fileOpened(root.get(), file.get());
        }
    }

    @Override
    public void onThemeSelected(Theme theme) {
        view.applyTheme(theme);
    }

    @Override
    public void onExitRequested() {
        lifecycle.exit();
    }

    @Override
    public void onNewProjectRequested() {
        newProjectPresenter.attach(view.createNewProjectView(), this::openProject);
    }

    @Override
    public void onOpenFolderRequested() {
        Path start = projectTreePresenter.root().map(Path::getParent).orElse(projectsLocation);
        view.chooseFolder("Open Folder", start).ifPresent(this::openFolder);
    }

    @Override
    public void openFolderRequested() {
        onOpenFolderRequested();
    }

    /** Shows {@code folder} in the project tree; the editor keeps its file. */
    void openFolder(Path folder) {
        Path name = folder.getFileName();
        view.setProjectName(name == null ? folder.toString() : name.toString());
        projectTreePresenter.open(folder);
        dataPackIndexer.open(folder);
        misodePresenter.setProject(folder);
        recentFolders.opened(folder);
        view.setBackgroundStatus("Opened " + folder, false);
    }

    /** Opens the file a Ctrl+clicked link points at, found in the open project's data or resource packs. */
    void openLink(DocumentLink link) {
        Optional<Path> target = link.root() == DocumentLink.Root.ASSETS
                ? dataPackIndexer.resolveAsset(link.path()) : dataPackIndexer.resolve(link.path());
        if (target.isPresent() && Files.isRegularFile(target.get())) {
            openFile(target.get(), true);
        } else {
            view.setBackgroundStatus("Cannot find " + link.target() + " (" + link.displayPath() + ") in the project", false);
        }
    }

    /** Opens the file a link in the Minecraft log points at, at the line the error names. */
    void openConsoleLink(ConsoleLine.Link link) {
        Optional<Path> target = dataPackIndexer.resolve(link.dataPath());
        if (target.isPresent() && Files.isRegularFile(target.get())) {
            openFile(target.get(), true);
            if (target.get().equals(editorPresenter.currentFile().orElse(null))) {
                editorPresenter.goToLine(link.line());
            }
        } else {
            view.setBackgroundStatus("Cannot find " + link.target() + " (data/" + link.dataPath() + ") in the project", false);
        }
    }

    @Override
    public void openFile(Path file, boolean focusEditor) {
        if (!file.equals(editorPresenter.currentFile().orElse(null))) {
            try {
                editorPresenter.openFile(file);
            } catch (IOException e) {
                view.setBackgroundStatus("Cannot open " + file.getFileName() + ": " + e.getMessage(), false);
                return;
            }
            view.setDocumentName(file.getFileName().toString());
            rememberOpenFile();
        }
        projectTreePresenter.reveal(file);
        if (focusEditor) {
            view.focusEditor();
        }
    }

    @Override
    public void pathMoved(Path from, Path to) {
        if (editorPresenter.fileMoved(from, to)) {
            editorPresenter.currentFile().ifPresent(file -> view.setDocumentName(file.getFileName().toString()));
            rememberOpenFile();
        }
    }

    @Override
    public void pathDeleted(Path path) {
        if (editorPresenter.fileDeleted(path)) {
            editorPresenter.currentFile().ifPresent(file -> view.setDocumentName(file.getFileName() + " (deleted)"));
        }
    }

    @Override
    public void onSaveRequested() {
        try {
            Optional<Path> saved = editorPresenter.save();
            view.setBackgroundStatus(saved.map(path -> "Saved " + path.getFileName()).orElse("Nothing to save: the sample is not a file"), false);
        } catch (IOException e) {
            view.setBackgroundStatus("Could not save: " + e.getMessage(), false);
        }
    }

    /** Opens a project that was just created: its folder goes into the project tree, its main function into the editor. */
    void openProject(CreatedProject created) {
        view.setProjectName(created.name());
        projectTreePresenter.open(created.root());
        dataPackIndexer.open(created.root());
        recentFolders.opened(created.root());
        try {
            editorPresenter.openFile(created.mainFunction());
        } catch (IOException e) {
            view.setBackgroundStatus("Created " + created.root() + ", but could not open "
                    + created.mainFunction().getFileName() + ": " + e.getMessage(), false);
            return;
        }
        view.setDocumentName(created.mainFunction().getFileName().toString());
        rememberOpenFile();
        projectTreePresenter.reveal(created.mainFunction());
        StringBuilder status = new StringBuilder("Created project ").append(created.name());
        if (!created.notes().isEmpty()) {
            status.append(", ").append(String.join(", ", created.notes()));
        }
        if (!created.warnings().isEmpty()) {
            status.append(". Warnings: ").append(String.join("; ", created.warnings()));
        }
        view.setBackgroundStatus(status.toString(), false);
    }

    @EventListener
    public void onStatus(MinecraftDataStatusEvent event) {
        MainView current = view;
        if (current != null) {
            ui.execute(() -> current.setBackgroundStatus(event.message(), event.busy()));
        }
    }

    @EventListener
    public void onMinecraftDataChanged(MinecraftDataChangedEvent event) {
        MainView current = view;
        if (current != null) {
            ui.execute(() -> current.setGrammarDescription(event.languageSupport().description()));
        }
    }
}
