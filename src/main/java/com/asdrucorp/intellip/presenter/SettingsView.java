package com.asdrucorp.intellip.presenter;

/**
 * The passive Settings tab, opened from the gear icon in the title bar. It shows the values it is told and reports each
 * change the user makes; it applies nothing itself.
 */
public interface SettingsView {

    /** What the Settings tab shows. {@code treeIndent} is in pixels. */
    record Values(Theme theme, int treeIndent, boolean wordWrap) {
    }

    interface Listener {
        void onThemeChanged(Theme theme);

        void onTreeIndentChanged(int treeIndent);

        void onWordWrapChanged(boolean wordWrap);

        /** The user asked to put every setting back to its default. */
        void onResetRequested();
    }

    void setListener(Listener listener);

    /** Fills the controls. Not reported back through the listener. */
    void showValues(Values values);

    /** The range the tree indent control allows. */
    void setTreeIndentRange(int min, int max);

    /** Opens the Settings tab, or selects it if it is open. */
    void open();
}
