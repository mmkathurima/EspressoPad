package com.github.espressopad.syntax;

import org.fife.ui.rsyntaxtextarea.RSyntaxDocument;
import org.fife.ui.rsyntaxtextarea.parser.AbstractParser;
import org.fife.ui.rsyntaxtextarea.parser.DefaultParseResult;
import org.fife.ui.rsyntaxtextarea.parser.DefaultParserNotice;
import org.fife.ui.rsyntaxtextarea.parser.ParseResult;

import javax.swing.text.BadLocationException;

/**
 * Underlines problems in the editor. RSyntaxTextArea runs this shortly after typing pauses
 * and shows the message as a tooltip on the underlined text.
 */
public final class SyntaxNoticeParser extends AbstractParser {
    private final SyntaxChecker checker;

    public SyntaxNoticeParser(SyntaxChecker checker) {
        this.checker = checker;
    }

    @Override
    public ParseResult parse(RSyntaxDocument document, String style) {
        DefaultParseResult result = new DefaultParseResult(this);
        result.setParsedLines(0, document.getDefaultRootElement().getElementCount() - 1);
        try {
            for (Problem problem : this.checker.check(document.getText(0, document.getLength()))) {
                int line = document.getDefaultRootElement().getElementIndex(problem.offset());
                result.addNotice(new DefaultParserNotice(
                        this, problem.message(), line, problem.offset(), problem.length()));
            }
        } catch (BadLocationException e) {
            result.setError(e);
        }
        return result;
    }
}
