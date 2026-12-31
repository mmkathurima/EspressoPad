package com.github.espressopad.syntax;

import com.sun.source.util.JavacTask;
import jdk.jshell.SourceCodeAnalysis;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Finds syntax errors in a JShell script without running or compiling it to classes.
 * Type errors (unknown names, wrong types) are left to the compiler at run time.
 */
public final class SyntaxChecker {
    private static final JavaCompiler COMPILER = ToolProvider.getSystemJavaCompiler();
    private static final StandardJavaFileManager FILE_MANAGER =
            COMPILER.getStandardFileManager(null, null, null);

    /** The ways a JShell snippet can be legal Java. It is valid if it parses in any of them. */
    private static final String[][] WRAPPERS = {
            {"class W__ { void m__() {\n", "\n;}}"}, // statement
            {"class W__ {\n", "\n;}"},               // method, field or type
            {"class W__ { Object f__ =\n", "\n;}"},  // bare expression
            {"", "\nclass W__ {}"},                  // import
    };

    private final SourceCodeAnalysis analysis;

    public SyntaxChecker(SourceCodeAnalysis analysis) {
        this.analysis = analysis;
    }

    public List<Problem> check(String text) {
        // Unbalanced symbols make the parser report nonsense further on, so report only those.
        List<Problem> lexical = LexicalScan.of(text).problems();
        if (!lexical.isEmpty()) {
            return lexical;
        }

        String remaining = text;
        while (!remaining.isBlank()) {
            SourceCodeAnalysis.CompletionInfo info = this.analysis.analyzeCompletion(remaining);
            String rest = info.source() == null ? "" : info.remaining();
            // If JShell cannot split here, check everything that is left in one go.
            boolean split = info.completeness() != SourceCodeAnalysis.Completeness.UNKNOWN
                            && info.source() != null && remaining.endsWith(rest);
            String snippet = split ? remaining.substring(0, remaining.length() - rest.length()) : remaining;
            List<Problem> problems = parse(snippet, text.length() - remaining.length(), text.length());
            if (!problems.isEmpty()) {
                return problems;
            }
            if (!split) break;
            remaining = rest;
        }
        return Collections.emptyList();
    }

    private static List<Problem> parse(String snippet, int offset, int textLength) {
        Diagnostic<? extends JavaFileObject> best = null;
        long bestPosition = -1;
        for (String[] wrapper : WRAPPERS) {
            Diagnostic<? extends JavaFileObject> error = firstError(wrapper[0] + snippet + wrapper[1]);
            if (error == null) {
                return Collections.emptyList();
            }
            // The wrapper that got furthest is the one that matches what the user meant.
            long position = error.getPosition() - wrapper[0].length();
            if (position > bestPosition) {
                best = error;
                bestPosition = position;
            }
        }
        if (best == null) {
            return Collections.emptyList();
        }
        int inSnippet = (int) Math.min(bestPosition, snippet.stripTrailing().length());
        int start = Math.max(0, Math.min(offset + inSnippet, textLength - 1));
        return Collections.singletonList(new Problem(start, 1, best.getMessage(Locale.getDefault())));
    }

    private static Diagnostic<? extends JavaFileObject> firstError(String source) {
        JavaFileObject file = new SimpleJavaFileObject(URI.create("string:///W__.java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        JavacTask task = (JavacTask) COMPILER.getTask(
                null, FILE_MANAGER, diagnostics, Collections.singleton("-proc:none"), null, Collections.singleton(file));
        try {
            task.parse();
        } catch (IOException e) {
            return null; // in-memory source; nothing sensible to report
        }
        return diagnostics.getDiagnostics()
                .stream()
                .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
                .findFirst()
                .orElse(null);
    }
}
