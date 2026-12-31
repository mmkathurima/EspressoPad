package com.github.espressopad.views.components.tab;

import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.dnd.DropTargetDragEvent;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.dnd.DropTargetEvent;
import java.awt.dnd.DropTargetListener;
import java.util.Optional;

public class TabDropTargetListener implements DropTargetListener {
    private static final Point HIDDEN_POINT = new Point(0, -1000);

    private static Optional<GhostGlassPane> getGhostGlassPane(Component c) {
        Class<GhostGlassPane> clz = GhostGlassPane.class;
        return Optional.ofNullable(c).filter(clz::isInstance).map(clz::cast);
    }

    @Override
    public void dragEnter(DropTargetDragEvent e) {
        getGhostGlassPane(e.getDropTargetContext().getComponent()).ifPresent(glassPane -> {
            // DnDTabbedPane tabbedPane = glassPane.tabbedPane;
            Transferable t = e.getTransferable();
            DataFlavor[] f = e.getCurrentDataFlavors();
            if (t.isDataFlavorSupported(f[0])) { // && tabbedPane.dragTabIndex >= 0) {
                e.acceptDrag(e.getDropAction());
            } else {
                e.rejectDrag();
            }
        });
    }

    @Override
    public void dragExit(DropTargetEvent e) {
        // Component c = e.getDropTargetContext().getComponent();
        // System.out.println("DropTargetListener#dragExit: " + c.getName());
        getGhostGlassPane(e.getDropTargetContext().getComponent()).ifPresent(glassPane -> {
            // XXX: glassPane.setVisible(false);
            glassPane.setPoint(HIDDEN_POINT);
            glassPane.setTargetRect(0, 0, 0, 0);
            glassPane.repaint();
        });
    }

    @Override
    public void dropActionChanged(DropTargetDragEvent e) {
        /* not needed */
    }

    @Override
    public void dragOver(DropTargetDragEvent e) {
        Component c = e.getDropTargetContext().getComponent();
        getGhostGlassPane(c).ifPresent(glassPane -> {
            Point glassPt = e.getLocation();
            DnDTabbedPane tabbedPane = glassPane.getTabbedPane();
            tabbedPane.initTargetLine(tabbedPane.getTargetTabIndex(glassPt));
            tabbedPane.autoScrollTest(glassPt);
            glassPane.setPoint(glassPt);
            glassPane.repaint();
        });
    }

    @Override
    public void drop(DropTargetDropEvent e) {
        Component c = e.getDropTargetContext().getComponent();
        getGhostGlassPane(c).ifPresent(glass -> dropTab(e, glass));
    }

    private static void dropTab(DropTargetDropEvent e, GhostGlassPane glassPane) {
        DnDTabbedPane tabbedPane = glassPane.getTabbedPane();
        Transferable t = e.getTransferable();
        DataFlavor[] f = t.getTransferDataFlavors();
        int prev = tabbedPane.getDragTabIndex();
        int next = tabbedPane.getTargetTabIndex(e.getLocation());
        if (t.isDataFlavorSupported(f[0]) && prev != next) {
            tabbedPane.convertTab(prev, next);
            e.dropComplete(true);
        } else {
            e.dropComplete(false);
        }
        glassPane.setVisible(false);
        // tabbedPane.dragTabIndex = -1;
    }
}
