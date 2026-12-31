package com.github.espressopad.views.components.tab;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;

public class GhostGlassPane extends JComponent {
    private final DnDTabbedPane tabbedPane;
    private final Rectangle lineRect = new Rectangle();
    private final Color lineColor = new Color(0x00_64_FF);
    private final Point location = new Point();
    private transient BufferedImage draggingGhost;

    protected GhostGlassPane(DnDTabbedPane tabbedPane) {
        super();
        this.tabbedPane = tabbedPane;
        // [JDK-6700748]
        // Cursor flickering during D&D when using CellRendererPane with validation
        // https://bugs.openjdk.org/browse/JDK-6700748
        // setCursor(null);
    }

    public void setTargetRect(int x, int y, int width, int height) {
        lineRect.setBounds(x, y, width, height);
    }

    public void setImage(BufferedImage draggingImage) {
        this.draggingGhost = draggingImage;
    }

    public void setPoint(Point pt) {
        this.location.setLocation(pt);
    }

    @Override
    public boolean isOpaque() {
        return false;
    }

    @Override
    public void setVisible(boolean v) {
        super.setVisible(v);
        if (!v) {
            setTargetRect(0, 0, 0, 0);
            setImage(null);
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, .5f));
        boolean b = tabbedPane.getTabLayoutPolicy() == JTabbedPane.SCROLL_TAB_LAYOUT;
        if (b && tabbedPane.isPaintScrollArea) {
            g2.setPaint(Color.RED);
            g2.fill(tabbedPane.rectBackward);
            g2.fill(tabbedPane.rectForward);
        }
        if (draggingGhost != null) {
            double xx = location.getX() - draggingGhost.getWidth(this) / 2d;
            double yy = location.getY() - draggingGhost.getHeight(this) / 2d;
            g2.drawImage(draggingGhost, (int) xx, (int) yy, this);
        }
        g2.setPaint(lineColor);
        g2.fill(lineRect);
        g2.dispose();
    }

    public DnDTabbedPane getTabbedPane() {
        return tabbedPane;
    }
}
