package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.project.FileEntry;

import java.nio.file.Path;
import java.util.List;

/**
 * The passive project tree (the explorer sidebar). Folders load lazily: the view shows a folder's children only
 * after the presenter pushed them with {@link #setChildren}, and asks for them with {@link Listener#onExpanded}.
 */
public interface ProjectTreeView {

    interface Listener {
        void onOpenFolderRequested();

        /** A folder whose children were never pushed was expanded. */
        void onExpanded(Path directory);

        /** A file was clicked or Enter was pressed on it. */
        void onOpenRequested(Path file);

        /** @param selected the selected file or folder, or {@code null} for the project root */
        void onNewFileRequested(Path selected);

        /** @param selected the selected file or folder, or {@code null} for the project root */
        void onNewFolderRequested(Path selected);

        /** Asked while the user types a new name: the problem to show, or {@code null}. */
        String validateNewName(Path parent, String name);

        void onCreateCommitted(Path parent, String name, boolean folder);

        void onRenameRequested(Path path);

        /** Asked while the user types a new name: the problem to show, or {@code null}. */
        String validateRename(Path path, String newName);

        void onRenameCommitted(Path path, String newName);

        void onDeleteRequested(List<Path> paths);

        /** Entries of this tree were dragged onto {@code targetDirectory}. */
        void onMoveRequested(List<Path> sources, Path targetDirectory);

        /** Files were dropped from outside the IDE, or dragged with the copy modifier. */
        void onCopyRequested(List<Path> sources, Path targetDirectory);

        void onCopyPathRequested(List<Path> paths, boolean relative);

        void onRevealRequested(Path path);

        void onRefreshRequested();
    }

    void setListener(Listener listener);

    /** No folder is open. */
    void showEmpty();

    /** Replaces the whole tree with an unloaded root folder. */
    void setRoot(Path root, String name);

    /**
     * The current children of a folder, in display order. Entries that are still there keep their expansion and
     * selection. Ignored if {@code directory} is not in the tree.
     */
    void setChildren(Path directory, List<FileEntry> children);

    /** Shows an inline name field for a new entry inside {@code parent}. */
    void startCreate(Path parent, boolean folder);

    /** Shows an inline name field over {@code path}. */
    void startRename(Path path);

    /** Expands the folders above {@code path}, selects it and scrolls to it. */
    void reveal(Path path);

    /** Asks a yes/no question; blocks until answered. */
    boolean confirm(String title, String message, String confirmLabel);

    void showError(String message);

    void copyToClipboard(String text);
}
