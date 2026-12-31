package com.github.espressopad.views.components.tab;

import javax.swing.*;
import java.awt.*;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DragSource;
import java.awt.dnd.DropTarget;
import java.awt.image.BufferedImage;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.IntStream;

public class DnDTabbedPane extends JTabbedPane {
    private static final int LINE_SIZE = 3;
    private static final int RWH = 20;
    private static final int BUTTON_SIZE = 30; // XXX 30 is magic number of scroll button size
    // For Debug: >>>
    protected boolean hasGhost = true;
    protected boolean isPaintScrollArea = true;
    // <<<
    protected Rectangle rectBackward = new Rectangle();
    protected Rectangle rectForward = new Rectangle();
    private final GhostGlassPane glassPane = new GhostGlassPane(this);
    private int dragTabIndex = -1;
    public static final String ADD_TAB_BUTTON = "DnDTabbedPane.addTabButton";

    public DnDTabbedPane() {
        super();
        glassPane.setName("GlassPane");
        new DropTarget(
                glassPane, DnDConstants.ACTION_COPY_OR_MOVE, new TabDropTargetListener(), true);
        DragSource.getDefaultDragSource().createDefaultDragGestureRecognizer(
                this, DnDConstants.ACTION_COPY_OR_MOVE, new TabDragGestureListener());
    }

    public int getDragTabIndex() {
        return dragTabIndex;
    }

    public void setDragTabIndex(int dragTabIdx) {
        this.dragTabIndex = dragTabIdx;
    }

    public boolean isDragging() {
        return this.dragTabIndex >= 0;
    }

    // ...
    public boolean isAddTabButton(int index) {
        if (index < 0 || index >= getTabCount()) return false;
        Component c = getComponentAt(index);
        return c instanceof JComponent
               && Boolean.TRUE.equals(((JComponent) c).getClientProperty(ADD_TAB_BUTTON));
    }

    private void clickArrowButton(String actionKey) {
        JButton forwardButton = null;
        JButton backwardButton = null;
        for (Component c : getComponents()) {
            if (c instanceof JButton) {
                if (Objects.isNull(forwardButton)) {
                    forwardButton = (JButton) c;
                } else {
                    backwardButton = (JButton) c;
                    break;
                }
            }
        }
        JButton b = "scrollTabsForwardAction".equals(actionKey) ? forwardButton : backwardButton;
        Optional.ofNullable(b)
                .filter(JButton::isEnabled)
                .ifPresent(JButton::doClick);

        // // ArrayIndexOutOfBoundsException
        // Optional.ofNullable(getActionMap())
        //   .map(am -> am.get(actionKey))
        //   .filter(Action::isEnabled)
        //   .ifPresent(a -> a.actionPerformed(
        //       new ActionEvent(this, ACTION_PERFORMED, null, 0, 0)));
        // // ActionMap map = getActionMap();
        // // if (Objects.nonNull(map)) {
        // //   Action action = map.get(actionKey);
        // //   if (Objects.nonNull(action) && action.isEnabled()) {
        // //     action.actionPerformed(new ActionEvent(this, ACTION_PERFORMED, null, 0, 0));
        // //   }
        // // }
    }

    public void autoScrollTest(Point glassPt) {
        Rectangle r = getTabAreaBounds();
        int size = RWH + BUTTON_SIZE;
        if (isTopBottomTabPlacement(getTabPlacement())) {
            rectBackward.setBounds(r.x, r.y, RWH, r.height);
            rectForward.setBounds(r.x + r.width - size, r.y, size, r.height);
        } else {
            rectBackward.setBounds(r.x, r.y, r.width, RWH);
            rectForward.setBounds(r.x, r.y + r.height - size, r.width, size);
        }
        rectBackward = SwingUtilities.convertRectangle(getParent(), rectBackward, glassPane);
        rectForward = SwingUtilities.convertRectangle(getParent(), rectForward, glassPane);
        if (rectBackward.contains(glassPt)) {
            clickArrowButton("scrollTabsBackwardAction");
        } else if (rectForward.contains(glassPt)) {
            clickArrowButton("scrollTabsForwardAction");
        }
    }

