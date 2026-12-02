package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.asdrucorp.intellip.language.component.ComponentFixtures;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Text components in commands ({@code tellraw}, {@code scoreboard objectives add … <displayName>}). */
class TextComponentArgumentTest {

    private final LanguageSupport support = commands(true);

    private static McFunctionLanguageSupport commands(boolean withComponents) {
        RegistryData registries = RegistryData.fromReport(FallbackGrammar.read("/minecraft/fallback/registries.json"));
        ArgumentTypeFactory factory = withComponents
                ? new ArgumentTypeFactory(registries, Map.of(), BlockStates.EMPTY, ComponentFixtures.info())
                : new ArgumentTypeFactory(registries);
        CommandGrammar grammar = new CommandTreeLoader(factory)
                .load(FallbackGrammar.read("/minecraft/fallback/commands.json"), "test");
        return new McFunctionLanguageSupport(grammar, new DataResources(FallbackGrammar.layout(), DataPackContents.EMPTY));
    }

    private List<Diagnostic> diagnose(String text) {
        return support.diagnose(text);
    }

    @Test
    void aComponentWithNoContentIsAnErrorOnItsUnknownKey() {
        String line = "tellraw @a {\"tesdaxt\": adsa}";
        List<Diagnostic> problems = diagnose(line);

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().severity()).isEqualTo(Diagnostic.Severity.ERROR);
        assertThat(problems.getFirst().message()).contains("Unknown key 'tesdaxt'").contains("needs one of");
        assertThat(line.substring(problems.getFirst().start(), problems.getFirst().end())).isEqualTo("\"tesdaxt\"");
    }

    @Test
    void anObjectWithNoKeysLacksContentAsAWhole() {
        String line = "tellraw @a {}";
        List<Diagnostic> problems = diagnose(line);

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().message()).contains("Not a text component");
        assertThat(line.substring(problems.getFirst().start(), problems.getFirst().end())).isEqualTo("{}");
    }

    @Test
    void aMisspelledStyleKeyOnlyWarns() {
        String line = "tellraw @a {\"text\":\"hi\",\"colr\":\"red\"}";
        List<Diagnostic> problems = diagnose(line);

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().severity()).isEqualTo(Diagnostic.Severity.WARNING);
        assertThat(problems.getFirst().message()).contains("did you mean 'color'");
    }

    @Test
    void validComponentsGiveNothing() {
        for (String line : List.of(
                "tellraw @a \"hello\"",
                "tellraw @a {\"text\":\"hello\",\"color\":\"gold\",\"bold\":true}",
                "tellraw @a [\"\",{\"text\":\"a\"},{\"translate\":\"chat.type.text\",\"with\":[\"x\",\"y\"]}]",
                "tellraw @a {\"text\":\"go\",\"click_event\":{\"action\":\"run_command\",\"command\":\"/say hi\"},"
                        + "\"hover_event\":{\"action\":\"show_text\",\"value\":\"tip\"}}",
                "tellraw @a {\"score\":{\"name\":\"@s\",\"objective\":\"kills\"}}")) {
            assertThat(diagnose(line)).as(line).isEmpty();
        }
    }

    @Test
    void anUnknownEventActionIsAnErrorOnJustTheAction() {
        String line = "tellraw @a {\"text\":\"a\",\"click_event\":{\"action\":\"run_comand\",\"command\":\"x\"}}";
        List<Diagnostic> problems = diagnose(line);

        assertThat(problems).hasSize(1);
        assertThat(line.substring(problems.getFirst().start(), problems.getFirst().end())).isEqualTo("\"run_comand\"");
        assertThat(problems.getFirst().message()).contains("did you mean 'run_command'");
    }

    @Test
    void syntaxErrorsStillComeFromTheParser() {
        List<Diagnostic> problems = diagnose("tellraw @a {\"text\":}");

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().severity()).isEqualTo(Diagnostic.Severity.ERROR);
    }

    @Test
    void withoutTheGamesCodecsComponentsAreNotChecked() {
        assertThat(commands(false).diagnose("tellraw @a {\"tesdaxt\": adsa}")).isEmpty();
    }

    @Test
    void theDisplayNameOfAnObjectiveIsAComponentToo() {
        assertThat(diagnose("scoreboard objectives add kills dummy {\"text\":\"Kills\"}")).isEmpty();
        assertThat(diagnose("scoreboard objectives add kills dummy {\"nope\":1}")).anyMatch(
                d -> d.severity() == Diagnostic.Severity.ERROR);
    }
}
