package com.asdrucorp.intellip.language;

/**
 * A reference in the text to a file of the project's data packs, shown as a Ctrl+click link.
 *
 * @param start  absolute document offset where the reference starts (the start of its token)
 * @param end    absolute document offset where it ends
 * @param target the reference as written, e.g. {@code my_pack:tick} or {@code #minecraft:load}
 * @param path   the file it points at, relative to a pack's {@code data/} folder with {@code /} separators,
 *               e.g. {@code my_pack/function/tick.mcfunction}
 */
public record DocumentLink(int start, int end, String target, String path) {
}
