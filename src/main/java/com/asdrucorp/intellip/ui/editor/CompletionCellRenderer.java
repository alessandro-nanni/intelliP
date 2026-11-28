package com.asdrucorp.intellip.ui.editor;

import com.asdrucorp.intellip.language.CompletionItem;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.ListCellRenderer;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

/** JetBrains-style completion row: a kind badge, the label, and a dimmed detail on the right. */
public final class CompletionCellRenderer extends JPanel implements ListCellRenderer<Object> {

    private final Badge badge = new Badge();
    private final JLabel label = new JLabel();
    private final JLabel detail = new JLabel();

    public CompletionCellRenderer() {
        super(new BorderLayout(8, 0));
        setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 10));
        add(badge, BorderLayout.WEST);
        add(label, BorderLayout.CENTER);
        add(detail, BorderLayout.EAST);
    }

    @Override
    public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                  boolean focused) {
        Font font = EditorTheme.editorFont().deriveFont(13f);
        label.setFont(font);
        detail.setFont(font.deriveFont(12f));
        Color background = selected ? UIManager.getColor("List.selectionBackground") : list.getBackground();
        Color foreground = selected ? UIManager.getColor("List.selectionForeground") : list.getForeground();
        setBackground(background);
        label.setForeground(foreground);
        detail.setForeground(selected ? foreground : UIManager.getColor("Label.disabledForeground"));

        if (value instanceof McFunctionCompletionProvider.McCompletion completion) {
            CompletionItem item = completion.item();
            label.setText(item.label());
            detail.setText(item.detail());
            badge.kind = item.kind();
        } else {
            label.setText(String.valueOf(value));
            detail.setText("");
            badge.kind = CompletionItem.Kind.VALUE;
        }
        return this;
    }

    private static final class Badge extends JPanel {
        private CompletionItem.Kind kind = CompletionItem.Kind.VALUE;

        Badge() {
            setOpaque(false);
            setPreferredSize(new Dimension(16, 16));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int size = 14;
            int y = (getHeight() - size) / 2;
            String letter;
            Color color;
            switch (kind) {
                case COMMAND -> { letter = "c"; color = new Color(0xCC7832); }
                case LITERAL -> { letter = "l"; color = new Color(0x9876AA); }
                default -> { letter = "v"; color = new Color(0x3592C4); }
            }
            g2.setColor(color);
            g2.fillOval(1, y, size, size);
            g2.setColor(Color.WHITE);
            g2.setFont(getFont().deriveFont(Font.BOLD, 10f));
            int w = g2.getFontMetrics().stringWidth(letter);
            g2.drawString(letter, 1 + (size - w) / 2f, y + size - 4);
            g2.dispose();
        }
    }
}
