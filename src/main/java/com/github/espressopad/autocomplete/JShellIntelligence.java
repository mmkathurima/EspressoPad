package com.github.espressopad.autocomplete;

import jdk.jshell.JShell;
import jdk.jshell.Snippet;
import jdk.jshell.SourceCodeAnalysis;
import org.fife.ui.autocomplete.BasicCompletion;
import org.fife.ui.autocomplete.Completion;
import org.fife.ui.autocomplete.CompletionProvider;
import org.fife.ui.autocomplete.DefaultCompletionProvider;
import org.fife.ui.rtextarea.RTextArea;

import javax.swing.text.JTextComponent;
import java.util.*;

public class JShellIntelligence {
    private final JShell analysisShell;

    public JShellIntelligence(JShell analysisShell) {
        this.analysisShell = analysisShell;
    }

    /**
     * Syncs completed declarations prior to the caret's active snippet without executing
     * arbitrary statements, and returns the snippet prefix ending at targetOffset.
     */
    public synchronized String syncAndExtractActiveSnippet(String fullText, int targetOffset) {
        int safeOffset = Math.max(0, Math.min(targetOffset, fullText.length()));
        String textUpToTarget = fullText.substring(0, safeOffset);

        SourceCodeAnalysis sca = analysisShell.sourceCodeAnalysis();
        String remaining = textUpToTarget;

        while (!remaining.isBlank()) {
            SourceCodeAnalysis.CompletionInfo info = sca.analyzeCompletion(remaining);
            // Stop once we hit the incomplete snippet where the cursor/hover currently sits,
            // or if this snippet reaches the end of textUpToTarget.
            if (info.completeness() != SourceCodeAnalysis.Completeness.COMPLETE
                || info.remaining().isBlank()) {
                break;
            }
            registerDeclarationSafely(sca, info.source());
            remaining = info.remaining();
        }
        return remaining;
    }

    private void registerDeclarationSafely(SourceCodeAnalysis sca, String source) {
        List<Snippet> snippets = sca.sourceToSnippets(source);
        for (Snippet s : snippets) {
            switch (s.kind()) {
                // Defining imports, types, and methods does NOT execute method bodies
                case IMPORT:
                case TYPE_DECL:
                case METHOD:
                    analysisShell.eval(source);
                    break;
                case VAR:
                    // Register variable type without running potentially destructive initializers
                    if (s instanceof jdk.jshell.VarSnippet) {
                        jdk.jshell.VarSnippet varSnippet = (jdk.jshell.VarSnippet) s;
                        String typeName = varSnippet.typeName();
                        String varName = varSnippet.name();
                        analysisShell.eval(typeName + " " + varName + " = " + defaultValueFor(typeName) + ";");
                    }
                    break;
                default:
                    // Skip evaluating executable statements/expressions during typing/hover
                    break;
            }
        }
    }

    private String defaultValueFor(String type) {
        switch (type) {
            case "boolean":
                return "false";
            case "byte":
            case "short":
            case "int":
            case "long":
            case "char":
                return "0";
            case "float":
            case "double":
                return "0.0";
            default:
                return "null";
        }
    }

    public CompletionProvider createCompletionProvider() {
        DefaultCompletionProvider provider = new DefaultCompletionProvider() {
            @Override
            protected List<Completion> getCompletionsImpl(JTextComponent comp) {
                String activeSnippet = syncAndExtractActiveSnippet(comp.getText(), comp.getCaretPosition());
                int[] anchor = new int[1];
                List<SourceCodeAnalysis.Suggestion> suggestions;
                synchronized (JShellIntelligence.this) {
                    suggestions = analysisShell.sourceCodeAnalysis()
                            .completionSuggestions(activeSnippet, activeSnippet.length(), anchor);
                }

                if (suggestions.isEmpty()) {
                    return Collections.emptyList();
                }

                String prefixBeforeAnchor = activeSnippet.substring(0, Math.max(0, anchor[0]));
                // Deduplicate overloaded method continuations (e.g., multiple "println(")
                Map<String, Boolean> uniqueContinuations = new LinkedHashMap<>();
                for (SourceCodeAnalysis.Suggestion s : suggestions) {
                    uniqueContinuations.merge(s.continuation(), s.matchesType(), Boolean::logicalOr);
                }

                List<Completion> results = new ArrayList<>(uniqueContinuations.size());
                for (var entry : uniqueContinuations.entrySet()) {
                    String continuation = entry.getKey();
                    boolean matchesType = entry.getValue();
                    BasicCompletion bc = new LazyJsDocCompletion(this, continuation, prefixBeforeAnchor);
                    bc.setRelevance(matchesType ? 10 : 1);
                    results.add(bc);
                }
                return results;
            }
        };
        provider.setAutoActivationRules(true, ".");
        return provider;
    }

    public String getToolTipText(RTextArea textArea, int offset) {
        //int offset = textArea.viewToModel2D(e.getPoint());
        String fullText = textArea.getText();
        if (offset < 0 || offset >= fullText.length()) {
            return null;
        }
        if (!Character.isJavaIdentifierPart(fullText.charAt(offset))) {
            return null;
        }

        // Advance to the end of the hovered identifier
        int end = offset;
        while (end < fullText.length() && Character.isJavaIdentifierPart(fullText.charAt(end))) {
            end++;
        }

        String activeSnippet = syncAndExtractActiveSnippet(fullText, end);
        List<SourceCodeAnalysis.Documentation> docs;
        synchronized (JShellIntelligence.this) {
            docs = analysisShell.sourceCodeAnalysis()
                    .documentation(activeSnippet, activeSnippet.length(), true);
        }
        return formatDocumentationHtml(docs);
    }

    private String formatDocumentationHtml(List<SourceCodeAnalysis.Documentation> docs) {
        if (docs == null || docs.isEmpty()) {
            return null;
        }
        StringJoiner joiner = new StringJoiner("<hr>");
        for (SourceCodeAnalysis.Documentation documentation : docs) {
            StringBuilder sb = new StringBuilder();
            sb.append("<div style='margin-bottom:8px;'>");
            sb.append("<b><code>").append(escapeHtml(documentation.signature())).append("</code></b>");
            if (documentation.javadoc() != null && !documentation.javadoc().isBlank()) {
                String formattedDoc = escapeHtml(documentation.javadoc())
                        .replaceAll("\\{@code\\s+([^}]+)}", "<code>$1</code>")
                        .replaceAll("\\{@link\\s+([^}]+)}", "<code>$1</code>")
                        .replace("\n\n", "<br><br>")
                        .replace("\n@", "<br><b>@")
                        .replaceAll("<b>@(param|return|throws|exception|see|since)", "<b>@$1</b>");
                sb.append("<div style='margin-top:4px;'>").append(formattedDoc).append("</div>");
            }
            sb.append("</div>");
            String apply = sb.toString();
            joiner.add(apply);
        }
        String body = joiner.toString();

        return "<html><div style='width: 420px; font-family: sans-serif; font-size: 11px;'>"
               + body + "</div></html>";
    }

    private String escapeHtml(String s) {
        return s == null ? "" : s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\n", "<br/>");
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
                cachedSummary = formatDocumentationHtml(docs);
                if (cachedSummary == null) {
                    cachedSummary = "<html><b>" + escapeHtml(getReplacementText()) + "</b><br>"
                                    + "<i>No Javadoc found (ensure EspressoPad runs on a JDK with lib/src.zip).</i></html>";
                }
            }
            return cachedSummary;
        }
    }
}