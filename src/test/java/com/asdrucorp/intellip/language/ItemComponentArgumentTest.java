package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.asdrucorp.intellip.language.component.ComponentFixtures;
import com.asdrucorp.intellip.language.json.CodecType;
import com.asdrucorp.intellip.language.json.Shape;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** {@code give @s diamond[custom_name=…]}: item component names and text-valued components. */
class ItemComponentArgumentTest {

    private static final JsonObject REPORT = JsonParser.parseString("""
            {"minecraft:item": {"entries": {"minecraft:diamond": {}}},
             "minecraft:data_component_type": {"entries": {"minecraft:custom_name": {}, "minecraft:item_name": {},
               "minecraft:lore": {}, "minecraft:damage": {}, "minecraft:glider": {}}},
             "minecraft:data_component_predicate_type": {"entries": {"minecraft:enchantments": {}}}}
            """).getAsJsonObject();

    private final McFunctionLanguageSupport support = commands(true);

    private static McFunctionLanguageSupport commands(boolean withItems) {
        RegistryData registries = RegistryData.fromReport(REPORT);
        var info = ComponentFixtures.info();
        if (withItems) {
            info = info.withItems(Map.of("custom_name", CodecType.TEXT, "item_name", CodecType.TEXT,
                    "lore", new CodecType.ListOf(CodecType.TEXT), "damage", new CodecType.Plain(Shape.NUMBER, false)));
        }
        ArgumentTypeFactory factory = new ArgumentTypeFactory(registries, Map.of(), BlockStates.EMPTY, info);
        CommandGrammar grammar = new CommandTreeLoader(factory)
                .load(FallbackGrammar.read("/minecraft/fallback/commands.json"), "test");
        return new McFunctionLanguageSupport(grammar, new DataResources(FallbackGrammar.layout(), DataPackContents.EMPTY));
    }

    private static String line(String item) {
        return "give @s " + item;
    }

    @Test
    void anUnknownComponentWarnsWithAHint() {
        String line = line("diamond[custom_nme={text:\"x\"}]");
        List<Diagnostic> problems = support.diagnose(line);

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().severity()).isEqualTo(Diagnostic.Severity.WARNING);
        assertThat(problems.getFirst().message()).contains("Unknown item component 'custom_nme'")
                .contains("did you mean 'custom_name'");
        assertThat(line.substring(problems.getFirst().start(), problems.getFirst().end())).isEqualTo("custom_nme");
    }

    @Test
    void textValuesAreCheckedLikeComponents() {
        String line = line("diamond[custom_name={\"tesdaxt\":1}]");
        List<Diagnostic> problems = support.diagnose(line);

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().severity()).isEqualTo(Diagnostic.Severity.WARNING);
        assertThat(problems.getFirst().message()).contains("Unknown key 'tesdaxt'");
    }

    @Test
    void loreChecksEveryLine() {
        List<Diagnostic> problems = support.diagnose(line("diamond[lore=[{text:\"a\"},{colr:\"red\",text:\"b\"}]]"));

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().message()).contains("did you mean 'color'");
    }

    @Test
    void validItemsGiveNothing() {
        for (String item : List.of(
                "diamond",
                "diamond[custom_name={text:\"Sword\",color:\"gold\"}]",
                "diamond[custom_name=\"plain, with comma\",damage=3]",
                "diamond[!lore,item_name='{\"text\":\"x\"}']",
                "diamond[minecraft:glider={}]",
                "diamond[mod:thing=1]",
                "diamond[lore=[\"a\",{text:\"b\"}],damage=1]")) {
            assertThat(support.diagnose(line(item))).as(item).isEmpty();
        }
    }

    @Test
    void anEntryAfterANestedCommaIsStillFound() {
        List<Diagnostic> problems = support.diagnose(line("diamond[custom_name={text:\"a\",bold:true},dmage=1]"));

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().message()).contains("did you mean 'damage'");
    }

    @Test
    void withoutTheGamesComponentsNothingIsChecked() {
        McFunctionLanguageSupport bare = new McFunctionLanguageSupport(
                new CommandTreeLoader(new ArgumentTypeFactory(RegistryData.fromReport(FallbackGrammar.read("/minecraft/fallback/registries.json"))))
                        .load(FallbackGrammar.read("/minecraft/fallback/commands.json"), "test"),
                new DataResources(FallbackGrammar.layout(), DataPackContents.EMPTY));

        assertThat(bare.diagnose(line("diamond[whatever=1]"))).isEmpty();
    }

    @Test
    void namesCompleteInsideTheBrackets() {
        List<String> items = suggestions(line("diamond[cus"));

        assertThat(items).containsExactly("custom_name=");
        assertThat(suggestions(line("diamond[damage=1,"))).contains("custom_name=").doesNotContain("damage=");
        assertThat(suggestions(line("diamond[custom_name={text:\"a,b"))).isEmpty();
    }

    private List<String> suggestions(String text) {
        return support.complete(text, text.length()).items().stream().map(CompletionItem::label).toList();
    }
}
