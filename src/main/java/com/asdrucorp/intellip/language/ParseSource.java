package com.asdrucorp.intellip.language;

/**
 * The Brigadier "source" type. The IDE only parses commands and never executes them, so the source carries no game
 * state; it only gives argument types the {@link DataResources} to suggest from. It also keeps a typed
 * {@code CommandDispatcher<ParseSource>} from being confused with a real game dispatcher.
 *
 * <p>Parsing never depends on the resources (an unknown function is not a syntax error), so highlighting and
 * diagnostics use {@link #INSTANCE}.
 */
public final class ParseSource {

    public static final ParseSource INSTANCE = new ParseSource(DataResources.EMPTY);

    private final DataResources resources;

    public ParseSource(DataResources resources) {
        this.resources = resources;
    }

    public DataResources resources() {
        return resources;
    }
}
