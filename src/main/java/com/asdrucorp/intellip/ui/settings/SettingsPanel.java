package com.asdrucorp.intellip.ui.settings;

import com.asdrucorp.intellip.presenter.SettingsView;
import com.asdrucorp.intellip.presenter.Theme;
import com.formdev.flatlaf.FlatClientProperties;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

/**
 * The Settings tab, opened from the gear icon at the right of the title bar. Passive: it shows the values it is told
 * and reports every change to the listener as the user makes it; there is no Apply button, changes take effect at once.
 */
@Component
@Lazy
public class SettingsPanel extends JPanel implements SettingsView {

    private final JComboBox<Theme> theme = new JComboBox<>(new Theme[]{Theme.DARCULA, Theme.INTELLIJ_DARK, Theme.INTELLIJ});
    private final SpinnerNumberModel indentModel = new SpinnerNumberModel(18, 0, 100, 1);
    private final JSpinner treeIndent = new JSpinner(indentModel);
    private final JCheckBox wordWrap = new JCheckBox("Soft-wrap long lines");
    private final JButton reset = new JButton("Restore Defaults");
    private final JPanel form = new JPanel(new GridBagLayout());
    private int row;
    /** Set while the presenter fills the controls, whose events are not the user's. */
    private boolean updating;
    private Runnable openHandler = () -> { };

    private Listener listener = new Listener() {
        @Override
        public void onThemeChanged(Theme theme) {
        }

        @Override
        public void onTreeIndentChanged(int treeIndent) {
        }

        @Override
        public void onWordWrapChanged(boolean wordWrap) {
        }

        @Override
        public void onResetRequested() {
        }
    };

    public SettingsPanel() {
        super(new BorderLayout());
        theme.setRenderer(new DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                                   boolean selected, boolean focused) {
                super.getListCellRendererComponent(list, value, index, selected, focused);
                if (value instanceof Theme t) {
                    setText(t.displayName());
                }
                return this;
            }
        });
        theme.addActionListener(_ -> {
            if (!updating && theme.getSelectedItem() instanceof Theme selected) {
                listener.onThemeChanged(selected);
            }
        });
        treeIndent.addChangeListener(_ -> {
            if (!updating) {
                listener.onTreeIndentChanged(((Number) treeIndent.getValue()).intValue());
            }
        });
        ((JSpinner.DefaultEditor) treeIndent.getEditor()).getTextField().setColumns(3);
        wordWrap.addActionListener(_ -> {
            if (!updating) {
                listener.onWordWrapChanged(wordWrap.isSelected());
            }
        });
        reset.addActionListener(_ -> listener.onResetRequested());

        form.setBorder(BorderFactory.createEmptyBorder(16, 24, 24, 24));
        JLabel title = new JLabel("Settings");
        title.putClientProperty(FlatClientProperties.STYLE_CLASS, "h2");
        addFull(title, 0);

        section("Appearance");
        field("Theme:", theme, null);
        field("Project tree indent:", treeIndent, "pixels per level");

        section("Editor");
        addFull(wordWrap, 0);
        JLabel wrapHint = hint("Long lines wrap at the window's edge instead of scrolling sideways.");
        wrapHint.setBorder(BorderFactory.createEmptyBorder(0, 24, 0, 0));
        addFull(wrapHint, 2);

        GridBagConstraints buttons = constraints(0);
        buttons.gridy = row++;
        buttons.insets = new Insets(24, 0, 0, 0);
        buttons.anchor = GridBagConstraints.LINE_START;
        buttons.gridwidth = 3;
        form.add(reset, buttons);
        GridBagConstraints filler = constraints(0);
        filler.gridy = row++;
        filler.weighty = 1;
        filler.gridwidth = 3;
        form.add(new JPanel() {
            {
                setOpaque(false);
            }
        }, filler);

        JPanel holder = new JPanel(new BorderLayout());
        holder.add(form, BorderLayout.WEST);
        JScrollPane scroll = new JScrollPane(holder);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);
    }

    private static GridBagConstraints constraints(int x) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = x;
        c.anchor = GridBagConstraints.LINE_START;
        return c;
    }

    private void addFull(java.awt.Component component, int top) {
        GridBagConstraints c = constraints(0);
        c.gridy = row++;
        c.gridwidth = 3;
        c.insets = new Insets(top, 0, 0, 0);
        form.add(component, c);
    }

    /** A JetBrains-style group title: bold text followed by a line. */
    private void section(String text) {
        JPanel header = new JPanel(new GridBagLayout());
        header.setOpaque(false);
        JLabel label = new JLabel(text);
        label.putClientProperty(FlatClientProperties.STYLE, "font: bold");
        GridBagConstraints c = new GridBagConstraints();
        header.add(label, c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 8, 0, 0);
        header.add(new JSeparator(), c);
        GridBagConstraints h = constraints(0);
        h.gridy = row++;
        h.gridwidth = 3;
        h.fill = GridBagConstraints.HORIZONTAL;
        h.insets = new Insets(20, 0, 8, 0);
        form.add(header, h);
    }

    private void field(String text, java.awt.Component control, String unit) {
        JLabel label = new JLabel(text);
        label.setLabelFor(control);
        GridBagConstraints l = constraints(0);
        l.gridy = row;
        l.insets = new Insets(4, 20, 4, 12);
        form.add(label, l);
        GridBagConstraints f = constraints(1);
        f.gridy = row;
        f.insets = new Insets(4, 0, 4, 0);
        form.add(control, f);
        if (unit != null) {
            GridBagConstraints u = constraints(2);
            u.gridy = row;
            u.insets = new Insets(4, 8, 4, 0);
            form.add(hint(unit), u);
        }
        row++;
    }

    private static JLabel hint(String text) {
        JLabel label = new JLabel(text);
        label.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        label.putClientProperty(FlatClientProperties.STYLE, "foreground: $Label.disabledForeground");
        return label;
    }

    /** Told to show the Settings tab; set by the frame, which lays it out. */
    public void setOpenHandler(Runnable handler) {
        this.openHandler = handler;
    }

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void showValues(Values values) {
        updating = true;
        try {
            theme.setSelectedItem(values.theme());
            treeIndent.setValue(values.treeIndent());
            wordWrap.setSelected(values.wordWrap());
        } finally {
            updating = false;
        }
    }

    @Override
    public void setTreeIndentRange(int min, int max) {
        updating = true;
        try {
            indentModel.setMinimum(min);
            indentModel.setMaximum(max);
        } finally {
            updating = false;
        }
    }

    @Override
    public void open() {
        openHandler.run();
    }
}
