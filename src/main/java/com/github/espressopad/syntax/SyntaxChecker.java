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
import java.util.*;
import java.util.stream.Collectors;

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
        List<Diagnostic<? extends JavaFileObject>> best = null;
        String[] bestWrapper = null;
        long bestPosition = -1;

        for (String[] wrapper : WRAPPERS) {
            List<Diagnostic<? extends JavaFileObject>> errors =
                    errors(wrapper[0] + snippet + wrapper[1]);
            if (errors.isEmpty()) {
                return Collections.emptyList();
            }

            long furthest = errors.stream()
                    .mapToLong(d -> Math.max(0, d.getPosition() - wrapper[0].length()))
                    .max()
                    .orElse(0);

            if (furthest > bestPosition) {
                bestPosition = furthest;
                best = errors;
                bestWrapper = wrapper;
            }
        }

        if (best == null) {
            return Collections.emptyList();
        }

        List<Problem> problems = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        for (Diagnostic<? extends JavaFileObject> d : best) {
            long pos = d.getPosition() == Diagnostic.NOPOS
                    ? 0
                    : d.getPosition() - bestWrapper[0].length();
            long end = d.getEndPosition() == Diagnostic.NOPOS
                    ? pos + 1
                    : d.getEndPosition() - bestWrapper[0].length();

            int inSnippet = (int) Math.max(0, Math.min(pos, snippet.length()));
            int start = Math.max(0, Math.min(offset + inSnippet, textLength - 1));
            int length = (int) Math.max(1, Math.min(end - pos, textLength - start));

            String message = d.getMessage(Locale.getDefault());
            String key = start + ":" + length + ":" + message;
            if (seen.add(key)) {
                problems.add(new Problem(start, length, message));
            }
        }
        return problems;
    }

    private static List<Diagnostic<? extends JavaFileObject>> errors(String source) {
        JavaFileObject file = new SimpleJavaFileObject(
                URI.create("string:///W__.java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };

        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        JavacTask task = (JavacTask) COMPILER.getTask(
                null, FILE_MANAGER, diagnostics,
                Collections.singleton("-proc:none"), null, Collections.singleton(file));

        try {
            task.parse();
        } catch (IOException e) {
            return Collections.emptyList();
        }

        return diagnostics.getDiagnostics()
                .stream()
                .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
                .collect(Collectors.toList());
    }
}
