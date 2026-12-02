package com.asdrucorp.intellip.language;

import com.asdrucorp.intellip.language.argument.HighlightingArgumentType;
import com.asdrucorp.intellip.language.argument.Readers;
import com.asdrucorp.intellip.language.argument.ArgumentContext;
import com.asdrucorp.intellip.language.argument.ResourceArgument;
import com.asdrucorp.intellip.language.argument.SnbtArgument;
import com.asdrucorp.intellip.language.argument.TokenSpanException;
import com.asdrucorp.intellip.language.json.JsonLanguageSupport;
import com.asdrucorp.intellip.language.json.JsonResources;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ImmutableStringReader;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.context.SuggestionContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * {@link LanguageSupport} for {@code .mcfunction} files, backed by a Brigadier tree loaded from the game's
 * {@code commands.json}. Lines are trimmed before parsing, like the game does.
 *
 * <p>It is also the root of its Minecraft version's languages: {@link #forFile} hands out the JSON support (with the
 * version's registries and learned {@link com.asdrucorp.intellip.language.json.JsonSchema}) and plain text support for
 * the other files of a project.
 */
public final class McFunctionLanguageSupport implements LanguageSupport {

    private static final int CACHE_SIZE = 2048;
    private static final LineAnalysis EMPTY = new LineAnalysis(List.of(), null, List.of(), List.of());

    private final CommandGrammar grammar;
    private final CommandDispatcher<ParseSource> dispatcher;
    /** The version's own resources (its layout and vanilla data pack). */
    private final DataResources builtIn;
    /** The project's data packs alone: links only point at files the IDE can open. */
    private final DataPackContents project;
    /** {@link #builtIn} plus {@link #project}: what completion suggests from. */
    private final ParseSource completionSource;
    /** Registries and learned schemas for the version's JSON files. */
    private final JsonResources json;
    /** The project's resource pack files, relative to {@code assets/}: JSON files link to and suggest them. */
    private final DataPackContents assets;
    /** Shared by every {@link #withDataPackFiles} copy: line analysis does not depend on the resources. */
    private final Map<String, LineAnalysis> cache;

    public McFunctionLanguageSupport(CommandGrammar grammar) {
        this(grammar, DataResources.EMPTY);
    }

    public McFunctionLanguageSupport(CommandGrammar grammar, DataResources builtIn) {
        this(grammar, builtIn, JsonResources.EMPTY);
    }

