package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.DataResources;
import com.asdrucorp.intellip.language.ParseSource;
import com.asdrucorp.intellip.language.TokenKind;
import com.asdrucorp.intellip.language.TokenSink;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * A namespaced id ({@code minecraft:stone}, {@code #minecraft:logs}, {@code my_pack:tick}), optionally
 * followed by {@code [states/components]} and/or {@code {nbt}}. Covers {@code resource_location},
 * {@code resource*}, {@code function}, {@code dimension}, {@code item_stack}, {@code block_state},
 * {@code item_predicate}, {@code block_predicate}, {@code particle} …
 *
 * <p>Suggestions are the fixed candidates (static registry entries from {@code registries.json}) plus, when the
 * argument names a data pack resource kind ({@link com.asdrucorp.intellip.language.DataPackLayout}), the elements
 * and tags of that kind in the {@link DataResources} of the {@link ParseSource}: the vanilla data pack and the
 * project's packs.
 */
public final class ResourceArgument extends TextArgument {

    private final boolean allowTag;
    private final boolean allowWildcard;
    private final boolean allowStates;
    private final boolean allowNbt;
    private final Collection<String> candidates;
    private final String resourceKind;
    /** Also takes the value itself instead of an id: {@code {…}}, {@code […]} or a quoted string. */
    private final boolean inline;
    /** Words that are not ids ({@code container.*}): any token is read, words highlight as identifiers. */
    private final Set<String> words;

    private ResourceArgument(boolean allowTag, boolean allowWildcard, boolean allowStates, boolean allowNbt,
                             Collection<String> candidates, String resourceKind, boolean inline, Set<String> words) {
        this.allowTag = allowTag;
        this.allowWildcard = allowWildcard;
        this.allowStates = allowStates;
        this.allowNbt = allowNbt;
        this.candidates = candidates;
        this.resourceKind = resourceKind;
        this.inline = inline;
        this.words = words;
    }

    /** A plain id, e.g. {@code minecraft:resource} or {@code minecraft:dimension}. */
    public static ResourceArgument id(boolean allowTag, Collection<String> candidates) {
        return id(allowTag, candidates, null);
    }

    /**
     * A plain id that also suggests the data pack resources of {@code resourceKind} ({@code function},
     * {@code minecraft:advancement} …; null for none).
     */
    public static ResourceArgument id(boolean allowTag, Collection<String> candidates, String resourceKind) {
        return new ResourceArgument(allowTag, false, false, false, candidates, resourceKind, false, null);
    }

    /**
     * An id of {@code resourceKind} or the value itself, written inline: the game's {@code ResourceOrIdArgument}
     * ({@code loot_table}, {@code loot_predicate}, {@code feature} …) reads {@code my_pack:table} as well as
     * {@code {pools: […]}}.
     */
    public static ResourceArgument idOrInline(Collection<String> candidates, String resourceKind) {
        return new ResourceArgument(false, false, false, false, candidates, resourceKind, true, null);
    }

    /**
     * A parser the IDE knows only from the game's code: any token is accepted (never a false error), {@code words}
     * and the ids of {@code resourceKind} (null for none) are suggested, and values may be written inline.
     */
    public static ResourceArgument lenient(Collection<String> words, Collection<String> candidates, String resourceKind) {
        Set<String> all = new LinkedHashSet<>(words);
        all.addAll(candidates);
        return new ResourceArgument(resourceKind != null, false, false, false, List.copyOf(all), resourceKind, true,
                Set.copyOf(words));
    }

    /** An id with optional {@code [...]} and {@code {...}}, e.g. {@code item_stack}, {@code block_state}. */
    public static ResourceArgument withData(boolean allowTag, boolean allowWildcard, boolean allowStates,
                                            boolean allowNbt, Collection<String> candidates) {
        return withData(allowTag, allowWildcard, allowStates, allowNbt, candidates, null);
    }

    /** Like {@link #withData(boolean, boolean, boolean, boolean, Collection)}, with tags of {@code resourceKind}. */
    public static ResourceArgument withData(boolean allowTag, boolean allowWildcard, boolean allowStates,
                                            boolean allowNbt, Collection<String> candidates, String resourceKind) {
        return new ResourceArgument(allowTag, allowWildcard, allowStates, allowNbt, candidates, resourceKind, false, null);
    }

    /** The data pack resource kind this argument refers to, or null. */
    public String resourceKind() {
        return resourceKind;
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
        if (words != null || (inline && isInlineStart(reader.peek()))) {
            Readers.readBalancedToken(reader);
            return;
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

    private static boolean isInlineStart(char c) {
        return c == '{' || c == '[' || c == '"' || c == '\'';
    }

    @Override
    public void highlight(String line, int start, int end, TokenSink sink) {
        if (start < end && inline && isInlineStart(line.charAt(start))) {
            StructureLexer.lexSnbt(line, start, end, sink, false);
            return;
        }
        if (words != null && words.contains(line.substring(start, end))) {
            sink.token(start, end, TokenKind.IDENTIFIER);
            return;
        }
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
        return Readers.suggest(suggestionCandidates(context.getSource()), builder);
    }

    private Collection<String> suggestionCandidates(Object source) {
        if (resourceKind == null || !(source instanceof ParseSource parseSource)) {
            return candidates;
        }
        DataResources resources = parseSource.resources();
        Set<String> all = new LinkedHashSet<>(candidates);
        all.addAll(resources.elements(resourceKind));
        if (allowTag) {
            for (String tag : resources.tags(resourceKind)) {
                all.add("#" + tag);
            }
        }
        return all;
    }

    @Override
    public Collection<String> getExamples() {
        return List.of("minecraft:stone", "foo:bar");
    }
}
