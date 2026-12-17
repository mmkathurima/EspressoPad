package com.github.espressopad.io;

import com.github.espressopad.views.components.MessageConsole;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xhtmlrenderer.simple.XHTMLPanel;
import org.xhtmlrenderer.simple.extend.XhtmlNamespaceHandler;

import javax.swing.*;
import java.awt.*;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.StandardCharsets;

/*
 *	Class to intercept output from a PrintStream and add it to a Document.
 *  The output can optionally be redirected to a different PrintStream.
 *  The text displayed in the Document can be color coded to indicate
 *  the output source.
 */
public class ConsoleOutputStream extends ByteArrayOutputStream {
    private final Document document;
    private final Element div;
    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    private final CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder();
    private final MessageConsole messageConsole;
    private boolean isAttached = false;

    /*
     *  Specify the option text color and PrintStream
     */
    public ConsoleOutputStream(MessageConsole messageConsole, Color textColor) {
        this.document = messageConsole.getDocument();
        this.div = document.createElement("div");
        String style = "white-space: pre-line;";
        if (textColor != null)
            style += String.format(" color: #%02X%02X%02X;", textColor.getRed(), textColor.getGreen(), textColor.getBlue());
        this.div.setAttribute("style", style);
        this.messageConsole = messageConsole;
    }

    @Override
    public synchronized void write(int b) {
        buffer.write(b);
    }

    @Override
    public synchronized void write(byte[] b, int off, int len) {
        buffer.write(b, off, len);
    }

    @Override
    public synchronized void flush() {
        if (buffer.size() == 0) {
            return;
        }

        byte[] bytes = buffer.toByteArray();
        ByteBuffer in = ByteBuffer.wrap(bytes);
        CharBuffer out = CharBuffer.allocate(bytes.length);

        // Decode as many complete UTF-8 characters as possible
        decoder.decode(in, out, false);
        out.flip();

        if (out.hasRemaining()) {
            if (!isAttached) {
                document.getElementsByTagName("body").item(0).appendChild(div);
                isAttached = true;
            }
            div.appendChild(document.createTextNode(out.toString()));
        }

        // Retain any incomplete trailing multi-byte UTF-8 bytes for the next flush
        buffer.reset();
        if (in.hasRemaining()) {
            buffer.write(bytes, in.position(), in.remaining());
        }
        SwingUtilities.invokeLater(() -> {
            XHTMLPanel resultView = messageConsole.getXhtmlPanel();
            resultView.setDocument(document, null, new XhtmlNamespaceHandler());
            resultView.revalidate();
            resultView.repaint();
        });
    }

    @Override
    public synchronized void close() {
        flush();
        // Flush any final bytes at end-of-stream
        if (buffer.size() > 0) {
            div.appendChild(document.createTextNode(buffer.toString(StandardCharsets.UTF_8)));
            buffer.reset();
        }
    }
}
