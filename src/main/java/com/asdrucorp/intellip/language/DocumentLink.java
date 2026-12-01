package com.asdrucorp.intellip.language;

/**
 * A reference in the text to a file of the project's packs, shown as a Ctrl+click link.
 *
 * @param start  absolute document offset where the reference starts (the start of its token)
 * @param end    absolute document offset where it ends
 * @param target the reference as written, e.g. {@code my_pack:tick} or {@code #minecraft:load}
 * @param path   the file it points at, relative to a pack's {@code data/} folder (or {@code assets/} for
 *               {@link Root#ASSETS}) with {@code /} separators, e.g. {@code my_pack/function/tick.mcfunction}; for
 *               {@link Root#TRANSLATION}, the translation key
 * @param root   which folder {@code path} is relative to
 * @param exists whether the project has that file; a link to a missing function is still reported, so Ctrl+click can offer to create it
 */
public record DocumentLink(int start, int end, String target, String path, Root root, boolean exists) {

    /** The pack folder a link's path starts in. */
    public enum Root {
        /** A data pack's {@code data/} folder. */
        DATA,
        /** A resource pack's {@code assets/} folder. */
        ASSETS,
        /**
         * Not a file: a translation key of a text component ({@code "translate": "item.demo.wand"}), looked up in the
         * resource packs' language files when it is activated.
         */
        TRANSLATION
    }

    /** A link to an existing file below {@code root}. */
    public DocumentLink(int start, int end, String target, String path, Root root) {
        this(start, end, target, path, root, true);
    }

    /** A link into a data pack. */
    public DocumentLink(int start, int end, String target, String path) {
        this(start, end, target, path, Root.DATA);
    }

    /** A link to the translation key {@code key}, written at {@code [start, end)} (the start of its string token). */
    public static DocumentLink translation(int start, int end, String key) {
        return new DocumentLink(start, end, key, key, Root.TRANSLATION, false);
    }

    /** The path with its pack folder, for messages: {@code data/my_pack/function/tick.mcfunction}. */
    public String displayPath() {
        return switch (root) {
            case DATA -> "data/" + path;
            case ASSETS -> "assets/" + path;
            case TRANSLATION -> "translation key " + path;
        };
    }
}
