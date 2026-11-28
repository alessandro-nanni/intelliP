package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.language.LanguageSupportProvider;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import com.asdrucorp.intellip.minecraft.MinecraftDataStatusEvent;
import com.asdrucorp.intellip.project.CreatedProject;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/** Drives the main window and wires the editor presenter into it. */
@Component
public class MainPresenter implements MainView.Listener {

    private final EditorPresenter editorPresenter;
    private final NewProjectPresenter newProjectPresenter;
    private final LanguageSupportProvider languages;
    private final UiExecutor ui;
    private final AppLifecycle lifecycle;
    private final Theme initialTheme;

    private volatile MainView view;

    public MainPresenter(EditorPresenter editorPresenter, NewProjectPresenter newProjectPresenter,
                         LanguageSupportProvider languages, UiExecutor ui, AppLifecycle lifecycle,
                         IntelliPProperties properties) {
        this.editorPresenter = editorPresenter;
        this.newProjectPresenter = newProjectPresenter;
        this.languages = languages;
        this.ui = ui;
        this.lifecycle = lifecycle;
        this.initialTheme = Theme.fromConfig(properties.ui().theme());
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
        editorPresenter.attach(view.editor());
        view.open();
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
    public void onSaveRequested() {
        try {
            Optional<Path> saved = editorPresenter.save();
            view.setBackgroundStatus(saved.map(path -> "Saved " + path.getFileName()).orElse("Nothing to save: the sample is not a file"), false);
        } catch (IOException e) {
            view.setBackgroundStatus("Could not save: " + e.getMessage(), false);
        }
    }

    /** Opens a project that was just created: its main function goes into the editor. */
    void openProject(CreatedProject created) {
        view.setProjectName(created.name());
        view.setDocumentName(created.mainFunction().getFileName().toString());
        try {
            editorPresenter.openFile(created.mainFunction());
        } catch (IOException e) {
            view.setBackgroundStatus("Created " + created.root() + ", but could not open "
                    + created.mainFunction().getFileName() + ": " + e.getMessage(), false);
            return;
        }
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
