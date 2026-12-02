package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.TokenKind;
import com.asdrucorp.intellip.language.TokenSink;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * SNBT-like values: {@code nbt_compound_tag}, {@code nbt_tag}, {@code nbt_path}, {@code component},
 * {@code style}. Brackets and quotes must balance; deeper validation is future work.
 */
public final class SnbtArgument extends TextArgument {

    private final boolean requireCompound;
    private final boolean pathMode;

    public SnbtArgument(boolean requireCompound, boolean pathMode) {
        this.requireCompound = requireCompound;
        this.pathMode = pathMode;
    }

    @Override
    public TokenKind kind() {
        return TokenKind.STRING;
    }

    @Override
    protected void read(StringReader reader) throws CommandSyntaxException {
        if (requireCompound && (!reader.canRead() || reader.peek() != '{')) {
            throw Readers.error(reader, "Expected '{'");
        }
        Readers.readBalancedToken(reader);
    }

    @Override
    public void highlight(String line, int start, int end, TokenSink sink) {
        StructureLexer.lexSnbt(line, start, end, sink, pathMode);
    }

    /**
     * A compound offers its opening brace, so the inline form shows next to the literals of the same node
     * ({@code function my_pack:macro {id: 1}} next to {@code with}).
     */
    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        if (requireCompound && builder.getRemaining().isEmpty()) {
            return Readers.suggest(List.of("{"), builder);
        }
        return Suggestions.empty();
    }
}