    public McFunctionLanguageSupport(CommandGrammar grammar, DataResources builtIn, JsonResources json) {
        this(grammar, builtIn, json, DataPackContents.EMPTY, DataPackContents.EMPTY, Collections.synchronizedMap(
                new LinkedHashMap<>(256, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<String, LineAnalysis> eldest) {
                        return size() > CACHE_SIZE;
                    }
                }));
    }

    private McFunctionLanguageSupport(CommandGrammar grammar, DataResources builtIn, JsonResources json,
                                      DataPackContents project, DataPackContents assets,
                                      Map<String, LineAnalysis> cache) {
        this.grammar = grammar;
        this.dispatcher = grammar.dispatcher();
        this.builtIn = builtIn;
        this.json = json;
        this.project = project;
        this.assets = assets;
        this.completionSource = new ParseSource(builtIn.plus(project));
        this.cache = cache;
    }

    @Override
    public McFunctionLanguageSupport withDataPackFiles(Collection<String> dataPackFiles) {
        if (dataPackFiles.isEmpty() && project.isEmpty()) {
            return this;
        }
        return new McFunctionLanguageSupport(grammar, builtIn, json, DataPackContents.of(dataPackFiles), assets, cache);
    }

    @Override
    public McFunctionLanguageSupport withResourcePackFiles(Collection<String> assetFiles) {
        if (assetFiles.isEmpty() && assets.isEmpty()) {
            return this;
        }
        return new McFunctionLanguageSupport(grammar, builtIn, json, project, DataPackContents.of(assetFiles), cache);
    }

    @Override
    public LanguageSupport forFile(String path) {
        if (path == null) {
            return this;
        }
        String normalized = path.replace('\\', '/');
        String name = normalized.substring(normalized.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        if (name.endsWith(".mcfunction")) {
            return this;
        }
        if (name.endsWith(".json") || name.endsWith(".mcmeta")) {
            DataPackLayout layout = builtIn.layout();
            DataPackLayout.ResourceFile file = name.endsWith(".json")
                    ? layout.dataPath(normalized).flatMap(layout::locate).orElse(null) : null;
            return new JsonLanguageSupport(this, path, json, completionSource.resources(), project, assets, file);
        }
        return new PlainTextLanguageSupport(this, path);
    }

    @Override
    public DataPackLayout dataPackLayout() {
        return builtIn.layout();
    }

    /** The resources completion suggests from. */
    public DataResources resources() {
        return completionSource.resources();
    }

    /**
     * Tokens, the first problem, the resource references and the warnings of one line (what the game accepts but
     * ignores). Offsets are line-relative.
     */
    record LineAnalysis(List<SemanticToken> tokens, Problem problem, List<Reference> references,
                        List<Problem> warnings) {
    }

    /** A parsed argument that names a data pack resource of {@code kind}: the id, with its {@code #} if a tag. */
    record Reference(int start, int end, String kind) {
    }

    record Problem(int start, int end, String message) {
    }

    @Override
    public String description() {
        return grammar.description();
    }

    @Override
    public String lineComment() {
        return "#";
    }

    @Override
    public List<SemanticToken> highlightLine(String line) {
        return analyze(line).tokens();
    }

    @Override
    public List<Diagnostic> diagnose(String text) {
        List<Diagnostic> diagnostics = new ArrayList<>();
        int lineStart = 0;
        int lineIndex = 0;
        while (lineStart <= text.length()) {
            int newline = text.indexOf('\n', lineStart);
            int lineEnd = newline < 0 ? text.length() : newline;
            String line = text.substring(lineStart, lineEnd);
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            Problem problem = analyze(line).problem();
            if (problem != null) {
                diagnostics.add(new Diagnostic(lineIndex, lineStart + problem.start(), lineStart + problem.end(),
                        problem.message(), Diagnostic.Severity.ERROR));
            }
            for (Problem warning : analyze(line).warnings()) {
                diagnostics.add(new Diagnostic(lineIndex, lineStart + warning.start(), lineStart + warning.end(),
                        warning.message(), Diagnostic.Severity.WARNING));
            }
            if (newline < 0) {
                break;
            }
            lineStart = newline + 1;
            lineIndex++;
        }
        return diagnostics;
    }

    LineAnalysis analyze(String line) {
        LineAnalysis cached = cache.get(line);
        if (cached == null) {
            cached = compute(line);
            cache.put(line, cached);
        }
        return cached;
    }

    private LineAnalysis compute(String line) {
        int first = firstNonWhitespace(line);
        if (first == line.length()) {
            return EMPTY;
        }
        int last = lastNonWhitespace(line) + 1;
        TokenCollector tokens = new TokenCollector();
        char c = line.charAt(first);
        if (c == '#') {
            tokens.token(first, line.length(), TokenKind.COMMENT);
            return new LineAnalysis(tokens.build(), null, List.of(), List.of());
        }
        if (c == '$') {
            FallbackLexer.lexMacroLine(line, first, last, tokens);
            return new LineAnalysis(tokens.build(), null, List.of(), List.of());
        }

        Problem slashProblem = null;
        int commandStart = first;
        if (c == '/') {
            tokens.token(first, first + 1, TokenKind.ERROR);
            slashProblem = new Problem(first, first + 1, "Commands in functions must not start with '/'");
            commandStart = first + 1;
        }

        String command = line.substring(commandStart, last);
        ParseResults<ParseSource> parse = dispatcher.parse(command, ParseSource.INSTANCE);
        List<Reference> references = new ArrayList<>();
        List<Problem> warnings = new ArrayList<>();
        int covered = highlightParse(line, commandStart, parse, tokens, references, warnings);
        if (covered < last) {
            FallbackLexer.lex(line, covered, last, tokens);
        }

        Problem problem = slashProblem;
        if (problem == null) {
            Problem relative = findProblem(command, parse);
            if (relative != null) {
                problem = new Problem(commandStart + relative.start(), commandStart + relative.end(), relative.message());
            }
        }
        return new LineAnalysis(tokens.build(), problem, List.copyOf(references), List.copyOf(warnings));
    }

    /** Emits tokens for every parsed node; returns the line offset where parsed text ends. */
    private int highlightParse(String line, int offset, ParseResults<ParseSource> parse, TokenSink sink,
                               List<Reference> references, List<Problem> warnings) {
        int covered = offset;
        CommandContextBuilder<ParseSource> context = parse.getContext();
        while (context != null) {
            List<ParsedCommandNode<ParseSource>> nodes = context.getNodes();
            for (int i = 0; i < nodes.size(); i++) {
                ParsedCommandNode<ParseSource> parsed = nodes.get(i);
                int start = offset + parsed.getRange().getStart();
                int end = offset + parsed.getRange().getEnd();
                CommandNode<ParseSource> node = parsed.getNode();
                if (node instanceof LiteralCommandNode<ParseSource>) {
                    boolean rootLiteral = i == 0 && context.getRootNode() == dispatcher.getRoot();
                    sink.token(start, end, rootLiteral ? TokenKind.COMMAND : TokenKind.LITERAL);
                } else if (node instanceof ArgumentCommandNode<ParseSource, ?> argument) {
                    highlightArgument(argument.getType(), line, start, end, sink);
                    if (argument.getType() instanceof SnbtArgument snbt) {
                        ArgumentContext before = ArgumentContext.of(parse.getContext(), line.substring(offset),
                                parsed.getRange().getStart());
                        snbt.warnings(line, start, end, before).forEach(warning -> warnings.add(
                                new Problem(warning.start(), warning.end(), warning.message())));
                    }
                    if (argument.getType() instanceof ResourceArgument item) {
                        item.warnings(line, start, end).forEach(warning -> warnings.add(
                                new Problem(warning.start(), warning.end(), warning.message())));
                    }
                    if (argument.getType() instanceof ResourceArgument resource && resource.resourceKind() != null) {
                        int idEnd = start;
                        while (idEnd < end && line.charAt(idEnd) != '[' && line.charAt(idEnd) != '{') {
                            idEnd++;
                        }
                        if (idEnd > start && line.charAt(start) != '*') {
                            references.add(new Reference(start, idEnd, resource.resourceKind()));
                        }
                    }
                }
                covered = Math.max(covered, end);
            }
            context = context.getChild();
        }
        return covered;
    }

    private static void highlightArgument(ArgumentType<?> type, String line, int start, int end, TokenSink sink) {
        switch (type) {
            case HighlightingArgumentType highlighting -> highlighting.highlight(line, start, end, sink);
            case BoolArgumentType _ -> sink.token(start, end, TokenKind.BOOLEAN);
            case StringArgumentType string ->
                    sink.token(start, end, string.getType() == StringArgumentType.StringType.SINGLE_WORD
                            ? TokenKind.IDENTIFIER : TokenKind.STRING);
            case null, default ->
                // brigadier:integer / long / float / double
                    sink.token(start, end, TokenKind.NUMBER);
        }
    }

    /** The first problem in a trimmed command, with offsets relative to the command; null when valid. */
    private Problem findProblem(String command, ParseResults<ParseSource> parse) {
        ImmutableStringReader reader = parse.getReader();
        if (reader.canRead()) {
            if (!parse.getExceptions().isEmpty()) {
                CommandSyntaxException best = parse.getExceptions().values().stream()
                        .max(Comparator.comparingInt(CommandSyntaxException::getCursor))
                        .orElseThrow();
                int position = best.getCursor() < 0 ? reader.getCursor() : best.getCursor();
                if (best instanceof TokenSpanException span && span.end() > position) {
                    return new Problem(position, Math.min(span.end(), command.length()), best.getRawMessage().getString());
                }
                return problemAt(command, position, best.getRawMessage().getString());
            }
            if (parse.getContext().getRange().isEmpty()) {
                int end = Readers.findTokenEnd(command, 0, command.length());
                return new Problem(0, end, "Unknown command '" + command.substring(0, end) + "'");
            }
            return problemAt(command, reader.getCursor(), "Incorrect argument for command");
        }

        CommandContextBuilder<ParseSource> last = parse.getContext().getLastChild();
        if (last.getCommand() == null) {
            int start = command.lastIndexOf(' ') + 1;
            return new Problem(start, command.length(), "Incomplete command" + describeExpected(lastNode(last)));
        }
        return null;
    }

    private static CommandNode<ParseSource> lastNode(CommandContextBuilder<ParseSource> context) {
        List<ParsedCommandNode<ParseSource>> nodes = context.getNodes();
        CommandNode<ParseSource> node = nodes.isEmpty() ? context.getRootNode() : nodes.getLast().getNode();
        return node.getChildren().isEmpty() && node.getRedirect() != null ? node.getRedirect() : node;
    }

    private static String describeExpected(CommandNode<ParseSource> node) {
        Collection<CommandNode<ParseSource>> children = node.getChildren();
        if (children.isEmpty()) {
            return "";
        }
        String names = children.stream().limit(6).map(CommandNode::getUsageText).collect(Collectors.joining(", "));
        return (children.size() == 1 ? ", expected " : ", expected one of: ") + names + (children.size() > 6 ? ", …" : "");
    }

    /** A problem covering the token at {@code position}; at the end of the line it covers the last character. */
    private static Problem problemAt(String command, int position, String message) {
        int start = Math.clamp(position, 0, command.length());
        int end = Readers.findTokenEnd(command, start, command.length());
        if (end == start) {
            start = Math.max(0, start - 1);
            end = command.length();
        }
        return new Problem(start, end, message);
    }

    @Override
    public Optional<DocumentLink> linkAt(String text, int offset) {
        if (offset < 0 || offset > text.length()) {
            return Optional.empty();
        }
        int lineStart = text.lastIndexOf('\n', offset - 1) + 1;
        int newline = text.indexOf('\n', offset);
        String line = text.substring(lineStart, newline < 0 ? text.length() : newline);
        if (line.endsWith("\r")) {
            line = line.substring(0, line.length() - 1);
        }
        int column = offset - lineStart;
        for (Reference reference : analyze(line).references()) {
            if (reference.start() <= column && column < reference.end()) {
                String written = line.substring(reference.start(), reference.end());
                int start = lineStart + reference.start();
                int end = lineStart + reference.end();
                Optional<String> path = builtIn.layout().path(written, reference.kind());
                if (path.isPresent() && project.contains(path.get())) {
                    return Optional.of(new DocumentLink(start, end, written, path.get()));
                }
                boolean creatable = path.isPresent() && DataPackLayout.FUNCTION.equals(reference.kind())
                        && !written.startsWith("#") && written.indexOf(':') > 0 && !written.startsWith("minecraft:");
                return creatable ? Optional.of(new DocumentLink(start, end, written, path.get(),
                        DocumentLink.Root.DATA, false)) : Optional.empty();
            }
        }
        return translationLinkAt(line, column, lineStart);
    }

    /**
     * {@code translate:"key"} (SNBT) or {@code "translate": "key"} (JSON) in a text component, e.g. in {@code tellraw} or an
     * item's {@code item_name}. Found lexically: text components nest inside many argument types.
     */
    private static final Pattern TRANSLATE = Pattern.compile(
            "(?<![\\w.])([\"']?)translate\\1\\s*:\\s*(?:\"((?:\\\\.|[^\"\\\\])*)\"|'((?:\\\\.|[^'\\\\])*)')");

    private static Optional<DocumentLink> translationLinkAt(String line, int column, int lineStart) {
        Matcher matcher = TRANSLATE.matcher(line);
        while (matcher.find()) {
            int group = matcher.group(2) != null ? 2 : 3;
            int start = matcher.start(group) - 1;
            int end = matcher.end(group) + 1;
            String key = matcher.group(group);
            if (start <= column && column < end && !key.isBlank()) {
                return Optional.of(DocumentLink.translation(lineStart + start, lineStart + end, key));
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<Word> functionWordAt(String text, int caret) {
        if (caret < 0 || caret > text.length()) {
            return Optional.empty();
        }
        int lineStart = text.lastIndexOf('\n', caret - 1) + 1;
        String line = text.substring(lineStart, caret);
        int wordStart = Math.max(line.lastIndexOf(' '), line.lastIndexOf('\t')) + 1;
        int first = firstNonWhitespace(line);
        if (wordStart == 0 || wordStart >= line.length() || line.charAt(first) == '#' || line.charAt(first) == '$') {
            return Optional.empty();
        }
        String typed = line.substring(first, wordStart);
        ParseResults<ParseSource> parse = dispatcher.parse(typed, completionSource);
        CommandNode<ParseSource> parent;
        try {
            parent = parse.getContext().findSuggestionContext(typed.length()).parent;
        } catch (IllegalStateException e) {
            return Optional.empty();
        }
        if (parent.getChildren().isEmpty() && parent.getRedirect() != null) {
            parent = parent.getRedirect();
        }
        boolean function = parent.getChildren().stream().anyMatch(child -> child instanceof ArgumentCommandNode<ParseSource, ?> argument
                && argument.getType() instanceof ResourceArgument resource
                && DataPackLayout.FUNCTION.equals(resource.resourceKind()));
        if (!function) {
            return Optional.empty();
        }
        // The word is the whole token, whatever part of it the caret is in.
        int end = caret;
        while (end < text.length() && !Character.isWhitespace(text.charAt(end))) {
            end++;
        }
        return Optional.of(new Word(lineStart + wordStart, end, text.substring(lineStart + wordStart, end)));
    }

    @Override
    public CompletionResult complete(String text, int caret) {
        int lineStart = text.lastIndexOf('\n', caret - 1) + 1;
        int newline = text.indexOf('\n', caret);
        String line = text.substring(lineStart, newline < 0 ? text.length() : newline);
        int column = caret - lineStart;
        int first = firstNonWhitespace(line);
        if (first < column && (line.charAt(first) == '#' || line.charAt(first) == '$')) {
            return CompletionResult.empty(caret);
        }
        int commandStart = Math.min(first, column);
        String typed = line.substring(commandStart, column);

        ParseResults<ParseSource> parse = dispatcher.parse(typed, completionSource);
        SuggestionContext<ParseSource> suggestionContext;
        try {
            suggestionContext = parse.getContext().findSuggestionContext(typed.length());
        } catch (IllegalStateException e) {
            return CompletionResult.empty(caret);
        }
        CommandNode<ParseSource> parent = suggestionContext.parent;
        if (parent.getChildren().isEmpty() && parent.getRedirect() != null) {
            parent = parent.getRedirect();
        }
        int start = Math.min(suggestionContext.startPos, typed.length());
        CommandContext<ParseSource> context = parse.getContext().build(typed);
        String typedLower = typed.toLowerCase(Locale.ROOT);

        List<Suggestion> suggestions = new ArrayList<>();
        Map<Suggestion, CommandNode<ParseSource>> producers = new LinkedHashMap<>();
        for (CommandNode<ParseSource> child : parent.getChildren()) {
            Suggestions result;
            try {
                result = child.listSuggestions(context, new SuggestionsBuilder(typed, typedLower, start)).join();
            } catch (CommandSyntaxException | RuntimeException e) {
                continue;
            }
            for (Suggestion suggestion : result.getList()) {
                suggestions.add(suggestion);
                producers.putIfAbsent(suggestion, child);
            }
        }
        if (suggestions.isEmpty()) {
            return CompletionResult.empty(caret);
        }

        int replaceStart = suggestions.stream().mapToInt(s -> s.getRange().getStart()).min().orElse(start);
        StringRange fullRange = new StringRange(replaceStart, typed.length());
        Map<String, CompletionItem> items = new LinkedHashMap<>();
        boolean rootLevel = parent == dispatcher.getRoot();
        for (Suggestion suggestion : suggestions) {
            CommandNode<ParseSource> producer = producers.get(suggestion);
            String insert = suggestion.expand(typed, fullRange).getText();
            CompletionItem item = toItem(suggestion.getText(), insert, producer, rootLevel);
            if (suggestion.getTooltip() != null && producer instanceof ArgumentCommandNode<ParseSource, ?>) {
                item = new CompletionItem(item.label(), item.insertText(), suggestion.getTooltip().getString(), item.kind());
            }
            items.putIfAbsent(insert, item);
        }
        List<CompletionItem> sorted = new ArrayList<>(items.values());
        sorted.sort(Comparator.comparing(CompletionItem::label, String.CASE_INSENSITIVE_ORDER));
        return new CompletionResult(lineStart + commandStart + replaceStart, List.copyOf(sorted));
    }

    private CompletionItem toItem(String label, String insert, CommandNode<ParseSource> producer, boolean rootLevel) {
        if (producer instanceof ArgumentCommandNode<ParseSource, ?> argument) {
            String parser = grammar.parserId(argument.getType()).replaceFirst("^(minecraft|brigadier):", "");
            return new CompletionItem(label, insert, "<" + argument.getName() + "> " + parser, CompletionItem.Kind.VALUE);
        }
        return rootLevel
                ? new CompletionItem(label, insert, "command", CompletionItem.Kind.COMMAND)
                : new CompletionItem(label, insert, "literal", CompletionItem.Kind.LITERAL);
    }

    private static int firstNonWhitespace(String line) {
        int i = 0;
        while (i < line.length() && Character.isWhitespace(line.charAt(i))) {
            i++;
        }
        return i;
    }

    private static int lastNonWhitespace(String line) {
        int i = line.length() - 1;
        while (i >= 0 && Character.isWhitespace(line.charAt(i))) {
            i--;
        }
        return i;
    }
}