    protected int getTargetTabIndex(Point glassPt) {
        Point tabPt = SwingUtilities.convertPoint(glassPane, glassPt, this);
        int count = getTabCount();
        int last = count - 1;
        // Never drop after the add-tab button.
        if (last >= 0 && isAddTabButton(last) && count > 1) {
            last--;
        }
        return IntStream.range(0, last + 1)
                .filter(i -> getBoundsAt(i).contains(tabPt))
                .map(i -> isFirstHalf(getBoundsAt(i), tabPt) ? i : i + 1)
                .findFirst()
                .orElse(last + 1);
    }

    // Test whether the point is in the first half of the tab:
    // the left half for TOP/BOTTOM, the upper half for LEFT/RIGHT.
    private boolean isFirstHalf(Rectangle r, Point pt) {
        return isTopBottomTabPlacement(getTabPlacement())
                ? pt.getX() <= r.getCenterX()
                : pt.getY() <= r.getCenterY();
    }

    protected void convertTab(int prev, int next) {
        if (next >= 0 && prev != next) {
            final Component cmp = getComponentAt(prev);
            final Component tab = getTabComponentAt(prev);
            final String title = getTitleAt(prev);
            final Icon icon = getIconAt(prev);
            final String tip = getToolTipTextAt(prev);
            final boolean isEnabled = isEnabledAt(prev);
            int tgtIndex = prev > next ? next : next - 1;
            remove(prev);
            insertTab(title, icon, cmp, tip, tgtIndex);
            setEnabledAt(tgtIndex, isEnabled);
            // When you drag and drop a disabled tab, it finishes enabled and selected.
            // pointed out by dlorde
            if (isEnabled) {
                setSelectedIndex(tgtIndex);
            }
            // I have a component in all tabs (JLabel with an X to close the tab)
            // and when I move a tab the component disappear.
            // pointed out by Daniel Dario Morales Salas
            setTabComponentAt(tgtIndex, tab);
        }
    }

    protected void initTargetLine(int next) {
        boolean isSideNeighbor = next < 0 || dragTabIndex == next || next - dragTabIndex == 1;
        if (isSideNeighbor) {
            glassPane.setTargetRect(0, 0, 0, 0);
        } else {
            Optional.ofNullable(getBoundsAt(Math.max(0, next - 1))).ifPresent(rect -> {
                Rectangle r = SwingUtilities.convertRectangle(this, rect, glassPane);
                int a = Math.min(next, 1); // a = (next == 0) ? 0 : 1;
                if (isTopBottomTabPlacement(getTabPlacement())) {
                    glassPane.setTargetRect(r.x + r.width * a - LINE_SIZE / 2, r.y, LINE_SIZE, r.height);
                } else {
                    glassPane.setTargetRect(r.x, r.y + r.height * a - LINE_SIZE / 2, r.width, LINE_SIZE);
                }
            });
        }
    }

