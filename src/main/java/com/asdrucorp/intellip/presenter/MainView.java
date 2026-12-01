package com.asdrucorp.intellip.presenter;

import java.nio.file.Path;
import java.util.Optional;

/** The main IDE window: chrome around the editor (menus, project tree, editor tabs, status bar). */
public interface MainView {

    interface Listener {
        void onThemeSelected(Theme theme);

        void onExitRequested();

        void onNewProjectRequested();

        void onOpenFolderRequested();

        void onSaveRequested();

        /** The gear icon in the title bar or File → Settings… was used. */
        void onSettingsRequested();
    }

    void setListener(Listener listener);

    /** The editor area, one tab per open document. */
    EditorTabsView editors();

    ProjectTreeView projectTree();

    /** The Minecraft log tool window. */
    ConsoleView console();

    /** misode, next to or instead of the editor. */
    MisodeView misode();

    /** The translation table of language files, instead of the editor. */
    TranslationView translations();

    /** The Settings tab. */
    SettingsView settings();

    /** Asks for a folder to open; blocks until chosen or cancelled. */
    Optional<Path> chooseFolder(String title, Path start);

    /** Asks a yes/no question; blocks until answered. */
    boolean confirm(String title, String message, String confirmLabel);

    void focusEditor();

    /** The active document's name, for the window title; null when no document is open. */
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
