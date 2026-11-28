package com.asdrucorp.intellip.presenter;

/** The main IDE window: chrome around the editor (menus, tab, status bar). */
public interface MainView {

    interface Listener {
        void onThemeSelected(Theme theme);

        void onExitRequested();

        void onNewProjectRequested();

        void onSaveRequested();
    }

    void setListener(Listener listener);

    EditorView editor();

    void setDocumentName(String name);

    /** The open project's name, or {@code null} for none. */
    void setProjectName(String name);

    /** A new, unopened New Project dialog owned by this window. */
    NewProjectView createNewProjectView();

    void setCaretPosition(int line, int column);

    /** Which grammar drives the editor, e.g. "Minecraft 1.21.10". */
    void setGrammarDescription(String description);

    /** Background task progress; {@code busy=false} hides the progress indicator. */
    void setBackgroundStatus(String message, boolean busy);

    void setProblemCount(int count);

    void applyTheme(Theme theme);

    void open();
}
