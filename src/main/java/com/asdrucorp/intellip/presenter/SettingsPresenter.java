package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.settings.SettingsStore;
import com.asdrucorp.intellip.settings.UserSettings;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Drives the Settings tab: the theme, the project tree's indent and word wrap. Values come from the settings file, else
 * from the {@code intellip.ui.*} configuration; every change is applied through the {@link Host} at once and saved.
 */
@Component
public class SettingsPresenter implements SettingsView.Listener {

    /** Where settings take effect. Called on the UI thread. */
    public interface Host {
        void applyTheme(Theme theme);

        void setTreeIndent(int treeIndent);

        void setWordWrap(boolean wordWrap);
    }

    private final SettingsStore store;
    private final UserSettings defaults;
    private UserSettings settings;
    private SettingsView view;
    private Host host;

    @Autowired
    public SettingsPresenter(SettingsStore store, IntelliPProperties properties) {
        this(store, new UserSettings(Theme.fromConfig(properties.ui().theme()).id(), properties.ui().treeIndent(),
                properties.ui().wordWrap()));
    }

    SettingsPresenter(SettingsStore store, UserSettings defaults) {
        this.store = store;
        this.defaults = defaults;
        this.settings = store.load(defaults);
    }

    /** The theme to install before any window exists. */
    public Theme theme() {
        return Theme.fromConfig(settings.theme());
    }

    /** Binds the view and applies every setting through {@code host}. Must be called on the UI thread. */
    public void attach(SettingsView view, Host host) {
        this.view = view;
        this.host = host;
        view.setListener(this);
        view.setTreeIndentRange(UserSettings.MIN_TREE_INDENT, UserSettings.MAX_TREE_INDENT);
        view.showValues(values());
        host.applyTheme(theme());
        host.setTreeIndent(settings.treeIndent());
        host.setWordWrap(settings.wordWrap());
    }

    /** Opens the Settings tab. */
    public void open() {
        view.open();
    }

    @Override
    public void onThemeChanged(Theme theme) {
        if (theme != theme()) {
            update(settings.withTheme(theme.id()));
            host.applyTheme(theme);
        }
        view.showValues(values());
    }

    @Override
    public void onTreeIndentChanged(int treeIndent) {
        UserSettings changed = settings.withTreeIndent(treeIndent);
        if (changed.treeIndent() != settings.treeIndent()) {
            update(changed);
            host.setTreeIndent(changed.treeIndent());
        }
        view.showValues(values());
    }

    @Override
    public void onWordWrapChanged(boolean wordWrap) {
        if (wordWrap != settings.wordWrap()) {
            update(settings.withWordWrap(wordWrap));
            host.setWordWrap(wordWrap);
        }
        view.showValues(values());
    }

    @Override
    public void onResetRequested() {
        onThemeChanged(Theme.fromConfig(defaults.theme()));
        onTreeIndentChanged(defaults.treeIndent());
        onWordWrapChanged(defaults.wordWrap());
    }

    private void update(UserSettings changed) {
        settings = changed;
        store.save(changed);
    }

    private SettingsView.Values values() {
        return new SettingsView.Values(theme(), settings.treeIndent(), settings.wordWrap());
    }
}
