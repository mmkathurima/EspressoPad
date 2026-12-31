package com.github.espressopad.io;

import com.github.espressopad.runtime.Dump;
import com.github.espressopad.views.components.MessageConsole;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xhtmlrenderer.simple.XHTMLPanel;
import org.xhtmlrenderer.simple.extend.XhtmlNamespaceHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import javax.swing.Timer;
import javax.swing.*;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.awt.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Shows a script's output in the result pane, in the given colour. Text is shown as is; blocks
 * produced by {@link Dump} are shown as HTML. The document is only changed on the event thread,
 * and repaints are batched so that a chatty script cannot freeze the window.
 */
public class ConsoleOutputStream extends ByteArrayOutputStream {
    private static final int MAX_CHARACTERS = 1_000_000;
    private static final int REFRESH_MILLIS = 150;

    private final Document document;
    private final MessageConsole messageConsole;
    private final String style;
    private final CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE);
    /** Decoded output not yet split into segments, such as half of a dump block. */
    private final StringBuilder decoded = new StringBuilder();
    private final List<Segment> pending = new ArrayList<>();
    private int accepted;
    private boolean scheduled;
    private Element div; // event thread only

    public ConsoleOutputStream(MessageConsole messageConsole, Color textColor) {
        this.messageConsole = messageConsole;
        this.document = messageConsole.getDocument();
        String css = "white-space: pre-wrap;";
        if (textColor != null)
            css += String.format(" color: #%02X%02X%02X;", textColor.getRed(), textColor.getGreen(), textColor.getBlue());
        this.style = css;
    }

    @Override
    public synchronized void flush() {
        byte[] bytes = this.toByteArray();
        if (bytes.length == 0) return;

        ByteBuffer in = ByteBuffer.wrap(bytes);
        CharBuffer out = CharBuffer.allocate(bytes.length);
        this.decoder.decode(in, out, false);
        this.decoded.append(out.flip());
        // Keep any incomplete trailing multi-byte character for the next flush.
        this.reset();
        this.write(bytes, in.position(), in.remaining());

        this.split(false);
        if (!this.pending.isEmpty() && !this.scheduled) {
            this.scheduled = true;
            SwingUtilities.invokeLater(() -> {
                Timer timer = new Timer(REFRESH_MILLIS, event -> this.render());
                timer.setRepeats(false);
                timer.start();
            });
        }
    }

    @Override
    public synchronized void close() {
        this.flush();
        this.split(true);
        SwingUtilities.invokeLater(this::render);
    }

    private void split(boolean finished) {
        while (this.decoded.length() > 0) {
            int start = this.decoded.indexOf(String.valueOf(Dump.START));
            if (start != 0) {
                int end = start < 0 ? this.decoded.length() : start;
                this.add(this.decoded.substring(0, end), false);
                this.decoded.delete(0, end);
                continue;
            }
            int end = this.decoded.indexOf(String.valueOf(Dump.END));
            if (end >= 0) {
                this.add(this.decoded.substring(1, end), true);
                this.decoded.delete(0, end + 1);
            } else if (finished || this.decoded.length() > MAX_CHARACTERS) {
                this.decoded.deleteCharAt(0); // not a complete block after all
            } else {
                return;
            }
        }
    }

    private void add(String content, boolean html) {
        if (this.accepted > MAX_CHARACTERS) return;
        this.accepted += content.length();
        if (this.accepted > MAX_CHARACTERS) {
            this.pending.add(new Segment("\n[output truncated]\n", false));
        } else {
            this.pending.add(new Segment(content, html));
        }
    }

    private void render() {
        List<Segment> segments;
        synchronized (this) {
            segments = new ArrayList<>(this.pending);
            this.pending.clear();
            this.scheduled = false;
        }
        if (segments.isEmpty()) return;

        Node body = this.document.getElementsByTagName("body").item(0);
        for (Segment segment : segments) {
            // A new block whenever the other stream wrote in between keeps output in order.
            if (this.div == null || body.getLastChild() != this.div) {
                this.div = this.document.createElement("div");
                this.div.setAttribute("style", this.style);
                body.appendChild(this.div);
            }
            Node node = segment.html ? this.parse(segment.content) : null;
            this.div.appendChild(node != null ? node : this.document.createTextNode(segment.content));
        }
        XHTMLPanel resultView = this.messageConsole.getXhtmlPanel();
        resultView.setDocument(this.document, null, new XhtmlNamespaceHandler());
        resultView.revalidate();
        resultView.repaint();
    }

    private Node parse(String html) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            // Script output is untrusted input: no doctypes, so no external entities.
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Document fragment = factory.newDocumentBuilder().parse(new InputSource(new StringReader(html)));
            return this.document.importNode(fragment.getDocumentElement(), true);
        } catch (ParserConfigurationException | SAXException | IOException e) {
            return null; // shown as text instead
        }
    }

    private static final class Segment {
        private final String content;
        private final boolean html;

        Segment(String content, boolean html) {
            this.content = content;
            this.html = html;
        }
    }
}
