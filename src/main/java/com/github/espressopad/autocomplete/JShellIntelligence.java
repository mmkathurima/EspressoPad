package com.github.espressopad.autocomplete;

import com.github.espressopad.documentation.SourceComments;
import com.github.espressopad.documentation.TooltipRenderer;
import jdk.jshell.JShell;
import jdk.jshell.Snippet;
import jdk.jshell.SnippetEvent;
import jdk.jshell.SourceCodeAnalysis;
import jdk.jshell.VarSnippet;
import org.fife.ui.autocomplete.BasicCompletion;
import org.fife.ui.autocomplete.Completion;
import org.fife.ui.autocomplete.CompletionProvider;
import org.fife.ui.autocomplete.DefaultCompletionProvider;
import org.fife.ui.rtextarea.RTextArea;

import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.JTextComponent;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class JShellIntelligence {
    private static final int LOCAL_RELEVANCE = 20;
    private static final int TYPE_MATCH_RELEVANCE = 10;
    private static final int DEFAULT_RELEVANCE = 1;

    /** What may sit between a method or constructor name and its arguments. */
    private static final Pattern CALL = Pattern.compile("\\s*(<[^()<>;]*(<[^()<>;]*>)?[^()<>;]*>)?\\s*\\(");

    private final JShell analysisShell;
    /** Declarations currently known to the analysis shell, keyed by the code that was evaluated. */
    private final Map<String, Registration> registrations = new LinkedHashMap<>();

    public JShellIntelligence(JShell analysisShell) {
        this.analysisShell = analysisShell;
    }

    /**
     * Syncs completed declarations prior to the caret's active snippet without executing
     * arbitrary statements, and returns the snippet prefix ending at targetOffset.
     */
    public synchronized String syncAndExtractActiveSnippet(String fullText, int targetOffset) {
        int safeOffset = Math.max(0, Math.min(targetOffset, fullText.length()));
        String remaining = fullText.substring(0, safeOffset);
        dropDeletedDeclarations(fullText);

        SourceCodeAnalysis sca = this.analysisShell.sourceCodeAnalysis();
        while (!remaining.isBlank()) {
            SourceCodeAnalysis.CompletionInfo info = sca.analyzeCompletion(remaining);
            // Stop at the incomplete snippet where the cursor/hover currently sits.
            if (info.completeness() != SourceCodeAnalysis.Completeness.COMPLETE) {
                break;
            }
            if (info.remaining().isBlank()) {
                // The caret is still on the last snippet unless the user has moved to a new line after it.
                String code = remaining.stripTrailing();
                boolean finished = (code.endsWith(";") || code.endsWith("}"))
                                   && remaining.substring(code.length()).indexOf('\n') >= 0;
                if (!finished) {
                    break;
                }
            }
            registerDeclarationSafely(sca, info.source());
            remaining = info.remaining();
        }
        return remaining;
    }

    private void registerDeclarationSafely(SourceCodeAnalysis sca, String source) {
        // analyzeCompletion may append a semicolon, so leave it out when matching against the editor text.
        String origin = source.strip().replaceAll(";+$", "");
        for (Snippet s : sca.sourceToSnippets(source)) {
            switch (s.kind()) {
                // Defining imports, types, and methods does NOT execute method bodies
                case IMPORT:
                case TYPE_DECL:
                case METHOD:
                    declare(source, origin);
                    break;
                case VAR:
                    // Declare the variable's type without running a potentially destructive initializer
                    if (s instanceof VarSnippet) {
                        VarSnippet variable = (VarSnippet) s;
                        declare(denotable(variable.typeName()) + " " + variable.name() + ";", origin);
                    }
                    break;
                default:
                    // Skip evaluating executable statements/expressions during typing/hover
                    break;
            }
        }
    }

    /** Anonymous and intersection types (possible with {@code var}) cannot be written in source. */
    private static String denotable(String typeName) {
        return typeName.contains("<anonymous") || typeName.contains("&") ? "Object" : typeName;
    }

    /** Evaluates a declaration unless the shell already has it; each eval is comparatively expensive. */
    private void declare(String declaration, String origin) {
        Registration known = this.registrations.get(declaration);
        if (known != null && known.snippets.stream().allMatch(this::isActive)) {
            return;
        }
        List<Snippet> snippets = this.analysisShell.eval(declaration)
                .stream()
                .filter(event -> event.causeSnippet() == null)
                .map(SnippetEvent::snippet)
                .collect(Collectors.toList());
        this.registrations.put(declaration, new Registration(origin, snippets));
    }

    /** Forgets declarations that were edited away (or belong to another tab) so they stop being suggested. */
    private void dropDeletedDeclarations(String fullText) {
        for (Iterator<Registration> iterator = this.registrations.values().iterator(); iterator.hasNext(); ) {
            Registration registration = iterator.next();
            if (!fullText.contains(registration.origin)) {
                registration.snippets.stream().filter(this::isActive).forEach(this.analysisShell::drop);
                iterator.remove();
            }
        }
    }

    private boolean isActive(Snippet snippet) {
        return this.analysisShell.status(snippet).isActive();
    }

    public CompletionProvider createCompletionProvider() {
        DefaultCompletionProvider provider = new DefaultCompletionProvider() {
            @Override
            protected List<Completion> getCompletionsImpl(JTextComponent comp) {
                return completionsAt(this, textOf(comp), comp.getCaretPosition());
            }

            @Override
            protected boolean isValidChar(char ch) {
                // The default excludes '$', which is legal in Java identifiers.
                return Character.isJavaIdentifierPart(ch);
            }
        };
        provider.setAutoActivationRules(true, ".");
        return provider;
    }

    private synchronized List<Completion> completionsAt(CompletionProvider provider, String text, int caret) {
        if (CaretContext.endsInLiteralOrComment(text.substring(0, caret))) {
            return new ArrayList<>();
        }

        String activeSnippet = syncAndExtractActiveSnippet(text, caret);
        int[] anchor = new int[1];
        List<SourceCodeAnalysis.Suggestion> suggestions = this.analysisShell.sourceCodeAnalysis()
                .completionSuggestions(activeSnippet, activeSnippet.length(), anchor);

        // Deduplicate overloaded method continuations (e.g., multiple "println(")
        Map<String, Boolean> uniqueContinuations = new LinkedHashMap<>();
        for (SourceCodeAnalysis.Suggestion s : suggestions) {
            uniqueContinuations.merge(s.continuation(), s.matchesType(), Boolean::logicalOr);
        }

        List<Completion> results = new ArrayList<>(uniqueContinuations.size());
        // JShell completes members, but never the names of locals, loop variables or parameters.
        for (String name : localNames(activeSnippet)) {
            uniqueContinuations.remove(name);
            BasicCompletion completion = new BasicCompletion(provider, name, "variable");
            completion.setRelevance(LOCAL_RELEVANCE);
            results.add(completion);
        }

        String prefixBeforeAnchor = activeSnippet.substring(0, Math.max(0, Math.min(anchor[0], activeSnippet.length())));
        uniqueContinuations.forEach((continuation, matchesType) -> {
            BasicCompletion completion = new LazyJsDocCompletion(provider, continuation, prefixBeforeAnchor);
            completion.setRelevance(matchesType ? TYPE_MATCH_RELEVANCE : DEFAULT_RELEVANCE);
            results.add(completion);
        });
        return results;
    }

    private List<String> localNames(String activeSnippet) {
        int start = activeSnippet.length();
        while (start > 0 && Character.isJavaIdentifierPart(activeSnippet.charAt(start - 1))) {
            start--;
        }
        String head = activeSnippet.substring(0, start);
        String preceding = head.stripTrailing();
        // After "." or "::" only members make sense.
        if (preceding.endsWith(".") || preceding.endsWith("::")) {
            return Collections.emptyList();
        }
        String typed = activeSnippet.substring(start);
        return CaretContext.variablesInScope(head)
                .keySet()
                .stream()
                .filter(name -> name.startsWith(typed))
                .collect(Collectors.toList());
    }

    public String getToolTipText(RTextArea textArea, int offset) {
        return documentationAt(textOf(textArea), offset);
    }

    /** HTML describing the identifier at {@code offset}, or null. */
    public synchronized String documentationAt(String fullText, int offset) {
        if (offset < 0 || offset >= fullText.length()
            || !Character.isJavaIdentifierPart(fullText.charAt(offset))) {
            return null;
        }
        int start = offset;
        while (start > 0 && Character.isJavaIdentifierPart(fullText.charAt(start - 1))) {
            start--;
        }
        int end = offset;
        while (end < fullText.length() && Character.isJavaIdentifierPart(fullText.charAt(end))) {
            end++;
        }
        if (CaretContext.endsInLiteralOrComment(fullText.substring(0, end))) {
            return null;
        }
        String name = fullText.substring(start, end);

        // JShell only documents a method or constructor if the probe includes its "(".
        Matcher call = CALL.matcher(fullText).region(end, fullText.length());
        boolean isCall = call.lookingAt();
        String snippet = syncAndExtractActiveSnippet(fullText, isCall ? call.end() : end);
        List<SourceCodeAnalysis.Documentation> docs = this.analysisShell.sourceCodeAnalysis()
                .documentation(snippet, snippet.length(), true);
        if (docs.isEmpty()) {
            return declarationTooltip(fullText, start, name, isCall);
        }

        List<String> signatures = docs.stream()
                .map(doc -> readable(doc.signature()))
                .collect(Collectors.toList());
        String comment = docs.get(0).javadoc();
        boolean member = fullText.substring(0, start).stripTrailing().endsWith(".");
        // JShell has no comments for the script's own declarations.
        if (comment == null && (!member || isScriptType(signatures.get(0), name))) {
            comment = SourceComments.find(fullText, name).orElse(null);
        }
        return TooltipRenderer.render(signatures, comment);
    }

    /** At the place something is declared, JShell reports nothing, so read the declaration itself. */
    private String declarationTooltip(String fullText, int start, String name, boolean isCall) {
        String head = syncAndExtractActiveSnippet(fullText, start + name.length());
        String signature = null;
        if (isCall) {
            int lineStart = fullText.lastIndexOf('\n', start) + 1;
            int close = fullText.indexOf(')', start);
            String before = fullText.substring(lineStart, start).strip();
            // "Type name(...)" declares; "new name(", "x.name(" and "a = name(" do not.
            if (close >= 0 && before.matches("[\\w$<>\\[\\], ]*[\\w$>\\]]") && !before.matches(".*\\b(new|return)$")) {
                signature = fullText.substring(lineStart, close + 1).strip();
            }
        } else {
            // Close off the declaration as a statement, a parameter list or a header.
            for (String ending : new String[]{";", "){}", ")"}) {
                String type = CaretContext.variablesInScope(head + ending).get(name);
                if (type != null) {
                    signature = type + " " + name;
                    break;
                }
            }
        }
        if (signature == null) return null;
        return TooltipRenderer.render(Collections.singletonList(signature), SourceComments.find(fullText, name).orElse(null));
    }

    private boolean isScriptType(String signature, String name) {
        return this.analysisShell.types()
                .anyMatch(type -> signature.contains(type.name() + "." + name));
    }

    /** JShell writes variables as "name:type". */
    private static String readable(String signature) {
        int colon = signature.indexOf(':');
        return colon > 0 && signature.indexOf('(') < 0
                ? signature.substring(colon + 1) + " " + signature.substring(0, colon)
                : signature;
    }

    /** Reads the document directly so that offsets always match the caret, whatever the line endings. */
    private static String textOf(JTextComponent component) {
        Document document = component.getDocument();
        try {
            return document.getText(0, document.getLength());
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class Registration {
        private final String origin;
        private final List<Snippet> snippets;

        Registration(String origin, List<Snippet> snippets) {
            this.origin = origin;
            this.snippets = snippets;
        }
    }

    private class LazyJsDocCompletion extends BasicCompletion {
        private final String prefixBeforeAnchor;
        private String cachedSummary;

        LazyJsDocCompletion(CompletionProvider provider, String replacementText, String prefixBeforeAnchor) {
            super(provider, replacementText);
            this.prefixBeforeAnchor = prefixBeforeAnchor;
        }

        @Override
        public String getSummary() {
            if (cachedSummary == null) {
                String probe = prefixBeforeAnchor + getReplacementText();
                List<SourceCodeAnalysis.Documentation> docs;
                synchronized (JShellIntelligence.this) {
                    docs = analysisShell.sourceCodeAnalysis()
                            .documentation(probe, probe.length(), true);
                }
                cachedSummary = docs.isEmpty()
                        ? TooltipRenderer.render(Collections.singletonList(getReplacementText()),
                        "No documentation found. JDK documentation needs lib/src.zip.")
                        : TooltipRenderer.render(
                        docs.stream().map(doc -> readable(doc.signature())).collect(Collectors.toList()),
                        docs.get(0).javadoc());
            }
            return cachedSummary;
        }
    }
}