    protected void initGlassPane(Point tabPt) {
        getRootPane().setGlassPane(glassPane);
        if (hasGhost) {
            Component c = getTabComponentAt(dragTabIndex);
            Component copy = Optional.ofNullable(c).orElseGet(() -> {
                String title = getTitleAt(dragTabIndex);
                Icon icon = getIconAt(dragTabIndex);
                JLabel label = new JLabel(title, icon, LEADING); // Nimbus?
                label.setIconTextGap(UIManager.getInt("TabbedPane.textIconGap"));
                return label;
            });
            Dimension d = copy.getPreferredSize();
            BufferedImage image = new BufferedImage(d.width, d.height, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = image.createGraphics();
            SwingUtilities.paintComponent(g2, copy, glassPane, 0, 0, d.width, d.height);
            g2.dispose();
            glassPane.setImage(image);
            if (c != null) {
                // https://github.com/aterai/java-swing-tips/issues/11
                // SwingUtilities.paintComponent(...) method adds a tab component to the GlassPane
                // to draw the tab, and the tab component being dragged is removed from the tab.
                // Therefore, the tab component needs to be re-configured.
                setTabComponentAt(dragTabIndex, c);
            }
            // Rectangle rect = getBoundsAt(dragTabIndex);
            // BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            // Graphics2D g2 = image.createGraphics();
            // paint(g2);
            // g2.dispose();
            // if (rect.x < 0) {
            //   rect.translate(-rect.x, 0);
            // }
            // if (rect.y < 0) {
            //   rect.translate(0, -rect.y);
            // }
            // if (rect.x + rect.width > image.getWidth()) {
            //   rect.width = image.getWidth() - rect.x;
            // }
            // if (rect.y + rect.height > image.getHeight()) {
            //   rect.height = image.getHeight() - rect.y;
            // }
            // glassPane.setImage(image.getSubimage(rect.x, rect.y, rect.width, rect.height));
            // // rect.x = Math.max(0, rect.x); // rect.x < 0 ? 0 : rect.x;
            // // rect.y = Math.max(0, rect.y); // rect.y < 0 ? 0 : rect.y;
            // // image = image.getSubimage(rect.x, rect.y, rect.width, rect.height);
            // // glassPane.setImage(image);
        }
        Point glassPt = SwingUtilities.convertPoint(this, tabPt, glassPane);
        glassPane.setPoint(glassPt);
        glassPane.setVisible(true);
    }

    protected Rectangle getTabAreaBounds() {
        Rectangle tabbedRect = getBounds();
        // XXX: Rectangle compRect = getSelectedComponent().getBounds();
        // pointed out by daryl. NullPointerException: i.e. addTab("Tab", null)
        // Component comp = getSelectedComponent();
        // int idx = 0;
        // while (Objects.isNull(comp) && idx < getTabCount()) {
        //   comp = getComponentAt(idx++);
        // }

        Rectangle compRect = Optional.ofNullable(getSelectedComponent())
                .map(Component::getBounds)
                .orElseGet(Rectangle::new);
        // // TEST:
        // Rectangle compRect = Optional.ofNullable(getSelectedComponent())
        //   .map(Component::getBounds)
        //   .orElseGet(() -> IntStream.range(0, getTabCount())
        //     .mapToObj(this::getComponentAt)
        //     .map(Component::getBounds)
        //     .findFirst()
        //     .orElseGet(Rectangle::new));
        int tabPlacement = getTabPlacement();
        if (isTopBottomTabPlacement(tabPlacement)) {
            tabbedRect.height -= compRect.height;
            if (tabPlacement == BOTTOM) {
                tabbedRect.y += compRect.y + compRect.height;
            }
        } else {
            tabbedRect.width -= compRect.width;
            if (tabPlacement == RIGHT) {
                tabbedRect.x += compRect.x + compRect.width;
            }
        }
        // if (tabPlacement == TOP) {
        //   tabbedRect.height -= compRect.height;
        // } else if (tabPlacement == BOTTOM) {
        //   tabbedRect.y += compRect.y + compRect.height;
        //   tabbedRect.height -= compRect.height;
        // } else if (tabPlacement == LEFT) {
        //   tabbedRect.width -= compRect.width;
        // } else if (tabPlacement == RIGHT) {
        //   tabbedRect.x += compRect.x + compRect.width;
        //   tabbedRect.width -= compRect.width;
        // }
        tabbedRect.grow(2, 2);
        return tabbedRect;
    }

    public static boolean isTopBottomTabPlacement(int tabPlacement) {
        return tabPlacement == TOP || tabPlacement == BOTTOM;
    }
}
