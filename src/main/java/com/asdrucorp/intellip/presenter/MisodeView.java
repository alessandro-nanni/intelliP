package com.asdrucorp.intellip.presenter;

/**
 * A passive view of misode (misode.github.io), the community generator site, opened at the generator for the file in
 * the editor, next to the editor or instead of it. It renders what it is told and reports the mode the user picks and
 * the JSON the page shows.
 */
public interface MisodeView {

    /** How the editor area is laid out, like IntelliJ's Markdown editor: text only, both side by side, or misode only. */
    enum Mode { TEXT, SPLIT, MISODE }

    interface Listener {
        void onModeSelected(Mode mode);

        /** The page loaded and its generator shows {@code text}, misode's own state before any sync. */
        void onPageReady(String text);

        /** The JSON the page shows changed (an edit in misode, or misode reformatting what it was sent). */
        void onPageTextChanged(String text);

        /** The user opened another page inside misode, whose JSON is not the open file's. */
        void onPageLeft();

        /** The page could not be loaded. */
        void onPageFailed(String message);
    }

    void setListener(Listener listener);

    /** Shows or hides the mode switch; {@code description} names the generator, for its tooltip. */
    void setModeSwitch(boolean visible, String description);

    /** Lays out the editor area and selects {@code mode} in the switch. */
    void showMode(Mode mode);

    /**
     * Progress of getting misode on screen. Before the first page, a setup card fills the misode area; after it, a
     * thin bar above the page. {@code percent} is 0 to 100, or negative when unknown.
     */
    void showProgress(String message, int percent);

    void hideProgress();

    /** A message in place of the page, e.g. why it cannot be shown. */
    void showMessage(String message);

    /** A short line above the page, e.g. that the editor's JSON has errors and is not synced; null hides it. */
    void setNotice(String notice);

    /** Shows the page and loads {@code url}; {@link Listener#onPageReady} follows once misode's generator is up. */
    void loadPage(String url);

    /** Hands {@code text} to the page, as if pasted into misode's output panel. */
    void sendText(String text);

    void applyTheme(Theme theme);
}
