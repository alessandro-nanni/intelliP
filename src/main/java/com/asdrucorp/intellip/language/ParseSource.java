package com.asdrucorp.intellip.language;

/**
 * The Brigadier "source" type. The IDE only parses commands and never executes them, so the source
 * carries no state. It exists so that a typed {@code CommandDispatcher<ParseSource>} cannot be confused
 * with a real game dispatcher.
 */
public final class ParseSource {

    public static final ParseSource INSTANCE = new ParseSource();

    private ParseSource() {
    }
}
