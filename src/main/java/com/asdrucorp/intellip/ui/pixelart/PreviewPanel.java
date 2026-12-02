package com.asdrucorp.intellip.ui.pixelart;

import com.asdrucorp.intellip.pixelart.Pixels;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;

/**
 * The image small, as it shows in game: at the largest whole zoom that fits (1× at least), or scaled down smoothly when
 * even 1× is too large. Follows every stroke, so the effect of a change shows while zoomed in on the canvas.
 */
final class PreviewPanel extends JPanel {

    private static final int PICTURE_HEIGHT = 112;

    private final JLabel scaleLabel = new JLabel(" ");
    private final Picture picture = new Picture();

    PreviewPanel() {
        super(new BorderLayout(0, 4));
        setOpaque(false);
        JLabel title = new JLabel("Preview");
        title.putClientProperty(FlatClientProperties.STYLE_CLASS, "h4");
        scaleLabel.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
        scaleLabel.setForeground(UIManager.getColor("Label.disabledForeground"));
        scaleLabel.setHorizontalAlignment(JLabel.RIGHT);
        // Its text changes while painting, so it never needs a layout.
        scaleLabel.setPreferredSize(new Dimension(48, scaleLabel.getPreferredSize().height));
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(title, BorderLayout.WEST);
        header.add(scaleLabel, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
        add(picture, BorderLayout.CENTER);
    }

    /** Too squeezed to show a picture under its title: nothing shows. */
    @Override
    public void paint(Graphics g) {
        if (getHeight() >= 48) {
            super.paint(g);
        }
    }

    /** Gives way first when the side column is short of room, down to nothing. */
    @Override
    public Dimension getMinimumSize() {
        return new Dimension(0, 0);
    }

    void showImage(Pixels pixels) {
        if (picture.image == null || picture.image.getWidth() != pixels.width()
                || picture.image.getHeight() != pixels.height()) {
            picture.image = new BufferedImage(pixels.width(), pixels.height(), BufferedImage.TYPE_INT_ARGB);
        }
        picture.image.setRGB(0, 0, pixels.width(), pixels.height(), pixels.argb(), 0, pixels.width());
        picture.repaint();
    }

    void setColors(Color background, boolean dark) {
        picture.background = background;
        picture.checkerLight = dark ? new Color(0x6B6B6B) : new Color(0xFFFFFF);
        picture.checkerDark = dark ? new Color(0x555555) : new Color(0xD6D6D6);
        picture.repaint();
    }

    private final class Picture extends JComponent {
        BufferedImage image;
        Color background = new Color(0x2B2B2B);
        Color checkerLight = new Color(0x6B6B6B);
        Color checkerDark = new Color(0x555555);

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(100, PICTURE_HEIGHT);
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(1, 0);
        }

        /** The zoom the image is drawn at: whole numbers when it fits at 1×. */
        private double scale() {
            int room = 8;
            double fit = Math.min((getWidth() - room) / (double) image.getWidth(),
                    (getHeight() - room) / (double) image.getHeight());
            return fit >= 1 ? Math.floor(fit) : fit;
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setColor(background);
                g.fillRect(0, 0, getWidth(), getHeight());
                if (image == null || getWidth() <= 8 || getHeight() <= 16) {
                    return;
                }
                double scale = scale();
                int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
                int height = Math.max(1, (int) Math.round(image.getHeight() * scale));
                int x = (getWidth() - width) / 2;
                int y = (getHeight() - height) / 2;
                g.setColor(checkerLight);
                g.fillRect(x, y, width, height);
                g.setColor(checkerDark);
                int cell = 4;
                for (int cy = 0; cy * cell < height; cy++) {
                    for (int cx = (cy + 1) % 2; cx * cell < width; cx += 2) {
                        g.fillRect(x + cx * cell, y + cy * cell, Math.min(cell, width - cx * cell),
                                Math.min(cell, height - cy * cell));
                    }
                }
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, scale >= 1
                        ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR
                        : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(image, new AffineTransform(width / (double) image.getWidth(), 0, 0,
                        height / (double) image.getHeight(), x, y), null);
                String text = scale >= 1 ? (int) scale + "×" : Math.round(scale * 100) + "%";
                if (!text.equals(scaleLabel.getText())) {
                    scaleLabel.setText(text);
                }
            } finally {
                g.dispose();
            }
        }
    }
}
