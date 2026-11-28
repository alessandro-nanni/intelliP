package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import com.asdrucorp.intellip.language.FallbackGrammar;
import com.asdrucorp.intellip.misode.MisodeGenerators;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

class MisodePresenterTest {

    static final String CONFIG = """
            {"versions": [{"id": "26.2"}, {"id": "26.3"}],
             "generators": [{"id": "loot_table", "url": "loot-table"}, {"id": "recipe", "url": "recipe"}]}
            """;
    static final Path LOOT = Path.of("pack", "data", "ns", "loot_table", "chest.json");
    static final Path LOOT_2 = Path.of("pack", "data", "ns", "loot_table", "barrel.json");
    static final Path RECIPE = Path.of("pack", "data", "ns", "recipe", "a.json");
    static final Path FUNCTION = Path.of("pack", "data", "ns", "function", "tick.mcfunction");

    static final class FakeView implements MisodeView {
        Listener listener;
        boolean switchVisible;
        Mode mode;
        String progress;
        int percent;
        boolean progressShown;
        String message;
        String notice;
        final List<String> loaded = new ArrayList<>();
        final List<String> sent = new ArrayList<>();

        @Override
        public void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void setModeSwitch(boolean visible, String description) {
            switchVisible = visible;
        }

        @Override
        public void showMode(Mode mode) {
            this.mode = mode;
        }

        @Override
        public void showProgress(String message, int percent) {
            this.progress = message;
            this.percent = percent;
            this.progressShown = true;
        }

        @Override
        public void hideProgress() {
            progressShown = false;
        }

        @Override
        public void showMessage(String message) {
            this.message = message;
        }

        @Override
        public void setNotice(String notice) {
            this.notice = notice;
        }

        @Override
        public void loadPage(String url) {
            loaded.add(url);
        }

        @Override
        public void sendText(String text) {
            sent.add(text);
        }

        @Override
        public void applyTheme(Theme theme) {
        }
    }

    static final class FakeDocument implements MisodePresenter.Document {
        String text = "";
        int replacements;

        @Override
        public String text() {
            return text;
        }

        @Override
        public void replaceText(String text) {
            this.text = text;
            replacements++;
        }
    }

    static final class FakeRuntime implements BrowserRuntime {
        CompletableFuture<Void> future = new CompletableFuture<>();
        Progress progress;
        int starts;

        @Override
        public CompletableFuture<Void> start(Progress progress) {
            this.progress = progress;
            starts++;
            return future;
        }
    }

    private final FakeView view = new FakeView();
    private final FakeDocument document = new FakeDocument();
    private final FakeRuntime runtime = new FakeRuntime();
    private final List<String> status = new ArrayList<>();
    private MisodePresenter presenter;

    @BeforeEach
    void setUp() {
        MisodeGenerators generators = MisodeGenerators.fromConfig(JsonParser.parseString(CONFIG).getAsJsonObject());
        presenter = new MisodePresenter(() -> CompletableFuture.completedFuture(generators), runtime, Runnable::run,
                Runnable::run, "https://misode.example/", true);
        presenter.setStatusObserver((message, busy) -> status.add(message));
        presenter.attach(view, document);
    }

    private void open(Path file, String text) {
        document.text = text;
        presenter.documentOpened(file, text);
    }

    private void edit(String text) {
        document.text = text;
        presenter.textChanged(text);
    }

    /** Opens a loot table in Split mode with the engine started and the page loaded and ready. */
    private void readySplit(String fileText, String pageText) {
        open(LOOT, fileText);
        presenter.onModeSelected(MisodeView.Mode.SPLIT);
        runtime.future.complete(null);
        view.listener.onPageReady(pageText);
    }

    @Test
    void offersTheSwitchOnlyForFilesWithAGenerator() {
        open(FUNCTION, "say hi");
        assertThat(view.switchVisible).isFalse();
        open(LOOT, "{}");
        assertThat(view.switchVisible).isTrue();
        assertThat(view.mode).isEqualTo(MisodeView.Mode.TEXT);
        assertThat(runtime.starts).isZero();
    }

    @Test
    void firstUseShowsInstallProgressThenLoadsTheGenerator() {
        open(LOOT, "{\"pools\": []}");
        presenter.onModeSelected(MisodeView.Mode.SPLIT);
        assertThat(runtime.starts).isEqualTo(1);
        assertThat(view.progressShown).isTrue();

        runtime.progress.update(BrowserRuntime.Stage.DOWNLOADING, 41.6f);
        assertThat(view.progress).contains("Downloading");
        assertThat(view.percent).isEqualTo(42);
        assertThat(status).last().asString().contains("42%");
        runtime.progress.update(BrowserRuntime.Stage.EXTRACTING, -1);
        assertThat(view.percent).isEqualTo(-1);
        assertThat(view.loaded).isEmpty();

        runtime.future.complete(null);
        assertThat(view.loaded).containsExactly("https://misode.example/loot-table/");
        assertThat(view.progress).isEqualTo("Loading misode…");
    }

