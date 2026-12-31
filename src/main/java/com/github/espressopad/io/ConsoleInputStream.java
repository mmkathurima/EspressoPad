package com.github.espressopad.io;

import com.github.espressopad.views.components.StatusBar;

import javax.swing.*;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.ResourceBundle;

/** Script input typed into a dialog, one line at a time. Cancelling the dialog ends the input. */
public class ConsoleInputStream extends InputStream {
    private final StatusBar statusBar;
    private final ResourceBundle resourceBundle = ResourceBundle.getBundle("messages", Locale.getDefault());
    private byte[] line = new byte[0];
    private int position;

    public ConsoleInputStream(StatusBar statusBar) {
        this.statusBar = statusBar;
    }

    @Override
    public synchronized int read() {
        if (this.position == this.line.length && !this.prompt()) return -1;
        return this.line[this.position++] & 0xFF;
    }

    /** Returns what one line provides; the inherited version would keep prompting to fill the array. */
    @Override
    public synchronized int read(byte[] target, int offset, int length) {
        if (length == 0) return 0;
        if (this.position == this.line.length && !this.prompt()) return -1;
        int count = Math.min(length, this.line.length - this.position);
        System.arraycopy(this.line, this.position, target, offset, count);
        this.position += count;
        return count;
    }

    @Override
    public synchronized int available() {
        return this.line.length - this.position;
    }

    private boolean prompt() {
        String[] answer = new String[1];
        Runnable ask = () -> {
            this.statusBar.setStatusLabel(this.resourceBundle.getString("awaiting.input"));
            answer[0] = JOptionPane.showInputDialog(
                    JOptionPane.getFrameForComponent(this.statusBar),
                    this.resourceBundle.getString("enter.input"),
                    this.resourceBundle.getString("awaiting.input"),
                    JOptionPane.QUESTION_MESSAGE);
            this.statusBar.setStatusLabel(this.resourceBundle.getString("running"));
        };
        try {
            if (SwingUtilities.isEventDispatchThread()) ask.run();
            else SwingUtilities.invokeAndWait(ask);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (InvocationTargetException e) {
            throw new IllegalStateException(e.getCause());
        }
        if (answer[0] == null) return false;

        String text = answer[0] + "\n";
        System.out.print(text); // echo
        this.line = text.getBytes(StandardCharsets.UTF_8);
        this.position = 0;
        return true;
    }
}
