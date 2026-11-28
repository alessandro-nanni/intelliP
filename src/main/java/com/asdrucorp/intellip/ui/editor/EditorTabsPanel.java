package com.asdrucorp.intellip.ui.editor;

import com.asdrucorp.intellip.presenter.EditorTabsView;
import com.asdrucorp.intellip.presenter.EditorView;
import com.asdrucorp.intellip.presenter.Theme;
import com.asdrucorp.intellip.ui.explorer.FileTypeIcons;
import com.formdev.flatlaf.FlatClientProperties;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.AWTEvent;
import java.awt.CardLayout;
import java.awt.EventQueue;
import java.awt.GridBagLayout;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * The editor area: a JetBrains-style tab strip ({@link #tabStrip()}, laid out by the frame above the editors) and one
 * {@link EditorPanel} per tab, of which the selected one shows. The tabs carry no content of their own, so the frame can
 * put misode next to the editors and keep it across tab switches. Passive: tab clicks, close buttons, middle clicks and
 * the tab menu go to the listener; the presenter decides which tabs exist and which is selected.
 */
@Component
@Lazy
public class EditorTabsPanel extends JPanel implements EditorTabsView {

    private static final String EMPTY = "empty";

    private final CardLayout cards = new CardLayout();
    private final JTabbedPane strip = new JTabbedPane();
    /** The editors in tab order. */
    private final List<EditorPanel> editors = new ArrayList<>();
    private final JPanel empty = new JPanel(new GridBagLayout());
    private final JLabel emptyTitle = new JLabel("No files are open");
    private final JLabel emptyHint = new JLabel("Open a file from the Project view (Alt+1)");
    private Theme theme;
    private int created;
    /** Set while the presenter changes the tabs, whose selection events are not the user's. */
    private boolean updating;

    private Listener listener = new Listener() {
        @Override
        public void onTabSelected(EditorView editor) {
        }

        @Override
        public void onTabCloseRequested(EditorView editor) {
        }

        @Override
        public void onCloseOthersRequested(EditorView editor) {
        }

        @Override
        public void onCloseAllRequested() {
        }
    };

    public EditorTabsPanel() {
        setLayout(cards);
        JPanel message = new JPanel();
        message.setOpaque(false);
        message.setLayout(new BoxLayout(message, BoxLayout.Y_AXIS));
        emptyTitle.putClientProperty(FlatClientProperties.STYLE_CLASS, "h3");
        emptyTitle.setAlignmentX(CENTER_ALIGNMENT);
        emptyHint.setAlignmentX(CENTER_ALIGNMENT);
        emptyHint.setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0));
        message.add(emptyTitle);
        message.add(emptyHint);
        empty.add(message);
        add(empty, EMPTY);

        strip.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        strip.setFocusable(false);
        strip.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_TYPE, FlatClientProperties.TABBED_PANE_TAB_TYPE_UNDERLINED);
        strip.putClientProperty(FlatClientProperties.TABBED_PANE_SHOW_CONTENT_SEPARATOR, true);
        strip.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_CLOSABLE, true);
        strip.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_CLOSE_TOOLTIPTEXT, "Close. Alt-Click to Close Others");
        strip.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_CLOSE_CALLBACK,
                (BiConsumer<JTabbedPane, Integer>) (pane, index) -> {
                    AWTEvent event = EventQueue.getCurrentEvent();
                    if (event instanceof MouseEvent mouse && mouse.isAltDown()) {
                        listener.onCloseOthersRequested(editors.get(index));
                    } else {
                        listener.onTabCloseRequested(editors.get(index));
                    }
                });
        strip.addChangeListener(_ -> {
            int index = strip.getSelectedIndex();
            if (updating || index < 0) {
                return;
            }
            EditorPanel editor = editors.get(index);
            show(editor);
            listener.onTabSelected(editor);
            SwingUtilities.invokeLater(editor::requestFocusInWindow);
        });
        strip.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                popup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (popup(e)) {
                    return;
                }
                int index = strip.indexAtLocation(e.getX(), e.getY());
                if (SwingUtilities.isMiddleMouseButton(e) && index >= 0) {
                    listener.onTabCloseRequested(editors.get(index));
                }
            }
        });
    }

    /** Shows the tab menu (Close, Close Other Tabs, Close All Tabs) for a popup trigger on a tab. */
    private boolean popup(MouseEvent e) {
        int index = strip.indexAtLocation(e.getX(), e.getY());
        if (!e.isPopupTrigger() || index < 0) {
            return false;
        }
        EditorPanel editor = editors.get(index);
        JPopupMenu menu = new JPopupMenu();
        JMenuItem close = new JMenuItem("Close");
        close.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_F4, KeyEvent.CTRL_DOWN_MASK));
        close.addActionListener(_ -> listener.onTabCloseRequested(editor));
        JMenuItem others = new JMenuItem("Close Other Tabs");
        others.setEnabled(editors.size() > 1);
        others.addActionListener(_ -> listener.onCloseOthersRequested(editor));
        JMenuItem all = new JMenuItem("Close All Tabs");
        all.addActionListener(_ -> listener.onCloseAllRequested());
        menu.add(close);
        menu.add(others);
        menu.add(all);
        menu.show(strip, e.getX(), e.getY());
        return true;
    }

    /** The tab strip, laid out by the frame above the editor area. */
    public JComponent tabStrip() {
        return strip;
    }

    /** Asks to close the selected tab (Ctrl+F4). */
    public void closeSelected() {
        int index = strip.getSelectedIndex();
        if (index >= 0) {
            listener.onTabCloseRequested(editors.get(index));
        }
    }

    /** Selects the tab {@code delta} places right of the selected one, wrapping around (Alt+Right / Alt+Left). */
    public void selectAdjacent(int delta) {
        int count = editors.size();
        int index = strip.getSelectedIndex();
        if (count > 1 && index >= 0) {
            strip.setSelectedIndex(Math.floorMod(index + delta, count));
        }
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public EditorView addTab(int index, String name, String tooltip) {
        EditorPanel editor = new EditorPanel();
        editor.setName("editor-" + ++created);
        if (theme != null) {
            editor.applyTheme(theme);
        }
        add(editor, editor.getName());
        editors.add(index, editor);
        updating = true;
        try {
            strip.insertTab(name, FileTypeIcons.forName(name), null, tooltip, index);
        } finally {
            updating = false;
        }
        return editor;
    }

    @Override
    public void setTab(EditorView editor, String name, String tooltip, boolean deleted) {
        int index = editors.indexOf(editor);
        if (index < 0) {
            return;
        }
        strip.setTitleAt(index, deleted ? name + " (deleted)" : name);
        strip.setIconAt(index, FileTypeIcons.forName(name));
        strip.setToolTipTextAt(index, deleted && tooltip != null ? tooltip + " (deleted)" : tooltip);
        strip.setForegroundAt(index, deleted ? UIManager.getColor("Label.disabledForeground") : null);
    }

    @Override
    public void selectTab(EditorView editor) {
        int index = editors.indexOf(editor);
        if (index < 0) {
            return;
        }
        updating = true;
        try {
            strip.setSelectedIndex(index);
        } finally {
            updating = false;
        }
        show(editors.get(index));
    }

    @Override
    public void closeTab(EditorView editor) {
        int index = editors.indexOf(editor);
        if (index < 0) {
            return;
        }
        EditorPanel panel = editors.remove(index);
        updating = true;
        try {
            strip.removeTabAt(index);
        } finally {
            updating = false;
        }
        remove(panel);
        panel.dispose();
        if (editors.isEmpty()) {
            cards.show(this, EMPTY);
        }
        revalidate();
        repaint();
    }

    private void show(EditorPanel editor) {
        cards.show(this, editor.getName());
    }

    /** Colors every editor, and the ones opened later, for {@code newTheme}. */
    public void applyTheme(Theme newTheme) {
        theme = newTheme;
        editors.forEach(editor -> editor.applyTheme(newTheme));
        empty.setBackground(EditorTheme.background(newTheme));
        emptyTitle.setForeground(EditorTheme.dimForeground(newTheme));
        emptyHint.setForeground(EditorTheme.dimForeground(newTheme));
    }

    /** Focuses the selected tab's editor. */
    @Override
    public boolean requestFocusInWindow() {
        int index = strip.getSelectedIndex();
        return index >= 0 && editors.get(index).requestFocusInWindow();
    }
}
