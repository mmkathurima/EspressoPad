package com.github.espressopad.execution;

import jdk.jshell.JShell;
import jdk.jshell.JShellException;
import jdk.jshell.SnippetEvent;
import jdk.jshell.SourceCodeAnalysis;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.io.PrintStream;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Runs a script in a fresh JShell, one at a time, and can stop it from another thread. */
public final class ScriptRunner {
    private static final long STOP_GRACE_MILLIS = 2000;

    private final Logger logger = LoggerFactory.getLogger(ScriptRunner.class);
    private final ResourceBundle resourceBundle = ResourceBundle.getBundle("messages", Locale.getDefault());
    private final Consumer<JShell> environment;
    private volatile JShell active;
    private volatile boolean stopRequested;

    /** @param environment prepares each new shell with classpath and imports */
    public ScriptRunner(Consumer<JShell> environment) {
        this.environment = environment;
    }

    /** Call before queuing a run, so that a later {@link #stop()} applies to it. */
    public void reset() {
        this.stopRequested = false;
    }

    /** Blocks until the script finishes, fails or is stopped. */
    public void execute(String code, InputStream in, PrintStream out, PrintStream err) {
        try (JShell shell = JShell.builder().out(out).err(err).in(in).build()) {
            this.active = shell;
            this.environment.accept(shell);
            this.evaluate(shell, code, err);
        } catch (RuntimeException e) {
            // Forcing a stop closes the shell underneath eval, which then throws.
            if (!this.stopRequested) {
                this.logger.error(this.resourceBundle.getString("evaluation.error"), e);
                err.println(e);
            }
        } finally {
            this.active = null;
            if (this.stopRequested) err.println("Stopped.");
        }
    }

    /**
     * Interrupts the running script. If it survives (for example by catching Throwable in a loop),
     * its JVM is shut down after a short grace period.
     */
    public void stop() {
        this.stopRequested = true;
        JShell shell = this.active;
        if (shell == null) return;
        shell.stop();

        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(STOP_GRACE_MILLIS);
            } catch (InterruptedException e) {
                return;
            }
            if (this.active == shell) shell.close();
        }, "espressopad-stop");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    /** Evaluates the snippets in order, stopping at the first uncaught exception. */
    private void evaluate(JShell shell, String code, PrintStream err) {
        String remaining = code;
        while (!remaining.isBlank() && !this.stopRequested) {
            SourceCodeAnalysis.CompletionInfo completion = shell.sourceCodeAnalysis().analyzeCompletion(remaining);
            // Incomplete input has no source; evaluating it as is reports the compile error.
            String source = completion.source() != null ? completion.source() : remaining;
            remaining = completion.source() != null ? completion.remaining() : "";

            for (SnippetEvent event : shell.eval(source)) {
                if (event.causeSnippet() != null) continue; // a side effect on an earlier snippet
                if (!this.report(shell, event, err)) return;
            }
        }
    }

    /** Returns false if the script must not continue. */
    private boolean report(JShell shell, SnippetEvent event, PrintStream err) {
        String source = event.snippet().source().trim();
        switch (event.status()) {
            case VALID:
                this.logger.debug(source);
                break;
            case REJECTED: // Compile time errors
            case RECOVERABLE_NOT_DEFINED:
                List<String> errors = shell.diagnostics(event.snippet())
                        .map(x -> String.format("\n\"%s\" -> %s\n", source, x.getMessage(Locale.ENGLISH)))
                        .collect(Collectors.toList());
                this.logger.error(this.resourceBundle.getString("code.evaluation.failed.diagnostic.info"), errors);
                err.println(errors);
                break;
            default:
                break;
        }
        JShellException exception = event.exception();
        if (exception == null || this.stopRequested) return true;

        this.logger.error(this.resourceBundle.getString("code.evaluation.failed.at"), source);
        err.printf(this.resourceBundle.getString("code.evaluation.failed.at.s.diagnostic.info"), source);
        exception.printStackTrace(err);
        this.logger.error(this.resourceBundle.getString("evaluation.error"), exception);
        return false;
    }
}
