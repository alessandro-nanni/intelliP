package com.asdrucorp.intellip.language.argument;

import com.asdrucorp.intellip.language.TokenKind;
import com.asdrucorp.intellip.language.TokenSink;
import com.asdrucorp.intellip.language.component.ComponentChecker;
import com.asdrucorp.intellip.language.snbt.SnbtDocument;
import com.asdrucorp.intellip.language.snbt.SnbtNode;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * SNBT-like values: {@code nbt_compound_tag}, {@code nbt_tag}, {@code nbt_path}, {@code component},
 * {@code style}. Parsed with {@link SnbtDocument}, so syntax errors are reported where they are; paths
 * ({@code nbt_path}) only get balanced brackets. A {@code component} or {@code style} is also checked against the game's text
 * component codec ({@link ComponentChecker}): what the game would reject is an error, what it silently ignores (an unknown
 * key) a {@linkplain #warnings warning}. Other values are not checked yet.
 */
public final class SnbtArgument extends TextArgument {

    /** What the value is: plain SNBT, a text component or a text style. */
    public enum Role {
        NBT, COMPONENT, STYLE
    }

    private final boolean requireCompound;
    private final boolean pathMode;
    private final Role role;
    private final ComponentChecker checker;

    public SnbtArgument(boolean requireCompound, boolean pathMode) {
        this(requireCompound, pathMode, Role.NBT, null);
    }

    /** @param checker what components are checked against; null or empty: not checked */
    public SnbtArgument(boolean requireCompound, boolean pathMode, Role role, ComponentChecker checker) {
        this.requireCompound = requireCompound;
        this.pathMode = pathMode;
        this.role = role;
        this.checker = checker == null || checker.isEmpty() ? null : checker;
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
        int start = reader.getCursor();
        Readers.readBalancedToken(reader);
        if (pathMode) {
            return;
        }
        String s = reader.getString();
        SnbtDocument document = SnbtDocument.parse(s, start, reader.getCursor());
        SnbtDocument.Problem problem = document.firstProblem();
        if (problem != null) {
            throw new TokenSpanException(problem.message(), s, problem.start(), problem.end());
        }
        ComponentChecker.Problem wrong = checks(document.root()).stream().filter(ComponentChecker.Problem::error)
                .min(java.util.Comparator.comparingInt(ComponentChecker.Problem::start)).orElse(null);
        if (wrong != null) {
            throw new TokenSpanException(wrong.message(), s, wrong.start(), wrong.end());
        }
    }

    private List<ComponentChecker.Problem> checks(SnbtNode root) {
        if (checker == null || pathMode || root == null) {
            return List.of();
        }
        return switch (role) {
            case COMPONENT -> checker.component(root);
            case STYLE -> checker.style(root);
            case NBT -> List.of();
        };
    }

    /**
     * What is only worth a warning in {@code line[start, end)}, the text this argument parsed: things the game accepts
     * but ignores, such as a misspelled key of a text component. Offsets are those of {@code line}.
     */
    public List<ComponentChecker.Problem> warnings(String line, int start, int end) {
        if (checker == null || pathMode) {
            return List.of();
        }
        SnbtDocument document = SnbtDocument.parse(line, start, end);
        if (document.firstProblem() != null) {
            return List.of();
        }
        return checks(document.root()).stream().filter(problem -> !problem.error()).toList();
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
