package com.github.espressopad.views.components.tab;

import javax.swing.*;
import java.awt.*;
import java.awt.dnd.*;
import java.util.Optional;

public class TabDragSourceListener implements DragSourceListener {
    @Override
    public void dragEnter(DragSourceDragEvent e) {
        e.getDragSourceContext().setCursor(DragSource.DefaultMoveDrop);
    }

    @Override
    public void dragExit(DragSourceEvent e) {
        e.getDragSourceContext().setCursor(DragSource.DefaultMoveNoDrop);
        // glassPane.setTargetRect(0, 0, 0, 0);
        // glassPane.setPoint(new Point(-1000, -1000));
        // glassPane.repaint();
    }

    @Override
    public void dragOver(DragSourceDragEvent e) {
        // Point glassPt = e.getLocation();
        // JComponent glassPane = (JComponent) e.getDragSourceContext();
        // SwingUtilities.convertPointFromScreen(glassPt, glassPane);
        // int targetIdx = getTargetTabIndex(glassPt);
        // if (getTabAreaBounds().contains(glassPt) && targetIdx >= 0
        //     && targetIdx != dragTabIndex && targetIdx != dragTabIndex + 1) {
        //   e.getDragSourceContext().setCursor(DragSource.DefaultMoveDrop);
        //   glassPane.setCursor(DragSource.DefaultMoveDrop);
        // } else {
        //   e.getDragSourceContext().setCursor(DragSource.DefaultMoveNoDrop);
        //   glassPane.setCursor(DragSource.DefaultMoveNoDrop);
        // }
    }

    @Override
    public void dragDropEnd(DragSourceDropEvent e) {
        // System.out.println("dragDropEnd");
        // dragTabIndex = -1;
        // glassPane.setVisible(false);
        Component c = e.getDragSourceContext().getComponent();
        if (c instanceof DnDTabbedPane) {
            DnDTabbedPane tabs = (DnDTabbedPane) c;
            tabs.setDragTabIndex(-1);
        }
        if (c instanceof JComponent) {
            JRootPane rp = ((JComponent) c).getRootPane();
            Optional.ofNullable(rp.getGlassPane()).ifPresent(gp -> gp.setVisible(false));
        }
    }

    @Override
    public void dropActionChanged(DragSourceDragEvent e) {
        /* not needed */
    }
}
