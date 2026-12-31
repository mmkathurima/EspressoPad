package com.github.espressopad.models;

import com.github.espressopad.views.components.StatusBar;
import com.github.espressopad.views.components.TextEditor;
import org.xhtmlrenderer.simple.XHTMLPanel;

import javax.swing.*;
import java.nio.file.Path;

public class ViewModel {
    private final JPanel tab;
    private final TextEditor textEditor;
    private final XHTMLPanel resultView;
    private final StatusBar statusBar;
    private Path backingFile;
    private String title;

    public ViewModel(JPanel tab, TextEditor textEditor, XHTMLPanel resultView, StatusBar statusBar, Path backingFile, String title) {
        this.tab = tab;
        this.textEditor = textEditor;
        this.resultView = resultView;
        this.statusBar = statusBar;
        this.backingFile = backingFile;
        this.title = title;
    }

    public JPanel getTab() {
        return this.tab;
    }

    public TextEditor getTextEditor() {
        return this.textEditor;
    }

    public XHTMLPanel getResultView() {
        return this.resultView;
    }

    public StatusBar getStatusBar() {
        return this.statusBar;
    }

    public Path getBackingFile() {
        return this.backingFile;
    }

    public void setBackingFile(Path backingFile) {
        this.backingFile = backingFile;
    }

    public String getTitle() {
        return this.title;
    }

    public void setTitle(String title) {
        this.title = title;
    }
}
