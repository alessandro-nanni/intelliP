package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.TokenKind;
import com.asdrucorp.intellip.language.TokenSink;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * A namespaced id ({@code minecraft:stone}, {@code #minecraft:logs}, {@code my_pack:tick}), optionally
 * followed by {@code [states/components]} and/or {@code {nbt}}. Covers {@code resource_location},
 * {@code resource*}, {@code function}, {@code dimension}, {@code item_stack}, {@code block_state},
 * {@code item_predicate}, {@code block_predicate}, {@code particle} …
 */
public final class ResourceArgument extends TextArgument {

    private final boolean allowTag;
    private final boolean allowWildcard;
    private final boolean allowStates;
    private final boolean allowNbt;
    private final Collection<String> candidates;

    private ResourceArgument(boolean allowTag, boolean allowWildcard, boolean allowStates, boolean allowNbt,
                             Collection<String> candidates) {
        this.allowTag = allowTag;
        this.allowWildcard = allowWildcard;
        this.allowStates = allowStates;
        this.allowNbt = allowNbt;
        this.candidates = candidates;
    }

    /** A plain id, e.g. {@code minecraft:resource} or {@code minecraft:dimension}. */
    public static ResourceArgument id(boolean allowTag, Collection<String> candidates) {
        return new ResourceArgument(allowTag, false, false, false, candidates);
    }

    /** An id with optional {@code [...]} and {@code {...}}, e.g. {@code item_stack}, {@code block_state}. */
    public static ResourceArgument withData(boolean allowTag, boolean allowWildcard, boolean allowStates,
                                            boolean allowNbt, Collection<String> candidates) {
        return new ResourceArgument(allowTag, allowWildcard, allowStates, allowNbt, candidates);
    }

    @Override
    public TokenKind kind() {
        return TokenKind.RESOURCE_LOCATION;
    }

    @Override
    protected void read(StringReader reader) throws CommandSyntaxException {
        if (!reader.canRead()) {
            throw Readers.error(reader, "Expected a resource location");
        }
        if (allowWildcard && reader.peek() == '*') {
            reader.skip();
        } else {
            readId(reader);
        }
        if (allowStates && reader.canRead() && reader.peek() == '[') {
            skipGroup(reader);
        }
        if (allowNbt && reader.canRead() && reader.peek() == '{') {
            skipGroup(reader);
        }
    }

    private void readId(StringReader reader) throws CommandSyntaxException {
        int start = reader.getCursor();
        if (allowTag && reader.peek() == '#') {
            reader.skip();
        }
        int idStart = reader.getCursor();
        while (reader.canRead() && Readers.isResourceChar(reader.peek())) {
            reader.skip();
        }
        String id = reader.getString().substring(idStart, reader.getCursor());
        if (id.isEmpty()) {
            reader.setCursor(start);
            throw Readers.error(reader, reader.canRead() && reader.peek() == '#'
                    ? "Tags are not allowed here"
                    : "Expected a resource location");
        }
        int colon = id.indexOf(':');
        if (id.indexOf(':', colon + 1) >= 0 || (colon >= 0 && id.substring(0, colon).indexOf('/') >= 0)) {
            reader.setCursor(start);
            throw Readers.error(reader, "Invalid resource location: " + id);
        }
    }

    private static void skipGroup(StringReader reader) throws CommandSyntaxException {
        int end = Readers.findGroupEnd(reader.getString(), reader.getCursor(), reader.getTotalLength());
        if (end < 0) {
            throw Readers.error(reader, "Unclosed '" + reader.peek() + "'");
        }
        reader.setCursor(end);
    }

    @Override
    public void highlight(String line, int start, int end, TokenSink sink) {
        int i = start;
        while (i < end && line.charAt(i) != '[' && line.charAt(i) != '{') {
            i++;
        }
        sink.token(start, i, TokenKind.RESOURCE_LOCATION);
        if (i < end && line.charAt(i) == '[') {
            int groupEnd = Readers.findGroupEnd(line, i, end);
            int stop = groupEnd < 0 ? end : groupEnd;
            StructureLexer.lexOptions(line, i, stop, sink);
            i = stop;
        }
        if (i < end && line.charAt(i) == '{') {
            StructureLexer.lexSnbt(line, i, end, sink, false);
        }
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        String typed = builder.getRemaining();
        if (typed.indexOf('[') >= 0 || typed.indexOf('{') >= 0) {
            return builder.buildFuture();
        }
        return Readers.suggest(candidates, builder);
    }

    @Override
    public Collection<String> getExamples() {
        return List.of("minecraft:stone", "foo:bar");
    }
}