    @Test
    void anEngineThatCannotRunShowsWhy() {
        open(LOOT, "{}");
        presenter.onModeSelected(MisodeView.Mode.MISODE);
        runtime.future.completeExceptionally(new IllegalStateException("unsupported platform"));
        assertThat(view.message).contains("unsupported platform");
        assertThat(view.loaded).isEmpty();
    }

    @Test
    void readyPageReceivesTheEditorsText() {
        readySplit("{\"pools\": []}", "{\"type\": \"minecraft:chest\"}");
        assertThat(view.progressShown).isFalse();
        assertThat(view.sent).containsExactly("{\"pools\": []}");
    }

    @Test
    void misodeEditsReachTheEditorAndEchoesDoNot() {
        readySplit("{\"pools\": []}", "{}");
        // misode reformats what it was sent: same meaning, nothing to do.
        view.listener.onPageTextChanged("{\n  \"pools\": []\n}\n");
        assertThat(document.replacements).isZero();

        view.listener.onPageTextChanged("{\n  \"pools\": [{\"rolls\": 1}]\n}\n");
        assertThat(document.text).isEqualTo("{\n  \"pools\": [{\"rolls\": 1}]\n}\n");
        // The editor reporting that change back does not bounce it to misode again.
        edit(document.text);
        assertThat(view.sent).hasSize(1);
    }

    @Test
    void editorEditsReachMisodeOnlyWhileValid() {
        readySplit("{}", "{}");
        assertThat(view.sent).isEmpty();
        edit("{\"pools\": [");
        assertThat(view.sent).isEmpty();
        assertThat(view.notice).contains("errors");
        edit("{\"pools\": []}");
        assertThat(view.sent).containsExactly("{\"pools\": []}");
        assertThat(view.notice).isNull();
    }

    @Test
    void misodesStaleStateNeverOverwritesTheFile() {
        // The editor's JSON is broken, misode shows its own last draft: the draft is not copied into the file.
        readySplit("{\"pools\": [", "{\"type\": \"minecraft:entity\"}");
        assertThat(document.replacements).isZero();
        assertThat(view.sent).isEmpty();
    }

    @Test
    void blankFilesStartAsAnEmptyObjectWithoutTouchingTheFile() {
        readySplit("", "{\"type\": \"minecraft:entity\"}");
        assertThat(view.sent).containsExactly("{}");
        view.listener.onPageTextChanged("{}\n");
        assertThat(document.text).isEmpty();
    }

    @Test
    void textModeStopsSyncing() {
        readySplit("{}", "{}");
        presenter.onModeSelected(MisodeView.Mode.TEXT);
        edit("{\"a\": 1}");
        assertThat(view.sent).isEmpty();
        presenter.onModeSelected(MisodeView.Mode.SPLIT);
        assertThat(view.sent).containsExactly("{\"a\": 1}");
        assertThat(view.loaded).hasSize(1);
    }

    @Test
    void anotherFileOfTheSameKindReusesThePage() {
        readySplit("{}", "{}");
        open(LOOT_2, "{\"pools\": []}");
        assertThat(view.loaded).hasSize(1);
        assertThat(view.sent).containsExactly("{\"pools\": []}");
    }

    @Test
    void anotherKindLoadsItsGenerator() {
        readySplit("{}", "{}");
        open(RECIPE, "{\"type\": \"minecraft:crafting_shaped\"}");
        assertThat(view.loaded).containsExactly("https://misode.example/loot-table/", "https://misode.example/recipe/");
        // Nothing is synced until the new page is ready.
        view.listener.onPageTextChanged("{\"type\": \"other\"}");
        assertThat(document.replacements).isZero();
    }

    @Test
    void filesWithoutAGeneratorFallBackToTextAndKeepThePreference() {
        readySplit("{}", "{}");
        open(FUNCTION, "say hi");
        assertThat(view.mode).isEqualTo(MisodeView.Mode.TEXT);
        open(LOOT, "{}");
        assertThat(view.mode).isEqualTo(MisodeView.Mode.SPLIT);
    }

    @Test
    void leavingTheGeneratorInsideMisodeStopsSyncing() {
        readySplit("{}", "{}");
        view.listener.onPageLeft();
        view.listener.onPageTextChanged("{\"other\": true}");
        assertThat(document.replacements).isZero();
        assertThat(view.notice).contains("Not synced");
        presenter.onModeSelected(MisodeView.Mode.SPLIT);
        assertThat(view.loaded).hasSize(2);
    }

    @Test
    void usesTheActiveMinecraftVersionWhenMisodeKnowsIt() {
        presenter.onMinecraftDataChanged(new MinecraftDataChangedEvent(FallbackGrammar.languageSupport(), "26.3"));
        readySplit("{}", "{}");
        assertThat(view.loaded).containsExactly("https://misode.example/loot-table/?version=26.3");
    }

    @Test
    void loadFailuresAreShownAndRetried() {
        readySplit("{}", "{}");
        view.listener.onPageFailed("ERR_INTERNET_DISCONNECTED");
        assertThat(view.message).contains("ERR_INTERNET_DISCONNECTED");
        presenter.onModeSelected(MisodeView.Mode.SPLIT);
        assertThat(view.loaded).hasSize(2);
    }
}
