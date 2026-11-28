package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.minecraft.MinecraftDataChangedEvent;
import com.asdrucorp.intellip.misode.JsonSync;
import com.asdrucorp.intellip.misode.MisodeGeneratorSource;
import com.asdrucorp.intellip.misode.MisodeGenerators;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.function.BiConsumer;

/**
 * Drives the {@link MisodeView}: offers misode's generator for the open JSON file and keeps the page and the editor in
 * step, both ways, as if the text were copied over on every change. Each side formats JSON its own way, so the two are
 * compared by meaning: a text that means what was last synced is an echo and goes nowhere. The editor's text goes to
 * the page only while it is valid JSON; misode's edits reach the editor as the smallest edit, so the caret, undo and
 * unchanged formatting survive. The browser engine starts on first use (downloading it the very first time), with
 * progress shown in the misode area and the status bar.
 */
@Component
public class MisodePresenter implements MisodeView.Listener, EditorPresenter.DocumentObserver {

    /** The editor document the page mirrors. */
    public interface Document {
        String text();

        /** Replaces the whole text, applied as the smallest edit. */
        void replaceText(String text);
    }

    private enum Engine { STOPPED, STARTING, READY, FAILED }

    private final MisodeGeneratorSource catalog;
    private final BrowserRuntime runtime;
    private final UiExecutor ui;
    private final Debouncer push;
    private final String baseUrl;
    private final boolean enabled;

    // Touched on the UI thread only.
    private MisodeView view;
    private Document document;
    private MisodeGenerators generators = MisodeGenerators.EMPTY;
    private String version;
    private String filePath;
    private MisodeGenerators.Generator generator;
    private MisodeView.Mode mode = MisodeView.Mode.TEXT;
    private Engine engine = Engine.STOPPED;
    private String engineFailure;
    private String loadedUrl;
    private boolean pageReady;
    /** The JSON value both sides show, as far as we know; null before the first sync. */
    private JsonElement synced;
    private BiConsumer<String, Boolean> statusObserver = (message, busy) -> { };

    // Progress throttling, touched on the engine's thread.
    private BrowserRuntime.Stage lastStage;
    private int lastPercent = Integer.MIN_VALUE;

    @Autowired
    public MisodePresenter(MisodeGeneratorSource catalog, BrowserRuntime runtime, UiExecutor ui,
                           IntelliPProperties properties) {
        this(catalog, runtime, ui, Debouncer.delayed(Duration.ofMillis(300), "misode-sync"),
                properties.misode().url(), properties.misode().enabled());
    }

    MisodePresenter(MisodeGeneratorSource catalog, BrowserRuntime runtime, UiExecutor ui, Debouncer push,
                    String baseUrl, boolean enabled) {
        this.catalog = catalog;
        this.runtime = runtime;
        this.ui = ui;
        this.push = push;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.enabled = enabled;
    }

    /** Binds the view and the document it mirrors. Must be called on the UI thread. */
    public void attach(MisodeView view, Document document) {
        this.view = view;
        this.document = document;
        view.setListener(this);
        view.setModeSwitch(false, null);
        view.showMode(MisodeView.Mode.TEXT);
        if (enabled) {
            catalog.generators().thenAccept(loaded -> ui.execute(() -> {
                generators = loaded;
                refresh();
            }));
        }
    }

    /** Receives progress and problems for the status bar ({@code busy} shows its progress indicator). */
    public void setStatusObserver(BiConsumer<String, Boolean> observer) {
        this.statusObserver = observer;
    }

    @Override
    public void documentOpened(Path file, String text) {
        filePath = file == null ? null : file.toString();
        refresh();
    }

    @Override
    public void textChanged(String text) {
        if (pageReady && mode != MisodeView.Mode.TEXT) {
            push.submit(() -> ui.execute(this::pushText));
        }
    }

    @EventListener
    public void onMinecraftDataChanged(MinecraftDataChangedEvent event) {
        ui.execute(() -> {
            version = event.version();
            if (view != null) {
                refresh();
            }
        });
    }

    @Override
    public void onModeSelected(MisodeView.Mode selected) {
        mode = selected;
        view.showMode(selected);
        if (selected != MisodeView.Mode.TEXT && generator != null) {
            show();
        }
    }

    @Override
    public void onPageReady(String text) {
        pageReady = true;
        view.hideProgress();
        synced = JsonSync.parse(text).orElse(null);
        pushText();
    }

