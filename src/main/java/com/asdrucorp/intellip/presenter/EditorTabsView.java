package com.asdrucorp.intellip.presenter;

/**
 * The passive editor area: one tab per open document, each with its own {@link EditorView}. It shows the tabs it is
 * told about, in the order given, and reports which tab the user picks or closes. Programmatic changes
 * ({@link #selectTab}, {@link #closeTab}) are not reported back.
 */
public interface EditorTabsView {

    interface Listener {
        /** The user picked the tab of {@code editor}. */
        void onTabSelected(EditorView editor);

        /** The user asked to close the tab of {@code editor} (close button, middle click, Ctrl+F4, menu). */
        void onTabCloseRequested(EditorView editor);

        /** The user asked to close every tab but the one of {@code editor}. */
        void onCloseOthersRequested(EditorView editor);

        void onCloseAllRequested();

        /** The user dragged the tab of {@code editor} to {@code index} (0 = first); the view already shows it there. */
        void onTabMoved(EditorView editor, int index);

        /** The user asked for a new file from the tab menu of {@code editor}. */
        void onNewFileRequested(EditorView editor);
    }

    void setListener(Listener listener);

    /**
     * Adds a tab with a new, empty editor at {@code index} (0 = first) and returns that editor. The tab is not
     * selected.
     *
     * @param name    the file name, shown as the tab's title (its extension picks the icon)
     * @param tooltip shown when hovering the tab, e.g. the file's full path; null for none
     */
    EditorView addTab(int index, String name, String tooltip);

    /** Updates a tab after its file was renamed, moved or deleted ({@code deleted} marks the title). */
    void setTab(EditorView editor, String name, String tooltip, boolean deleted);

    /** Shows the tab of {@code editor} and its editor. */
    void selectTab(EditorView editor);

    /** Removes the tab of {@code editor}; with no tabs left the area shows that no file is open. */
    void closeTab(EditorView editor);
}
