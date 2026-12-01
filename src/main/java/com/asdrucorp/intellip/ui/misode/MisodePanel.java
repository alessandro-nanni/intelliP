package com.asdrucorp.intellip.ui.misode;

import com.asdrucorp.intellip.misode.PackMirror;
import com.asdrucorp.intellip.presenter.MisodeView;
import com.asdrucorp.intellip.presenter.Theme;
import com.asdrucorp.intellip.ui.editor.EditorModeIcons;
import com.formdev.flatlaf.FlatClientProperties;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.browser.CefMessageRouter;
import org.cef.callback.CefQueryCallback;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefFocusHandlerAdapter;
import org.cef.handler.CefLifeSpanHandlerAdapter;
import org.cef.handler.CefLoadHandler;
import org.cef.handler.CefLoadHandlerAdapter;
import org.cef.handler.CefMessageRouterHandlerAdapter;
import org.cef.CefSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import javax.swing.UIManager;
import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagLayout;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * misode in an embedded Chromium (JCEF), next to or instead of the editor. Passive: it shows the setup card, the page
 * or a message as the presenter says, carries text both ways through a small script injected into the page
 * ({@code /misode/bridge.js}), and reports the mode picked in its switch, which sits in the editor tab's header.
 * The browser is created on the first {@link #loadPage}, after the presenter has started the engine.
 */
@Component
@Lazy
public class MisodePanel extends JPanel implements MisodeView {

    private static final Logger log = LoggerFactory.getLogger(MisodePanel.class);
    private static final String SETUP = "setup";
    private static final String PAGE = "page";
    private static final String MESSAGE = "message";
    private static final String BRIDGE = readBridge();
    private static final Gson GSON = new Gson();

    private final CardLayout cards = new CardLayout();
    private final JPanel modeSwitch = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
    private final Map<Mode, JToggleButton> modeButtons = new EnumMap<>(Mode.class);

    private final JLabel setupMessage = new JLabel(" ", SwingConstants.CENTER);
    private final JProgressBar setupBar = new JProgressBar(0, 100);
    private final JLabel setupPercent = new JLabel(" ", SwingConstants.CENTER);

    private final JPanel pageHost = new JPanel(new BorderLayout());
    private final JPanel strip = new JPanel(new BorderLayout(8, 0));
    private final JProgressBar stripBar = new JProgressBar(0, 100);
    private final JLabel stripMessage = new JLabel();
    private final JLabel notice = new JLabel();

    private final JLabel message = new JLabel("", SwingConstants.CENTER);

    private Listener listener = new Listener() {
        @Override
        public void onModeSelected(Mode mode) {
        }

        @Override
        public void onPageReady(String text) {
        }

        @Override
        public void onPageTextChanged(String text) {
        }

        @Override
        public void onPageLeft() {
        }

        @Override
        public void onPageFailed(String message) {
        }

        @Override
        public void onMirrorState(Map<String, String> stamps) {
        }
    };
    private Consumer<Mode> layoutHandler = mode -> { };
    private CefClient client;
    private CefBrowser browser;
    private String theme = "dark";
    /** Read on the browser's thread when the bridge is injected. */
    private volatile String mirrorRoot;
    /** Whether Chromium holds the keyboard; EDT only. */
    private boolean browserFocused;
    /** The Swing component that had the focus before the page took it; EDT only. */
    private java.awt.Component focusBeforeBrowser;

    public MisodePanel() {
        super();
        setLayout(cards);
        // The browser is a native window: Swing's lightweight popups would open behind it.
        JPopupMenu.setDefaultLightWeightPopupEnabled(false);
        ToolTipManager.sharedInstance().setLightWeightPopupEnabled(false);

        add(createSetupCard(), SETUP);
        add(createPageCard(), PAGE);
        message.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));
        add(message, MESSAGE);
        createModeSwitch();
    }

    private JComponent createSetupCard() {
        JPanel box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setOpaque(false);
        JLabel title = new JLabel("Setting up misode", SwingConstants.CENTER);
        title.putClientProperty(FlatClientProperties.STYLE_CLASS, "h3");
        JLabel credit = new JLabel("Generators by misode.github.io", SwingConstants.CENTER);
        credit.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        credit.setForeground(UIManager.getColor("Label.disabledForeground"));
        setupBar.setPreferredSize(new Dimension(320, 6));
        setupBar.setMaximumSize(new Dimension(320, 6));
        setupPercent.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        for (JComponent component : new JComponent[]{title, credit, setupMessage, setupBar, setupPercent}) {
            component.setAlignmentX(CENTER_ALIGNMENT);
        }
        box.add(title);
        box.add(Box.createVerticalStrut(4));
        box.add(credit);
        box.add(Box.createVerticalStrut(18));
        box.add(setupMessage);
        box.add(Box.createVerticalStrut(8));
        box.add(setupBar);
        box.add(Box.createVerticalStrut(6));
        box.add(setupPercent);
        JPanel card = new JPanel(new GridBagLayout());
        card.add(box);
        return card;
    }

    private JComponent createPageCard() {
        stripBar.setPreferredSize(new Dimension(90, 4));
        stripMessage.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        notice.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        notice.setForeground(UIManager.getColor("Actions.Yellow"));
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        left.setOpaque(false);
        left.add(stripBar);
        left.add(stripMessage);
        strip.add(left, BorderLayout.WEST);
        strip.add(notice, BorderLayout.CENTER);
        strip.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
        strip.setVisible(false);
        JPanel card = new JPanel(new BorderLayout());
        card.add(strip, BorderLayout.NORTH);
        card.add(pageHost, BorderLayout.CENTER);
        return card;
    }

    private void createModeSwitch() {
        modeSwitch.setOpaque(false);
        ButtonGroup group = new ButtonGroup();
        addModeButton(group, Mode.TEXT, EditorModeIcons.text(), "Text", "Editor only");
        addModeButton(group, Mode.SPLIT, EditorModeIcons.split(), "Split", "Editor and misode side by side, synced as you type");
        addModeButton(group, Mode.MISODE, EditorModeIcons.misode(), "misode", "misode only");
        modeSwitch.setVisible(false);
    }

    private void addModeButton(ButtonGroup group, Mode mode, Icon icon, String label, String tooltip) {
        JToggleButton button = new JToggleButton(icon);
        button.getAccessibleContext().setAccessibleName(label);
        button.setToolTipText(tooltip);
        button.setFocusable(false);
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        button.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        button.addActionListener(_ -> listener.onModeSelected(mode));
        group.add(button);
        modeButtons.put(mode, button);
        modeSwitch.add(button);
    }

    /** The Text / Split / misode switch, for the window to place in the editor tab's header. */
    public JComponent modeSwitch() {
        return modeSwitch;
    }

    /** Receives the mode to lay out; the window owns the editor area. */
    public void setLayoutHandler(Consumer<Mode> handler) {
        this.layoutHandler = handler;
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void setModeSwitch(boolean visible, String description) {
        modeSwitch.setVisible(visible);
        modeSwitch.setToolTipText(description);
        modeButtons.get(Mode.MISODE).setToolTipText(description == null ? "misode only" : description);
    }

    @Override
    public void showMode(Mode mode) {
        modeButtons.get(mode).setSelected(true);
        layoutHandler.accept(mode);
    }

    @Override
    public void showProgress(String text, int percent) {
        if (browser == null) {
            setupMessage.setText(text);
            setupBar.setIndeterminate(percent < 0);
            setupBar.setValue(Math.max(percent, 0));
            setupPercent.setText(percent < 0 ? " " : percent + "%");
            cards.show(this, SETUP);
            return;
        }
        stripBar.setIndeterminate(percent < 0);
        stripBar.setValue(Math.max(percent, 0));
        stripBar.setVisible(true);
        stripMessage.setText(text);
        updateStrip();
    }

    @Override
    public void hideProgress() {
        stripBar.setVisible(false);
        stripMessage.setText("");
        updateStrip();
    }

    @Override
    public void showMessage(String text) {
        message.setText("<html><div style='text-align:center'>" + escape(text) + "</div></html>");
        cards.show(this, MESSAGE);
    }

    @Override
    public void setNotice(String text) {
        notice.setText(text == null ? "" : text);
        updateStrip();
    }

    private void updateStrip() {
        strip.setVisible(stripBar.isVisible() && !stripMessage.getText().isEmpty() || !notice.getText().isEmpty());
        strip.revalidate();
    }

    @Override
    public void loadPage(String url) {
        if (browser == null) {
            createBrowser(url);
        } else {
            browser.loadURL(url);
        }
        cards.show(this, PAGE);
    }

    private void createBrowser(String url) {
        client = CefApp.getInstance().createClient();
        CefMessageRouter router = CefMessageRouter.create();
        router.addHandler(new CefMessageRouterHandlerAdapter() {
            @Override
            public boolean onQuery(CefBrowser source, CefFrame frame, long queryId, String request, boolean persistent,
                                   CefQueryCallback callback) {
                callback.success("");
                SwingUtilities.invokeLater(() -> receive(request));
                return true;
            }
        }, true);
        client.addMessageRouter(router);
        client.addLoadHandler(new CefLoadHandlerAdapter() {
            @Override
            public void onLoadEnd(CefBrowser source, CefFrame frame, int httpStatusCode) {
                if (frame.isMain()) {
                    source.executeJavaScript(BRIDGE.replace("%THEME%", theme)
                            .replace("'%MIRROR_ROOT%'", GSON.toJson(mirrorRoot)), source.getURL(), 0);
                }
            }

            @Override
            public void onLoadError(CefBrowser source, CefFrame frame, CefLoadHandler.ErrorCode errorCode,
                                    String errorText, String failedUrl) {
                if (frame.isMain() && errorCode != CefLoadHandler.ErrorCode.ERR_ABORTED) {
                    SwingUtilities.invokeLater(() -> listener.onPageFailed(errorText));
                }
            }
        });
        client.addLifeSpanHandler(new CefLifeSpanHandlerAdapter() {
            @Override
            public boolean onBeforePopup(CefBrowser source, CefFrame frame, String target, String targetFrameName) {
                // Links that open a new window (the wiki, donations) go to the system browser.
                SwingUtilities.invokeLater(() -> openExternally(target));
                return true;
            }
        });
        client.addDisplayHandler(new CefDisplayHandlerAdapter() {
            @Override
            public boolean onConsoleMessage(CefBrowser source, CefSettings.LogSeverity level, String text,
                                            String sourceUrl, int line) {
                log.debug("misode console: {}", text);
                return false;
            }
        });
        client.addFocusHandler(new CefFocusHandlerAdapter() {
            @Override
            public void onGotFocus(CefBrowser source) {
                SwingUtilities.invokeLater(MisodePanel.this::browserTookFocus);
            }

            @Override
            public void onTakeFocus(CefBrowser source, boolean next) {
                // Tabbing out of the page: CefClient moves the focus to the next Swing component itself.
                SwingUtilities.invokeLater(() -> browserFocused = false);
            }
        });
        browser = client.createBrowser(url, false, false);
        pageHost.add(browser.getUIComponent(), BorderLayout.CENTER);
        pageHost.revalidate();
        Toolkit.getDefaultToolkit().addAWTEventListener(this::returnFocusOnClick, AWTEvent.MOUSE_EVENT_MASK);
    }

    /**
     * The page is a native child window: clicking it gives Chromium the Win32 keyboard focus without telling AWT, whose
     * focus owner stays the editor. Clicking the editor again then changes nothing for AWT, so Chromium keeps the
     * keyboard (and hides the mouse pointer while "typing"). Clearing AWT's focus owner here makes that click a real
     * focus change, which takes the native focus back (the same handshake as JCEF's own sample browser).
     */
    private void browserTookFocus() {
        if (browserFocused) {
            return;
        }
        browserFocused = true;
        KeyboardFocusManager focus = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        java.awt.Component owner = focus.getFocusOwner();
        if (owner != null && !inBrowser(owner)) {
            focusBeforeBrowser = owner;
        }
        focus.clearGlobalFocusOwner();
    }

    /**
     * A mouse press anywhere outside the page while it holds the keyboard hands the keyboard back to Swing. AWT event
     * listeners run before the component's own listeners, so a text area or tree that focuses itself on click still
     * wins over the fallback to the component that had the focus before the page took it.
     */
    private void returnFocusOnClick(AWTEvent event) {
        if (!browserFocused || browser == null || event.getID() != MouseEvent.MOUSE_PRESSED
                || !(event instanceof MouseEvent press) || !(press.getSource() instanceof java.awt.Component target)) {
            return;
        }
        // JCEF forwards the page's own mouse events to Swing with the window as their source: skip those by position.
        java.awt.Component page = browser.getUIComponent();
        if (inBrowser(target) || page.isShowing() && windowOf(target) == SwingUtilities.getWindowAncestor(page)
                && pageBoundsOnScreen(page).contains(press.getLocationOnScreen())) {
            return;
        }
        browserFocused = false;
        browser.setFocus(false);
        java.awt.Component fallback = focusBeforeBrowser;
        if (fallback != null && fallback.isShowing()
                && SwingUtilities.getWindowAncestor(fallback) == windowOf(target)) {
            fallback.requestFocus();
        } else if (target.isFocusable()) {
            target.requestFocus();
        }
    }

    private boolean inBrowser(java.awt.Component component) {
        return browser != null && SwingUtilities.isDescendingFrom(component, browser.getUIComponent());
    }

    private static Rectangle pageBoundsOnScreen(java.awt.Component page) {
        Point origin = page.getLocationOnScreen();
        return new Rectangle(origin.x, origin.y, page.getWidth(), page.getHeight());
    }

    private static Window windowOf(java.awt.Component component) {
        return component instanceof Window window ? window : SwingUtilities.getWindowAncestor(component);
    }

    private void receive(String request) {
        JsonObject message;
        try {
            message = JsonParser.parseString(request).getAsJsonObject();
        } catch (RuntimeException e) {
            log.debug("Ignoring malformed message from misode: {}", request);
            return;
        }
        String type = message.has("type") ? message.get("type").getAsString() : "";
        String text = message.has("text") && !message.get("text").isJsonNull() ? message.get("text").getAsString() : "";
        switch (type) {
            case "ready" -> listener.onPageReady(text);
            case "changed" -> listener.onPageTextChanged(text);
            case "left" -> listener.onPageLeft();
            case "mirror" -> listener.onMirrorState(stamps(text));
            default -> log.debug("Ignoring message from misode: {}", type);
        }
    }

    /** Decodes the page's {@code {path: stamp|null}} report. */
    private static Map<String, String> stamps(String text) {
        Map<String, String> stamps = new HashMap<>();
        try {
            for (Map.Entry<String, JsonElement> entry : JsonParser.parseString(text).getAsJsonObject().entrySet()) {
                JsonElement stamp = entry.getValue();
                stamps.put(entry.getKey(), stamp.isJsonPrimitive() ? stamp.getAsString() : null);
            }
        } catch (RuntimeException e) {
            log.debug("Ignoring malformed mirror state from misode", e);
        }
        return stamps;
    }

    private static void openExternally(String target) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(target));
            }
        } catch (IOException | IllegalArgumentException e) {
            log.info("Could not open {} in the system browser: {}", target, e.getMessage());
        }
    }

    @Override
    public void sendText(String text) {
        if (browser != null) {
            browser.executeJavaScript("window.__intellip && window.__intellip.setText(" + GSON.toJson(text) + ");",
                    browser.getURL(), 0);
        }
    }

    @Override
    public void setMirrorRoot(String rootUri) {
        mirrorRoot = rootUri;
    }

    @Override
    public void sendMirror(PackMirror.Batch batch, PackMirror.Project project, boolean last, boolean reload) {
        if (browser == null) {
            return;
        }
        JsonObject message = new JsonObject();
        JsonArray writes = new JsonArray();
        for (PackMirror.Write write : batch.writes()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("path", write.path());
            entry.addProperty("stamp", write.stamp());
            entry.addProperty("text", write.text());
            writes.add(entry);
        }
        JsonArray deletes = new JsonArray();
        batch.deletes().forEach(deletes::add);
        message.add("writes", writes);
        message.add("deletes", deletes);
        message.addProperty("last", last);
        message.addProperty("reload", reload);
        if (project != null) {
            JsonObject meta = new JsonObject();
            meta.addProperty("name", project.name());
            meta.addProperty("rootUri", project.rootUri());
            meta.addProperty("namespace", project.namespace());
            meta.addProperty("version", project.version());
            message.add("project", meta);
        }
        browser.executeJavaScript("window.__intellip && window.__intellip.mirror(" + GSON.toJson(message) + ");",
                browser.getURL(), 0);
    }

    @Override
    public void applyTheme(Theme newTheme) {
        theme = newTheme == Theme.INTELLIJ ? "light" : "dark";
        notice.setForeground(UIManager.getColor("Actions.Yellow"));
        if (browser != null) {
            browser.executeJavaScript("window.__intellip && window.__intellip.setTheme('" + theme + "');",
                    browser.getURL(), 0);
        }
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String readBridge() {
        try (InputStream in = MisodePanel.class.getResourceAsStream("/misode/bridge.js")) {
            if (in == null) {
                throw new IllegalStateException("/misode/bridge.js is missing");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
