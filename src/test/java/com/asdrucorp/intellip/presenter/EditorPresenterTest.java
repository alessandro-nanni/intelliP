package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.FallbackGrammar;
import com.asdrucorp.intellip.language.LanguageSupport;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
        public void replaceRange(int start, int end, String replacement) {
            text = text.substring(0, start) + replacement + text.substring(end);
            listener.onTextChanged(text);
        }

        @Override
        public void setLanguageSupport(LanguageSupport languageSupport) {
            this.languageSupport = languageSupport;
        }

        @Override
        public void showDiagnostics(List<Diagnostic> diagnostics) {
            this.diagnostics = diagnostics;
        }

        int line;

        @Override
        public void goToLine(int line) {
            this.line = line;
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
    void dataPackFilesExtendCompletionAndSurviveANewGrammar() {
        presenter.attach(view);
        String text = "function my_pack:";

        presenter.setDataPackFiles(List.of("my_pack/function/tick.mcfunction"));

        assertThat(view.languageSupport.complete(text, text.length()).items())
                .extracting(com.asdrucorp.intellip.language.CompletionItem::insertText).containsExactly("my_pack:tick");

        presenter.onMinecraftDataChanged(new MinecraftDataChangedEvent(FallbackGrammar.languageSupport()));

        assertThat(view.languageSupport.complete(text, text.length()).items())
                .extracting(com.asdrucorp.intellip.language.CompletionItem::insertText).containsExactly("my_pack:tick");
    }

    @Test
    void linkClicksGoToTheLinkObserver() {
        List<com.asdrucorp.intellip.language.DocumentLink> opened = new ArrayList<>();
        presenter.setLinkObserver(opened::add);
        presenter.attach(view);
        var link = new com.asdrucorp.intellip.language.DocumentLink(9, 21, "my_pack:tick", "my_pack/function/tick.mcfunction");

        view.listener.onLinkActivated(link);

        assertThat(opened).containsExactly(link);
    }

    @Test
    void caretMovesAreForwarded() {
        List<String> positions = new ArrayList<>();
        presenter.setCaretObserver((line, column) -> positions.add(line + ":" + column));
        presenter.attach(view);
        view.listener.onCaretMoved(3, 7);
        assertThat(positions).containsExactly("3:7");
    }

    @Test
    void switchingFilesSavesTheModifiedOneFirst(@TempDir Path dir) throws IOException {
        Path first = Files.writeString(dir.resolve("first.mcfunction"), "say one");
        Path second = Files.writeString(dir.resolve("second.mcfunction"), "say two");
        presenter.attach(view);

        presenter.openFile(first);
        view.listener.onTextChanged("say edited");
        presenter.openFile(second);

        assertThat(first).hasContent("say edited");
        assertThat(view.text).isEqualTo("say two");
        assertThat(presenter.currentFile()).contains(second);
    }

    @Test
    void unmodifiedFilesAreNotRewritten(@TempDir Path dir) throws IOException {
        Path first = Files.writeString(dir.resolve("first.mcfunction"), "say one");
        Path second = Files.writeString(dir.resolve("second.mcfunction"), "say two");
        presenter.attach(view);
        presenter.openFile(first);
        Files.writeString(first, "changed elsewhere");

        presenter.openFile(second);

        assertThat(first).hasContent("changed elsewhere");
    }

    @Test
    void binaryFilesAreRefusedAndTheOpenFileStays(@TempDir Path dir) throws IOException {
        Path text = Files.writeString(dir.resolve("a.mcfunction"), "say one");
        Path binary = Files.write(dir.resolve("icon.png"), new byte[]{(byte) 0x89, 'P', 'N', 'G', 0, 0});
        presenter.attach(view);
        presenter.openFile(text);

        assertThatThrownBy(() -> presenter.openFile(binary)).hasMessageContaining("binary");
        assertThat(presenter.currentFile()).contains(text);
    }

    @Test
    void followsMovesOfTheOpenFileAndItsFolders(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(Files.createDirectories(dir.resolve("old")).resolve("a.mcfunction"), "say one");
        presenter.attach(view);
        presenter.openFile(file);

        assertThat(presenter.fileMoved(dir.resolve("old"), dir.resolve("new"))).isTrue();
        assertThat(presenter.currentFile()).contains(dir.resolve("new/a.mcfunction"));
        assertThat(presenter.fileMoved(dir.resolve("other"), dir.resolve("x"))).isFalse();
    }

    @Test
    void aDeletedFileIsNotRecreatedWhenSwitching(@TempDir Path dir) throws IOException {
        Path first = Files.writeString(dir.resolve("first.mcfunction"), "say one");
        Path second = Files.writeString(dir.resolve("second.mcfunction"), "say two");
        presenter.attach(view);
        presenter.openFile(first);
        view.listener.onTextChanged("say edited");
        Files.delete(first);

        assertThat(presenter.fileDeleted(first)).isTrue();
        presenter.openFile(second);

        assertThat(first).doesNotExist();
    }

    @Test
    void jsonFilesGetJsonSupportNotCommands(@TempDir Path dir) throws IOException {
        Path data = Files.createDirectories(dir.resolve("data/demo/loot_table"));
        Path json = Files.writeString(data.resolve("chest.json"), "{\"pools\": [],}");
        presenter.attach(view);

        presenter.openFile(json);

        assertThat(view.languageSupport).isInstanceOf(com.asdrucorp.intellip.language.json.JsonLanguageSupport.class);
        assertThat(view.diagnostics).singleElement()
                .satisfies(d -> assertThat(d.message()).contains("Trailing comma"));
    }

    @Test
    void renamingTheOpenFileCanChangeItsLanguage(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("notes.txt"), "not a command");
        presenter.attach(view);
        presenter.openFile(file);
        assertThat(view.diagnostics).isEmpty();

        presenter.fileMoved(file, dir.resolve("notes.mcfunction"));

        assertThat(view.languageSupport).isSameAs(fallback);
        assertThat(view.diagnostics).singleElement()
                .satisfies(d -> assertThat(d.message()).contains("Unknown command"));
    }

    @Test
    void resourcePackFilesReachTheLanguageAndSurviveDataPackChanges(@TempDir Path dir) throws IOException {
        Path items = Files.createDirectories(dir.resolve("resourcepack/assets/demo/items"));
        String text = "{\"model\": {\"type\": \"minecraft:model\", \"model\": \"demo:item/wand\"}}";
        Path json = Files.writeString(items.resolve("wand.json"), text);
        presenter.attach(view);
        presenter.openFile(json);

        presenter.setResourcePackFiles(List.of("demo/models/item/wand.json"));
        presenter.setDataPackFiles(List.of("demo/function/tick.mcfunction"));

        assertThat(view.languageSupport.linkAt(text, text.indexOf("item/wand")))
                .map(com.asdrucorp.intellip.language.DocumentLink::path).contains("demo/models/item/wand.json");
    }
}
