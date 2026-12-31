package com.github.espressopad.views.components.tab;

import javax.swing.*;
import javax.swing.plaf.metal.MetalTabbedPaneUI;
import java.awt.*;
import java.awt.dnd.*;

public class TabDragGestureListener implements DragGestureListener {
    private final DragSourceListener handler = new TabDragSourceListener();

    @Override
    public void dragGestureRecognized(DragGestureEvent e) {
        Component component = e.getComponent();
        if (component instanceof DnDTabbedPane) {
            DnDTabbedPane t = (DnDTabbedPane) component;
            if (t.getTabCount() > 1)
                startDrag(e, t);
        }
    }

    private void startDrag(DragGestureEvent e, DnDTabbedPane tabs) {
        Point tabPt = e.getDragOrigin();
        int idx = tabs.indexAtLocation(tabPt.x, tabPt.y);
        int selIdx = tabs.getSelectedIndex();
        boolean isTabRunsRotated = !(tabs.getUI() instanceof MetalTabbedPaneUI)
                                   && tabs.getTabLayoutPolicy() == JTabbedPane.WRAP_TAB_LAYOUT
                                   && idx != selIdx;
        int dragTabIndex = isTabRunsRotated ? selIdx : idx;

        if (dragTabIndex < 0
            || tabs.isAddTabButton(dragTabIndex)
            || !tabs.isEnabledAt(dragTabIndex)) {
            return;
        }

        tabs.setDragTabIndex(dragTabIndex);
        tabs.initGlassPane(tabPt);
        try {
            e.startDrag(DragSource.DefaultMoveDrop, new TabTransferable(tabs), handler);
        } catch (InvalidDnDOperationException ex) {
            tabs.setDragTabIndex(-1);
            throw new IllegalStateException(ex);
        }
    }
}
