package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.language.lang.TranslationTable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class TranslationPresenterTest {

    static final class FakeView implements TranslationView {
        Listener listener;
        boolean switchVisible;
        Mode mode;
        TranslationTable table;
        String openLanguage;
        String notice;
        boolean answer = true;
        final List<String> questions = new ArrayList<>();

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
        public void showTable(TranslationTable table, String language) {
            this.table = table;
            this.openLanguage = language;
        }

        @Override
        public void setNotice(String notice) {
            this.notice = notice;
        }

        @Override
        public boolean confirm(String title, String message, String confirmLabel) {
            questions.add(message);
            return answer;
        }

        @Override
        public void applyTheme(Theme theme) {
        }
    }

    /** Open editor tabs by file. */
    static final class FakeDocuments implements TranslationPresenter.Documents {
        final Map<Path, String> open = new HashMap<>();

        @Override
        public Optional<String> text(Path file) {
            return Optional.ofNullable(open.get(file));
        }

        @Override
        public boolean replaceText(Path file, String text) {
            if (!open.containsKey(file)) {
                return false;
            }
            open.put(file, text);
            return true;
        }
    }

    @TempDir
    Path dir;
    private Path lang;
    private Path english;
    private Path italian;
    private final FakeView view = new FakeView();
    private final FakeDocuments documents = new FakeDocuments();
    private final TranslationPresenter presenter = new TranslationPresenter();

    @BeforeEach
    void setUp() throws IOException {
        lang = Files.createDirectories(dir.resolve("resourcepack/assets/demo/lang"));
        english = Files.writeString(lang.resolve("en_us.json"), "{\n  \"item.wand\": \"Wand\",\n  \"item.ore\": \"Ore\"\n}\n");
        italian = Files.writeString(lang.resolve("it_it.json"), "{\n  \"item.wand\": \"Bacchetta\"\n}\n");
        presenter.attach(view, documents);
    }

    private void openTable(Path file) throws IOException {
        documents.open.put(file, Files.readString(file));
        presenter.documentOpened(file, documents.open.get(file));
        view.listener.onModeSelected(TranslationView.Mode.TABLE);
    }

    @Test
    void offersTheSwitchOnlyForLanguageFiles() throws IOException {
        Path function = Files.createDirectories(dir.resolve("datapack/data/demo/function")).resolve("tick.mcfunction");

        presenter.documentOpened(english, "{}");
        assertThat(view.switchVisible).isTrue();
        assertThat(view.mode).isEqualTo(TranslationView.Mode.RAW);
        assertThat(view.table).isNull();

        presenter.documentOpened(function, "say hi");
        assertThat(view.switchVisible).isFalse();
        assertThat(view.mode).isEqualTo(TranslationView.Mode.RAW);
    }

    @Test
    void tableModeShowsEveryLanguageOfTheFolderAndStaysAcrossFiles() throws IOException {
        openTable(italian);

        assertThat(view.mode).isEqualTo(TranslationView.Mode.TABLE);
        assertThat(view.openLanguage).isEqualTo("it_it");
        assertThat(view.table.languages()).containsExactly("en_us", "it_it");
        assertThat(view.table.keys()).containsExactly("item.wand", "item.ore");
        assertThat(view.table.isMissing("item.ore", "it_it")).isTrue();
        assertThat(view.notice).isNull();

        presenter.documentOpened(Path.of("other.mcfunction"), "");
        assertThat(view.mode).isEqualTo(TranslationView.Mode.RAW);
        presenter.documentOpened(english, Files.readString(english));
        assertThat(view.mode).isEqualTo(TranslationView.Mode.TABLE);
        assertThat(view.openLanguage).isEqualTo("en_us");
    }

    @Test
    void readsOpenTabsRatherThanTheDisk() throws IOException {
        openTable(english);

        documents.open.put(english, "{\"item.wand\": \"Wand\", \"item.new\": \"New\"}");
        presenter.textChanged(documents.open.get(english));

        assertThat(view.table.keys()).containsExactly("item.wand", "item.new");
    }

    @Test
    void ctrlClickOnAMissingCellAddsTheDefaultValueToTheFileOnDisk() throws IOException {
        openTable(english);

        view.listener.onMissingActivated("item.ore", "it_it");

        assertThat(view.questions).singleElement().satisfies(question -> assertThat(question)
                .contains("it_it has no translation for \"item.ore\"").contains("en_us value \"Ore\""));
        assertThat(Files.readString(italian))
                .isEqualTo("{\n  \"item.wand\": \"Bacchetta\",\n  \"item.ore\": \"Ore\"\n}\n");
        assertThat(view.table.isMissing("item.ore", "it_it")).isFalse();
    }

    @Test
    void declinedPromptChangesNothing() throws IOException {
        openTable(english);
        view.answer = false;

        view.listener.onMissingActivated("item.ore", "it_it");

        assertThat(Files.readString(italian)).isEqualTo("{\n  \"item.wand\": \"Bacchetta\"\n}\n");
    }

    @Test
    void editsGoThroughTheOpenTab() throws IOException {
        openTable(italian);

        view.listener.onValueEdited("item.wand", "it_it", "Bacchetta magica");

        assertThat(documents.open.get(italian)).isEqualTo("{\n  \"item.wand\": \"Bacchetta magica\"\n}\n");
        assertThat(Files.readString(italian)).isEqualTo("{\n  \"item.wand\": \"Bacchetta\"\n}\n");
        assertThat(view.table.value("item.wand", "it_it")).isEqualTo("Bacchetta magica");
    }

    @Test
    void anUnchangedValueWritesNothing() throws IOException {
        openTable(english);
        documents.open.remove(english);
        Files.writeString(english, "{\"item.wand\":\"Wand\",   \"item.ore\":\"Ore\"}");

        view.listener.onValueEdited("item.wand", "en_us", "Wand");

        assertThat(Files.readString(english)).isEqualTo("{\"item.wand\":\"Wand\",   \"item.ore\":\"Ore\"}");
    }

    @Test
    void aMissingDefaultFileIsCreatedFromAnotherLanguage() throws IOException {
        Files.delete(english);
        openTable(italian);

        assertThat(view.table.isMissing("item.wand", "en_us")).isTrue();
        view.listener.onMissingActivated("item.wand", "en_us");

        assertThat(view.questions).singleElement().satisfies(question -> assertThat(question).contains("it_it value"));
        assertThat(Files.readString(english)).isEqualTo("{\n  \"item.wand\": \"Bacchetta\"\n}\n");
    }

    @Test
    void filesWithJsonErrorsAreReportedAndNotEdited() throws IOException {
        String broken = "{\n  \"item.wand\": \"Bacchetta\",\n}\n";
        Files.writeString(italian, broken);
        openTable(english);

        assertThat(view.notice).contains("it_it.json has JSON errors");
        view.listener.onMissingActivated("item.ore", "it_it");

        assertThat(Files.readString(italian)).isEqualTo(broken);
        assertThat(view.notice).contains("fix them in the Raw view");
    }

    @Test
    void newFilesOnDiskReachAnOpenTable() throws IOException {
        openTable(english);

        Files.writeString(lang.resolve("fr_fr.json"), "{\"item.wand\": \"Baguette\"}");
        presenter.filesChanged();

        assertThat(view.table.languages()).containsExactly("en_us", "fr_fr", "it_it");
    }
}
