package com.asdrucorp.intellip.ui.misode;

import javax.swing.Icon;
import javax.swing.UIManager;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

/** Vector icons for the Text / Split / misode switch, in the JetBrains style. Colors follow the current theme. */
final class MisodeIcons {

    private MisodeIcons() {
    }

    /** Editor only: a page with text lines. */
    static Icon text() {
        return icon(g -> {
            g.draw(new RoundRectangle2D.Float(3.5f, 2.5f, 9, 11, 1.5f, 1.5f));
            g.draw(new Line2D.Float(5.5f, 6, 10.5f, 6));
            g.draw(new Line2D.Float(5.5f, 8.5f, 10.5f, 8.5f));
            g.draw(new Line2D.Float(5.5f, 11, 9, 11));
        });
    }

    /** Editor and misode side by side: two panes divided by a line. */
    static Icon split() {
        return icon(g -> {
            g.draw(new RoundRectangle2D.Float(2, 2.5f, 12, 11, 1.5f, 1.5f));
            g.draw(new Line2D.Float(8, 3, 8, 13));
        });
    }

    /** misode only: a browser window with a title bar. */
    static Icon misode() {
        return icon(g -> {
            g.draw(new RoundRectangle2D.Float(2, 2.5f, 12, 11, 1.5f, 1.5f));
            g.draw(new Line2D.Float(2, 5.5f, 14, 5.5f));
            g.draw(new Rectangle2D.Float(4, 7.5f, 3, 3));
            g.draw(new Line2D.Float(9, 8.5f, 12, 8.5f));
            g.draw(new Line2D.Float(9, 10.5f, 11, 10.5f));
        });
    }

    @FunctionalInterface
    private interface Painter {
        void paint(Graphics2D g);
    }

    private static Icon icon(Painter painter) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics graphics, int x, int y) {
                Graphics2D g = (Graphics2D) graphics.create();
                try {
                    g.translate(x, y);
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                    g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.setColor(color(c));
                    painter.paint(g);
                } finally {
                    g.dispose();
                }
            }

            @Override
            public int getIconWidth() {
                return 16;
            }

            @Override
            public int getIconHeight() {
                return 16;
            }
        };
    }

    private static Color color(Component c) {
        Color color = UIManager.getColor("Actions.Grey");
        if (c != null && !c.isEnabled()) {
            color = UIManager.getColor("Label.disabledForeground");
        }
        if (color != null) {
            return color;
        }
        return c == null ? Color.GRAY : c.getForeground();
    }
}
