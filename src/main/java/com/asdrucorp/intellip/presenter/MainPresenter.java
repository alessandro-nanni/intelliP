package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.language.LanguageSupportProvider;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import com.asdrucorp.intellip.minecraft.MinecraftDataStatusEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Drives the main window and wires the editor presenter into it. */
@Component
public class MainPresenter implements MainView.Listener {

    private final EditorPresenter editorPresenter;
    private final LanguageSupportProvider languages;
    private final UiExecutor ui;
    private final AppLifecycle lifecycle;
    private final Theme initialTheme;

    private volatile MainView view;

    public MainPresenter(EditorPresenter editorPresenter, LanguageSupportProvider languages, UiExecutor ui,
                         AppLifecycle lifecycle, IntelliPProperties properties) {
        this.editorPresenter = editorPresenter;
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
