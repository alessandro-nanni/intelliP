package com.asdrucorp.intellip.settings;

/**
 * The IDE settings the user changes from the Settings tab, as stored in {@code ~/.intellip/settings.json}.
 *
 * @param theme      the theme id: {@code darcula}, {@code intellij-dark} or {@code intellij}
 * @param treeIndent how far each level of the project tree is indented, in (unscaled) pixels
 * @param wordWrap   wrap long lines in the editor instead of scrolling sideways
 */
public record UserSettings(String theme, int treeIndent, boolean wordWrap) {

    public static final int MIN_TREE_INDENT = 4;
    public static final int MAX_TREE_INDENT = 48;

    public UserSettings {
        theme = theme == null || theme.isBlank() ? "darcula" : theme;
        treeIndent = Math.clamp(treeIndent, MIN_TREE_INDENT, MAX_TREE_INDENT);
    }

    public UserSettings withTheme(String theme) {
        return new UserSettings(theme, treeIndent, wordWrap);
    }

    public UserSettings withTreeIndent(int treeIndent) {
        return new UserSettings(theme, treeIndent, wordWrap);
    }

    public UserSettings withWordWrap(boolean wordWrap) {
        return new UserSettings(theme, treeIndent, wordWrap);
    }
}
