package com.github.espressopad.views.components;

import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rtextarea.RTextScrollPane;

public class TextEditor extends RSyntaxTextArea {
    private final RTextScrollPane scrollPane;
    private boolean dirty = false;

    public TextEditor() {
        super();
        this.setBracketMatchingEnabled(true);
        this.setCloseCurlyBraces(true);
        this.setAnimateBracketMatching(true);
        this.setPaintMatchedBracketPair(true);
        this.setHighlightCurrentLine(true);
        this.setSyntaxEditingStyle(SYNTAX_STYLE_JAVA);
        this.setCodeFoldingEnabled(true);
        //this.setLineWrap(true);
        this.setMarkOccurrences(true);
        this.setAutoIndentEnabled(true);
        this.scrollPane = new RTextScrollPane(this);
    }

    public RTextScrollPane getScrollPane() {
        return this.scrollPane;
    }

    public boolean isDirty() {
        return this.dirty;
    }

    public void setDirty(boolean dirty) {
        this.dirty = dirty;
    }
}
