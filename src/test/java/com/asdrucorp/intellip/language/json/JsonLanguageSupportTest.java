package com.asdrucorp.intellip.language.json;

import com.asdrucorp.intellip.language.CompletionItem;
import com.asdrucorp.intellip.language.CompletionResult;
import com.asdrucorp.intellip.language.Diagnostic;
import com.asdrucorp.intellip.language.DocumentLink;
import com.asdrucorp.intellip.language.SemanticToken;
import com.asdrucorp.intellip.language.TokenKind;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class JsonLanguageSupportTest {

    private static final String LOOT_TABLE = "C:/projects/demo/datapack/data/demo/loot_table/chest.json";
    private static final String RECIPE = "C:/projects/demo/datapack/data/demo/recipe/thing.json";
    private static final String ADVANCEMENT = "/home/me/demo/data/demo/advancement/first.json";

    /** Completion at the {@code |} in {@code text}. */
    private static CompletionResult complete(JsonLanguageSupport support, String text) {
        int caret = text.indexOf('|');
        return support.complete(text.replace("|", ""), caret);
    }

    private static List<String> labels(JsonLanguageSupport support, String text) {
        return complete(support, text).items().stream().map(CompletionItem::label).toList();
    }

    private static List<String> inserts(JsonLanguageSupport support, String text) {
        return complete(support, text).items().stream().map(CompletionItem::insertText).toList();
    }

    // ---- highlighting ----

    @Test
    void keysStringsNumbersAndKeywordsAreColoredLikeJetBrainsJson() {
        JsonLanguageSupport support = VanillaSample.json(LOOT_TABLE);
        String line = "  \"name\": \"minecraft:stone\", \"weight\": -1.5e3, \"x\": [true, null]";

        List<SemanticToken> tokens = support.highlightLine(line);

        assertThat(tokens).extracting(SemanticToken::kind).containsExactly(
                TokenKind.NBT_KEY, TokenKind.PUNCTUATION, TokenKind.STRING, TokenKind.PUNCTUATION,
                TokenKind.NBT_KEY, TokenKind.PUNCTUATION, TokenKind.NUMBER, TokenKind.PUNCTUATION,
                TokenKind.NBT_KEY, TokenKind.PUNCTUATION, TokenKind.PUNCTUATION, TokenKind.BOOLEAN,
                TokenKind.PUNCTUATION, TokenKind.BOOLEAN, TokenKind.PUNCTUATION);
        assertThat(tokens.get(2)).isEqualTo(new SemanticToken(10, 17, TokenKind.STRING));
    }

    @Test
    void jsonHasNoLineComments() {
        assertThat(VanillaSample.json(LOOT_TABLE).lineComment()).isNull();
    }

    // ---- diagnostics ----

    @Test
    void syntaxErrorsAreErrorsWithLines() {
        List<Diagnostic> diagnostics = VanillaSample.json(LOOT_TABLE).diagnose("{\n  \"type\": \"minecraft:chest\",\n}");

        assertThat(diagnostics).singleElement().satisfies(d -> {
            assertThat(d.message()).contains("Trailing comma");
            assertThat(d.line()).isEqualTo(1);
            assertThat(d.severity()).isEqualTo(Diagnostic.Severity.ERROR);
        });
    }

    @Test
    void commandsAreNotValidatedAsCommands() {
        List<Diagnostic> diagnostics = VanillaSample.json(LOOT_TABLE).diagnose("say hello");
        assertThat(diagnostics).isNotEmpty().noneMatch(d -> d.message().contains("command"));
    }

    @Test
    void duplicateKeysAreWarnings() {
        String text = "{\"type\": \"minecraft:chest\", \"type\": \"minecraft:block\"}";
        assertThat(VanillaSample.json(LOOT_TABLE).diagnose(text)).singleElement().satisfies(d -> {
            assertThat(d.message()).isEqualTo("Duplicate key 'type'");
            assertThat(d.severity()).isEqualTo(Diagnostic.Severity.WARNING);
            assertThat(d.start()).isEqualTo(text.lastIndexOf("\"type\""));
        });
    }

    @Test
    void unknownRegistryEntriesAreWarningsWithASuggestion() {
        String text = """
                {"type": "minecraft:chest", "pools": [{"rolls": 1, "entries": [
                  {"type": "minecraft:item", "name": "minecraft:diamnd"},
                  {"type": "minecraft:itme"},
                  {"type": "minecraft:item", "name": "stone"}]}]}""";

        List<Diagnostic> diagnostics = VanillaSample.json(LOOT_TABLE).diagnose(text);

        assertThat(diagnostics).extracting(Diagnostic::message).containsExactly(
                "Unknown item 'minecraft:diamnd', did you mean 'minecraft:diamond'?",
                "Unknown loot_pool_entry_type 'minecraft:itme', did you mean 'minecraft:item'?");
        assertThat(diagnostics.getFirst().start()).isEqualTo(text.indexOf("\"minecraft:diamnd\""));
    }

    @Test
    void dataPackReferencesAreNotWarnedAbout() {
        // Like functions in commands: a missing advancement may come from another pack.
        assertThat(VanillaSample.json(ADVANCEMENT).diagnose("{\"parent\": \"other:nope\"}")).isEmpty();
    }

    // ---- completion: keys ----

    @Test
    void keysOfTheObjectsTypeAreSuggestedWithoutThePresentOnes() {
        String text = """
                {"type": "minecraft:chest", "pools": [{"rolls": 1, "entries": [
                  {"type": "minecraft:item", "|"}]}]}""";

        assertThat(labels(VanillaSample.json(LOOT_TABLE), text)).containsExactly("functions", "name", "weight");
    }

    @Test
    void keyDetailsShowTypesAndRegistries() {
        String text = "{\"type\": \"minecraft:chest\", \"pools\": [{\"entries\": [{\"type\": \"minecraft:item\", \"n|\"}]}]}";

        assertThat(complete(VanillaSample.json(LOOT_TABLE), text).items()).singleElement().satisfies(item -> {
            assertThat(item.label()).isEqualTo("name");
            assertThat(item.detail()).isEqualTo("string · item");
            assertThat(item.kind()).isEqualTo(CompletionItem.Kind.LITERAL);
        });
    }

    @Test
    void keyInsertTextDependsOnTheQuotes() {
        JsonLanguageSupport support = VanillaSample.json(ADVANCEMENT);

        assertThat(inserts(support, "{\"par|\"}")).containsExactly("parent");
        assertThat(inserts(support, "{\"par|\n}")).containsExactly("parent\": ");
        assertThat(inserts(support, "{par|}")).containsExactly("\"parent\": ");
        assertThat(complete(support, "{\"par|\"}").replaceStart()).isEqualTo(2);
    }

    @Test
    void anEmptyObjectSuggestsTheRootKeys() {
        assertThat(labels(VanillaSample.json(ADVANCEMENT), "{\n  |\n}"))
                .containsExactly("criteria", "display", "parent", "requirements");
    }

    @Test
    void aTriggerTellsItsConditionsUnderAnyCriterionName() {
        JsonLanguageSupport support = VanillaSample.json(ADVANCEMENT);
        String text = "{\"criteria\": {\"my_name\": {\"trigger\": \"minecraft:inventory_changed\", \"|\"}}}";

        assertThat(labels(support, text)).containsExactly("conditions");
    }

    // ---- completion: values ----

    @Test
    void registryPositionsOfferTheWholeRegistry() {
        JsonLanguageSupport support = VanillaSample.json(LOOT_TABLE);
        String entry = "{\"type\": \"minecraft:chest\", \"pools\": [{\"entries\": [{\"type\": \"minecraft:item\", \"name\": \"%s\"}]}]}";

        assertThat(labels(support, entry.formatted("minecraft:dia|")))
                .containsExactly("minecraft:diamond", "minecraft:diamond_sword");
        assertThat(inserts(support, entry.formatted("sti|"))).containsExactly("minecraft:stick");
        assertThat(complete(support, entry.formatted("sti|")).items().getFirst().detail()).isEqualTo("item");
    }

    @Test
    void typeValuesOfferEveryTypeEvenOnesVanillaNeverWroteThere() {
        String text = "{\"type\": \"minecraft:chest\", \"pools\": [{\"entries\": [{\"type\": \"|\"}]}]}";

        assertThat(labels(VanillaSample.json(LOOT_TABLE), text)).containsExactly(
                "minecraft:alternatives", "minecraft:empty", "minecraft:item", "minecraft:tag");
        assertThat(labels(VanillaSample.json(RECIPE), "{\"type\": \"minecraft:sm|\"}"))
                .containsExactly("minecraft:smelting");
    }

    @Test
    void valuesAfterAColonAreQuoted() {
        String text = "{\"type\": \"minecraft:crafting_shaped\", \"result\": {\"id\": |}}";
        assertThat(inserts(VanillaSample.json(RECIPE), text)).contains("\"minecraft:diamond_sword\"");
    }

    @Test
    void unclosedStringsGetTheirClosingQuote() {
        assertThat(inserts(VanillaSample.json(RECIPE), "{\"type\": \"minecraft:smel|\n}"))
                .containsExactly("minecraft:smelting\"");
    }

    @Test
    void tagsAreOfferedWhereVanillaWritesTags() {
        String text = "{\"type\": \"minecraft:crafting_shapeless\", \"ingredients\": [\"#|\"]}";
        assertThat(labels(VanillaSample.json(RECIPE), text)).containsExactly("#minecraft:logs");
    }

    @Test
    void fixedStringsAndBooleansAreOffered() {
        assertThat(labels(VanillaSample.json(ADVANCEMENT), "{\"display\": {\"frame\": \"|\"}}"))
                .containsExactly("goal", "task");
        assertThat(inserts(VanillaSample.json(RECIPE), "{\"type\": \"minecraft:crafting_shaped\", \"show_notification\": |}"))
                .containsExactly("false", "true");
    }

    @Test
    void projectResourcesAreOfferedNextToVanillaOnes() {
        JsonLanguageSupport support = VanillaSample.json(ADVANCEMENT, "demo/advancement/first.json",
                "demo/advancement/second.json");

        assertThat(labels(support, "{\"parent\": \"|\"}")).containsExactly(
                "demo:first", "demo:second", "minecraft:story/mine", "minecraft:story/root");
    }

    @Test
    void anObjectsTypeFindsItsKeysEvenWhereVanillaHasNoSuchFile() {
        // Vanilla ships no item modifiers, but loot tables use the same functions.
        JsonLanguageSupport support = VanillaSample.json("C:/p/data/demo/item_modifier/count.json");

        assertThat(labels(support, "{\"function\": \"minecraft:set_count\", \"|\"}")).containsExactly("count");
    }

    @Test
    void numbersAndCommentsOfferNothing() {
        JsonLanguageSupport support = VanillaSample.json(LOOT_TABLE);
        assertThat(complete(support, "{\"pools\": [{\"rolls\": 1|}]}").items()).isEmpty();
        assertThat(complete(support, "|").items()).isEmpty();
        assertThat(complete(support, "{\"pools\": [{\"rolls\": 1,|}]}").items()).extracting(CompletionItem::label)
                .containsExactly("entries");
    }

    // ---- tags ----

    @Test
    void tagFilesOfferTheKindTheirFolderNames() {
        JsonLanguageSupport support = VanillaSample.json("C:/p/data/demo/tags/function/load.json",
                "demo/function/init.mcfunction", "demo/function/tick.mcfunction");

        assertThat(labels(support, "{\"|\"}")).containsExactly("replace", "values");
        assertThat(labels(support, "{\"values\": [\"|\"]}")).containsExactly(
                "#minecraft:tick", "demo:init", "demo:tick");
    }

    @Test
    void itemTagsOfferItemsAndItemTagsAndWarnAboutUnknownItems() {
        JsonLanguageSupport support = VanillaSample.json("C:/p/data/demo/tags/item/gems.json");

        assertThat(labels(support, "{\"values\": [\"minecraft:d|\"]}")).containsExactly("minecraft:diamond",
                "minecraft:diamond_sword");
        assertThat(support.diagnose("{\"values\": [\"minecraft:dimond\", \"#minecraft:logs\"]}"))
                .extracting(Diagnostic::message)
                .containsExactly("Unknown item 'minecraft:dimond', did you mean 'minecraft:diamond'?");
        // An optional entry may be from a mod that is not installed.
        assertThat(support.diagnose("{\"values\": [{\"id\": \"othermod:gem\", \"required\": false}]}")).isEmpty();
    }

    // ---- links ----

    @Test
    void referencesToProjectFilesAreLinks() {
        JsonLanguageSupport support = VanillaSample.json("C:/p/data/demo/tags/function/load.json",
                "demo/function/init.mcfunction");
        String text = "{\"values\": [\"demo:init\", \"minecraft:missing\"]}";

        Optional<DocumentLink> link = support.linkAt(text, text.indexOf("init"));

        assertThat(link).contains(new DocumentLink(text.indexOf("\"demo:init\""),
                text.indexOf("\"demo:init\"") + "\"demo:init\"".length(), "demo:init", "demo/function/init.mcfunction"));
        assertThat(support.linkAt(text, text.indexOf("missing"))).isEmpty();
        assertThat(support.linkAt(text, text.indexOf("values"))).isEmpty();
    }

    @Test
    void anAdvancementsParentLinksToTheProjectsAdvancement() {
        JsonLanguageSupport support = VanillaSample.json(ADVANCEMENT, "demo/advancement/root.json");
        String text = "{\"parent\": \"demo:root\"}";

        assertThat(support.linkAt(text, text.indexOf("root")))
                .map(DocumentLink::path).contains("demo/advancement/root.json");
    }

    // ---- files ----

    @Test
    void theFileKindComesFromItsPath() {
        assertThat(VanillaSample.json(LOOT_TABLE).file()).hasValueSatisfying(file -> {
            assertThat(file.kind().id()).isEqualTo("minecraft:loot_table");
            assertThat(file.id()).isEqualTo("demo:chest");
            assertThat(file.tag()).isFalse();
        });
        assertThat(VanillaSample.json("C:/somewhere/settings.json").file()).isEmpty();
    }

    @Test
    void closestFindsTyposOnly() {
        List<String> items = VanillaSample.REGISTRIES.entries("minecraft:item");
        assertThat(JsonLanguageSupport.closest("minecraft:ston", items)).contains("minecraft:stone");
        assertThat(JsonLanguageSupport.closest("minecraft:dia", items)).isEmpty();
        assertThat(JsonLanguageSupport.closest("minecraft:banana", items)).isEmpty();
    }
}
