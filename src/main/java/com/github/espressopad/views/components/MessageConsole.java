package com.github.espressopad.views.components;

import com.github.espressopad.io.ConsoleOutputStream;
import org.w3c.dom.Document;
import org.xhtmlrenderer.simple.XHTMLPanel;

import java.awt.Color;

/*
 *  Create a simple console to display text messages.
 *
 *  Messages can be directed here from different sources. Each source can
 *  have its messages displayed in a different color.
 *
 *  Messages can either be appended to the console or inserted as the first
 *  line of the console
 *
 *  You can limit the number of lines to hold in the Document.
 */
public class MessageConsole {
    private final XHTMLPanel xhtmlPanel;
    private final Document document;

    public XHTMLPanel getXhtmlPanel() {
        return this.xhtmlPanel;
    }

    public Document getDocument() {
        return this.document;
    }


    /*
     *	Use the text component specified as a simply console to display
     *  text messages.
     *
     *  The messages can either be appended to the end of the console or
     *  inserted as the first line of the console.
     */
    public MessageConsole(XHTMLPanel xhtmlPanel) {
        this.xhtmlPanel = xhtmlPanel;
        this.document = xhtmlPanel.getDocument();
    }

    /*
     *  Redirect the output from the standard output to the console
     *  using the default text color and null PrintStream
     */
    public ConsoleOutputStream redirectOut() {
        return this.redirectOut(null);
    }

    /*
     *  Redirect the output from the standard output to the console
     *  using the specified color and PrintStream. When a PrintStream
     *  is specified the message will be added to the Document before
     *  it is also written to the PrintStream.
     */
    public ConsoleOutputStream redirectOut(Color textColor) {
        return new ConsoleOutputStream(this, textColor);
    }

    /*
     *  Redirect the output from the standard error to the console
     *  using the default text color and null PrintStream
     */
    public ConsoleOutputStream redirectErr() {
        return this.redirectErr(null);
    }

    /*
     *  Redirect the output from the standard error to the console
     *  using the specified color and PrintStream. When a PrintStream
     *  is specified the message will be added to the Document before
     *  it is also written to the PrintStream.
     */
    public ConsoleOutputStream redirectErr(Color textColor) {
        return new ConsoleOutputStream(this, textColor);
    }
}