    @Override
    public void onPageTextChanged(String text) {
        if (!pageReady) {
            return;
        }
        Optional<JsonElement> value = JsonSync.parse(text);
        if (value.isEmpty() || value.get().equals(synced)) {
            return;
        }
        synced = value.get();
        view.setNotice(null);
        document.replaceText(text);
    }

    @Override
    public void onPageLeft() {
        // Stop syncing; the next file or mode switch loads the right generator again.
        pageReady = false;
        loadedUrl = null;
        synced = null;
        view.setNotice("Not synced: misode shows another page. Switch to Text and back to return.");
    }

    @Override
    public void onPageFailed(String message) {
        pageReady = false;
        loadedUrl = null;
        view.showMessage("Could not load misode: " + message + ". misode needs an internet connection.");
    }

    /** Re-evaluates which generator, if any, edits the open file. */
    private void refresh() {
        generator = generators.find(filePath, version).orElse(null);
        if (generator == null) {
            view.setModeSwitch(false, null);
            view.showMode(MisodeView.Mode.TEXT);
            return;
        }
        view.setModeSwitch(true, "misode " + generator.id() + " generator");
        view.showMode(mode);
        if (mode != MisodeView.Mode.TEXT) {
            show();
        }
    }

    /** Gets the generator page on screen: starts the engine first if needed. */
    private void show() {
        switch (engine) {
            case STOPPED -> startEngine();
            case STARTING -> { }
            case FAILED -> view.showMessage(engineFailure);
            case READY -> load();
        }
    }

    private void startEngine() {
        engine = Engine.STARTING;
        view.showProgress("Preparing misode…", -1);
        runtime.start(this::progress).whenComplete((ignored, error) -> ui.execute(() -> {
            if (error != null) {
                Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
                engine = Engine.FAILED;
                engineFailure = "The browser engine for misode cannot run here: " + cause.getMessage();
                view.showMessage(engineFailure);
                statusObserver.accept(engineFailure, false);
                return;
            }
            engine = Engine.READY;
            statusObserver.accept("Browser engine ready", false);
            if (generator != null && mode != MisodeView.Mode.TEXT) {
                load();
            }
        }));
    }

    private void progress(BrowserRuntime.Stage stage, float percent) {
        int rounded = percent < 0 ? -1 : Math.round(Math.min(percent, 100));
        synchronized (this) {
            if (stage == lastStage && rounded == lastPercent) {
                return;
            }
            lastStage = stage;
            lastPercent = rounded;
        }
        String message = switch (stage) {
            case LOCATING -> "Looking for the browser engine…";
            case DOWNLOADING -> "Downloading the browser engine (first use only)…";
            case EXTRACTING -> "Unpacking the browser engine…";
            case INSTALLING -> "Installing the browser engine…";
            case STARTING -> "Starting the browser engine…";
        };
        ui.execute(() -> {
            view.showProgress(message, rounded);
            statusObserver.accept(rounded >= 0 ? message + " " + rounded + "%" : message, true);
        });
    }

    private void load() {
        String url = url(generator);
        if (url.equals(loadedUrl)) {
            if (pageReady) {
                pushText();
            }
            return;
        }
        loadedUrl = url;
        pageReady = false;
        synced = null;
        view.showProgress("Loading misode…", -1);
        view.loadPage(url);
    }

    /** The page of {@code gen}, at the active Minecraft version when misode knows it. */
    String url(MisodeGenerators.Generator gen) {
        return baseUrl + "/" + gen.url() + "/"
                + generators.knownVersion(version).map(known -> "?version=" + known).orElse("");
    }

    /** Sends the editor's text to the page unless it is invalid or already there. A blank file is an empty object. */
    private void pushText() {
        if (!pageReady || generator == null || mode == MisodeView.Mode.TEXT) {
            return;
        }
        String text = document.text();
        boolean blank = text.isBlank();
        Optional<JsonElement> value = blank ? Optional.of(new JsonObject()) : JsonSync.parse(text);
        if (value.isEmpty()) {
            view.setNotice("The JSON has errors: misode shows the last valid version");
            return;
        }
        view.setNotice(null);
        if (value.get().equals(synced)) {
            return;
        }
        synced = value.get();
        view.sendText(blank ? "{}" : text);
    }
}
