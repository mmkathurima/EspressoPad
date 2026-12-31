package com.github.espressopad.views.components.tab;

import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;

public class TabTransferable implements Transferable {
    private static final String NAME = "test";
    private final Component tabbedPane;

    protected TabTransferable(Component tabbedPane) {
        this.tabbedPane = tabbedPane;
    }

    @Override
    public Object getTransferData(DataFlavor flavor) {
        return tabbedPane;
    }

    @Override
    public DataFlavor[] getTransferDataFlavors() {
        return new DataFlavor[]{new DataFlavor(DataFlavor.javaJVMLocalObjectMimeType, NAME)};
    }

    @Override
    public boolean isDataFlavorSupported(DataFlavor flavor) {
        return NAME.equals(flavor.getHumanPresentableName());
    }
}
