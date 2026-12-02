package com.asdrucorp.intellip.language.argument;

import java.util.List;

/**
 * What the game's own code says about one argument parser, read from the server jar
 * ({@link com.asdrucorp.intellip.language.bytecode.GameArguments}): the registry it reads ids of and the words it
 * suggests. {@code commands.json} only names the parser; this fills in what the parser accepts.
 *
 * @param parser   the parser id, e.g. {@code minecraft:slot_source}
 * @param registry the registry the parser's ids come from ({@code minecraft:slot_source}), or null
 * @param values   the words the game suggests ({@code container.0}, {@code weapon.mainhand} …), possibly empty
 */
public record GameArgumentInfo(String parser, String registry, List<String> values) {

    public GameArgumentInfo {
        values = List.copyOf(values);
    }
}
