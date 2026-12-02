package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.ParseSource;
import com.asdrucorp.intellip.language.TokenKind;
import com.asdrucorp.intellip.language.TokenSink;
import com.asdrucorp.intellip.language.symbol.ProjectSymbols;
import com.asdrucorp.intellip.language.symbol.SymbolKind;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * {@code minecraft:entity}, {@code minecraft:score_holder} and {@code minecraft:game_profile}: a
 * selector ({@code @e[type=zombie,limit=1]}), a player name or UUID, or {@code *} for score holders.
 */
public final class EntityArgument extends TextArgument {

    static final List<String> SELECTORS = List.of("@a", "@e", "@n", "@p", "@r", "@s");
    static final List<String> OPTIONS = List.of(
            "advancements=", "distance=", "dx=", "dy=", "dz=", "gamemode=", "level=", "limit=", "name=",
            "nbt=", "predicate=", "scores=", "sort=", "tag=", "team=", "type=", "x=", "x_rotation=", "y=",
            "y_rotation=", "z=");
    private static final List<String> SORTS = List.of("arbitrary", "furthest", "nearest", "random");
    private static final List<String> GAMEMODES = List.of("adventure", "creative", "spectator", "survival");

    private final boolean allowWildcard;
    private final Collection<String> entityTypes;

    public EntityArgument(boolean allowWildcard, Collection<String> entityTypes) {
        this.allowWildcard = allowWildcard;
        this.entityTypes = entityTypes;
    }

    @Override
    public TokenKind kind() {
        return TokenKind.SELECTOR;
    }

    @Override
    protected void read(StringReader reader) throws CommandSyntaxException {
        if (!reader.canRead()) {
            throw Readers.error(reader, "Expected an entity");
        }
        if (reader.peek() == '@') {
            reader.skip();
            if (!reader.canRead() || "aenprs".indexOf(reader.peek()) < 0) {
                throw Readers.error(reader, "Unknown selector type, expected one of @a @e @n @p @r @s");
            }
            reader.skip();
            if (reader.canRead() && reader.peek() == '[') {
                int end = Readers.findGroupEnd(reader.getString(), reader.getCursor(), reader.getTotalLength());
                if (end < 0) {
                    throw Readers.error(reader, "Expected ']' to close selector options");
                }
                reader.setCursor(end);
            }
        } else if (allowWildcard && reader.peek() == '*') {
            reader.skip();
        } else {
            Readers.readWord(reader, "a player name, UUID or selector");
        }
    }

    @Override
    public void highlight(String line, int start, int end, TokenSink sink) {
        highlightSelector(line, start, end, sink);
    }

    /** Also used by the fallback lexer and by message arguments. */
    public static void highlightSelector(String line, int start, int end, TokenSink sink) {
        if (line.charAt(start) == '@' && end - start >= 2) {
            sink.token(start, start + 2, TokenKind.SELECTOR);
            if (start + 2 < end && line.charAt(start + 2) == '[') {
                StructureLexer.lexOptions(line, start + 2, end, sink);
            }
        } else {
            sink.token(start, end, TokenKind.SELECTOR);
        }
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        String typed = builder.getRemaining();
        if (typed.length() >= 3 && typed.charAt(0) == '@' && typed.charAt(2) == '[') {
            if (Readers.findGroupEnd(typed, 2, typed.length()) >= 0) {
                return builder.buildFuture();
            }
            ProjectSymbols symbols = context.getSource() instanceof ParseSource source ? source.symbols() : ProjectSymbols.EMPTY;
            return suggestOption(builder, typed, symbols);
        }
        List<String> candidates = new ArrayList<>(SELECTORS);
        if (allowWildcard) {
            candidates.add("*");
        }
        return Readers.suggest(candidates, builder);
    }

    /**
     * Suggests an option key, or a value for {@code type=}, {@code sort=}, {@code gamemode=}, {@code tag=} (the project's
     * tags) and the objectives inside {@code scores={…}}.
     */
    private CompletableFuture<Suggestions> suggestOption(SuggestionsBuilder builder, String typed, ProjectSymbols symbols) {
        int scores = openScores(typed);
        if (scores >= 0) {
            int scoreSeparator = Math.max(typed.lastIndexOf('{'), typed.lastIndexOf(','));
            String score = typed.substring(scoreSeparator + 1);
            if (score.indexOf('=') >= 0) {
                return builder.buildFuture();
            }
            SuggestionsBuilder names = builder.createOffset(builder.getStart() + scoreSeparator + 1 + leadingSpaces(score));
            return Readers.suggest(symbols.names(SymbolKind.OBJECTIVE), names);
        }
        int separator = Math.max(typed.lastIndexOf('['), typed.lastIndexOf(','));
        String segment = typed.substring(separator + 1);
        int eq = segment.indexOf('=');
        if (eq < 0) {
            SuggestionsBuilder keys = builder.createOffset(builder.getStart() + separator + 1 + leadingSpaces(segment));
            return Readers.suggest(OPTIONS, keys);
        }
        String key = segment.substring(0, eq).trim();
        int valueStart = separator + 1 + eq + 1;
        if (valueStart < typed.length() && typed.charAt(valueStart) == '!') {
            valueStart++;
        }
        SuggestionsBuilder values = builder.createOffset(builder.getStart() + valueStart);
        return switch (key) {
            case "type" -> Readers.suggest(entityTypes, values);
            case "sort" -> Readers.suggest(SORTS, values);
            case "gamemode" -> Readers.suggest(GAMEMODES, values);
            case "tag" -> Readers.suggest(symbols.names(SymbolKind.TAG), values);
            default -> values.buildFuture();
        };
    }

    /** Where the objectives of an unclosed {@code scores={} at the end of {@code typed} start, or -1. */
    private static int openScores(String typed) {
        int scores = typed.lastIndexOf("scores");
        if (scores < 0) {
            return -1;
        }
        int i = scores + "scores".length();
        while (i < typed.length() && (Readers.isWhitespace(typed.charAt(i)) || typed.charAt(i) == '=')) {
            i++;
        }
        if (i >= typed.length() || typed.charAt(i) != '{' || typed.indexOf('}', i) >= 0) {
            return -1;
        }
        return i + 1;
    }

    private static int leadingSpaces(String s) {
        int i = 0;
        while (i < s.length() && Readers.isWhitespace(s.charAt(i))) {
            i++;
        }
        return i;
    }

    @Override
    public Collection<String> getExamples() {
        return List.of("Steve", "@e[type=zombie]", "@s");
    }
}
