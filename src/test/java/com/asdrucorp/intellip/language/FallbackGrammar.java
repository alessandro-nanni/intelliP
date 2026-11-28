package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.ArgumentTypeFactory;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Loads the bundled fallback grammar for tests (no network, ever). */
public final class FallbackGrammar {

    private FallbackGrammar() {
    }

    public static CommandGrammar grammar() {
        RegistryData registries = RegistryData.fromReport(read("/minecraft/fallback/registries.json"));
        return new CommandTreeLoader(new ArgumentTypeFactory(registries))
                .load(read("/minecraft/fallback/commands.json"), "fallback");
    }

    public static McFunctionLanguageSupport languageSupport() {
        return new McFunctionLanguageSupport(grammar());
    }

    static JsonObject read(String path) {
        try (InputStream in = FallbackGrammar.class.getResourceAsStream(path)) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
