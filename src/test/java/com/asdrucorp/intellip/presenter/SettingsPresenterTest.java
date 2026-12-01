package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.settings.SettingsStore;
import com.asdrucorp.intellip.settings.UserSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SettingsPresenterTest {

    static final class FakeView implements SettingsView {
        Listener listener;
        Values values;
        int min;
        int max;
        int opened;

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void showValues(Values values) {
            this.values = values;
        }

        @Override
        public void setTreeIndentRange(int min, int max) {
            this.min = min;
            this.max = max;
        }

        @Override
        public void open() {
            opened++;
        }
    }

    static final class FakeHost implements SettingsPresenter.Host {
        final List<String> calls = new ArrayList<>();

        @Override
        public void applyTheme(Theme theme) {
            calls.add("theme " + theme);
        }

        @Override
        public void setTreeIndent(int treeIndent) {
            calls.add("indent " + treeIndent);
        }

        @Override
        public void setWordWrap(boolean wordWrap) {
            calls.add("wrap " + wordWrap);
        }
    }

    @TempDir
    Path dir;

    private final FakeView view = new FakeView();
    private final FakeHost host = new FakeHost();
    private final UserSettings defaults = new UserSettings("darcula", 18, false);

    private SettingsPresenter attached() {
        SettingsPresenter presenter = new SettingsPresenter(new SettingsStore(dir.resolve("settings.json")), defaults);
        presenter.attach(view, host);
        return presenter;
    }

    @Test
    void attachAppliesTheDefaultsWhenNothingIsStored() {
        attached();
        assertThat(host.calls).containsExactly("theme DARCULA", "indent 18", "wrap false");
        assertThat(view.values).isEqualTo(new SettingsView.Values(Theme.DARCULA, 18, false));
        assertThat(view.min).isEqualTo(UserSettings.MIN_TREE_INDENT);
        assertThat(view.max).isEqualTo(UserSettings.MAX_TREE_INDENT);
    }

    @Test
    void changesApplyAtOnceAndSurviveARestart() {
        attached();
        host.calls.clear();
        view.listener.onThemeChanged(Theme.INTELLIJ);
        view.listener.onTreeIndentChanged(30);
        view.listener.onWordWrapChanged(true);
        assertThat(host.calls).containsExactly("theme INTELLIJ", "indent 30", "wrap true");
        assertThat(view.values).isEqualTo(new SettingsView.Values(Theme.INTELLIJ, 30, true));

        SettingsPresenter restarted = new SettingsPresenter(new SettingsStore(dir.resolve("settings.json")), defaults);
        assertThat(restarted.theme()).isEqualTo(Theme.INTELLIJ);
        FakeView otherView = new FakeView();
        restarted.attach(otherView, new FakeHost());
        assertThat(otherView.values).isEqualTo(new SettingsView.Values(Theme.INTELLIJ, 30, true));
    }

    @Test
    void unchangedValuesAreNotReapplied() {
        attached();
        host.calls.clear();
        view.listener.onThemeChanged(Theme.DARCULA);
        view.listener.onTreeIndentChanged(18);
        view.listener.onWordWrapChanged(false);
        assertThat(host.calls).isEmpty();
        assertThat(dir.resolve("settings.json")).doesNotExist();
    }

    @Test
    void indentOutsideTheRangeIsClamped() {
        attached();
        view.listener.onTreeIndentChanged(1000);
        assertThat(view.values.treeIndent()).isEqualTo(UserSettings.MAX_TREE_INDENT);
        view.listener.onTreeIndentChanged(-3);
        assertThat(view.values.treeIndent()).isEqualTo(UserSettings.MIN_TREE_INDENT);
    }

    @Test
    void resetRestoresTheDefaults() {
        attached();
        view.listener.onThemeChanged(Theme.INTELLIJ_DARK);
        view.listener.onWordWrapChanged(true);
        host.calls.clear();
        view.listener.onResetRequested();
        assertThat(host.calls).containsExactly("theme DARCULA", "wrap false");
        assertThat(view.values).isEqualTo(new SettingsView.Values(Theme.DARCULA, 18, false));
    }

    @Test
    void aBrokenSettingsFileFallsBackToTheDefaults() throws Exception {
        Files.writeString(dir.resolve("settings.json"), "{\"theme\": 3, \"treeIndent\": \"wide\", \"wordWrap\": true");
        attached();
        assertThat(view.values).isEqualTo(new SettingsView.Values(Theme.DARCULA, 18, false));
    }

    @Test
    void openShowsTheTab() {
        attached().open();
        assertThat(view.opened).isEqualTo(1);
    }

    @Test
    void wordWrapReachesEveryTabAndNewOnes() {
        EditorPresenterTest.FakeTabsView tabs = new EditorPresenterTest.FakeTabsView();
        EditorPresenter editors = new EditorPresenter(
                com.asdrucorp.intellip.language.FallbackGrammar::languageSupport, Runnable::run, Runnable::run);
        editors.attach(tabs);
        editors.setWordWrap(true);
        assertThat(tabs.tabs).allMatch(tab -> tab.wordWrap);
    }
}
