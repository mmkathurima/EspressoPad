package com.github.espressopad.documentation;

import java.util.List;

/** Lays out signatures and their documentation as one tooltip. */
public final class TooltipRenderer {
    /** A tooltip cannot scroll, so overloads and long comments are limited. */
    private static final int MAX_OVERLOADS = 8;
    private static final int MAX_COMMENT_LENGTH = 3000;

    private TooltipRenderer() {
    }

    /**
     * @param signatures the first is documented, the rest are listed as other forms
     * @param comment    documentation comment of the first signature, or null
     * @return HTML, or null if there is nothing to show
     */
    public static String render(List<String> signatures, String comment) {
        if (signatures.isEmpty()) return null;

        StringBuilder html = new StringBuilder("<html><div style='width: 420px; font-family: sans-serif; font-size: 11px;'>")
                .append("<b><code>").append(JavadocFormatter.escape(signatures.get(0))).append("</code></b>");
        if (comment != null && !comment.isBlank()) {
            String shortened = comment.length() > MAX_COMMENT_LENGTH
                    ? comment.substring(0, MAX_COMMENT_LENGTH) + " ..." : comment;
            html.append("<p>").append(JavadocFormatter.toHtml(shortened));
        }
        if (signatures.size() > 1) {
            html.append("<hr>");
            signatures.stream().skip(1).limit(MAX_OVERLOADS).forEach(signature ->
                    html.append("<code>").append(JavadocFormatter.escape(signature)).append("</code><br>"));
            if (signatures.size() > MAX_OVERLOADS + 1) {
                html.append("+ ").append(signatures.size() - 1 - MAX_OVERLOADS).append(" more");
            }
        }
        return html.append("</div></html>").toString();
    }
}
