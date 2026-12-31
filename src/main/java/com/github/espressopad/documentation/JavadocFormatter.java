package com.github.espressopad.documentation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the text of a documentation comment (without the comment delimiters) into HTML that a
 * Swing tooltip can show, following the tag rules of the Javadoc specification. The comment's
 * own HTML is kept, as the javadoc tool does.
 */
public final class JavadocFormatter {
    private static final Pattern BLOCK_TAG = Pattern.compile("^\\s*@([A-Za-z][\\w.]*)\\s*(.*)$", Pattern.DOTALL);
    private static final Pattern UNSUPPORTED_HTML =
            Pattern.compile("(?is)<(script|style)\\b.*?</\\1>|</?a\\b[^>]*>|<img\\b[^>]*>");

    /** Block tags in the order javadoc presents them, with their headings. */
    private static final Map<String, String> HEADINGS = new LinkedHashMap<>();

    static {
        HEADINGS.put("deprecated", "Deprecated");
        HEADINGS.put("typeparam", "Type Parameters");
        HEADINGS.put("param", "Parameters");
        HEADINGS.put("return", "Returns");
        HEADINGS.put("throws", "Throws");
        HEADINGS.put("apiNote", "API Note");
        HEADINGS.put("implSpec", "Implementation Requirements");
        HEADINGS.put("implNote", "Implementation Note");
        HEADINGS.put("since", "Since");
        HEADINGS.put("see", "See Also");
        HEADINGS.put("author", "Author");
        HEADINGS.put("version", "Version");
        HEADINGS.put("serial", "Serial");
        HEADINGS.put("serialData", "Serial Data");
        HEADINGS.put("serialField", "Serial Field");
        HEADINGS.put("spec", "External Specifications");
        HEADINGS.put("jls", "See JLS");
    }

    private JavadocFormatter() {
    }

    public static String toHtml(String comment) {
        if (comment == null || comment.isBlank()) return "";

        List<String> blocks = splitBlocks(comment);
        Map<String, List<String>> sections = new LinkedHashMap<>();
        HEADINGS.keySet().forEach(tag -> sections.put(tag, new ArrayList<>()));

        String description = inline(blocks.get(0), sections);
        for (String block : blocks.subList(1, blocks.size())) {
            Matcher tag = BLOCK_TAG.matcher(block);
            if (tag.matches()) {
                addSection(tag.group(1), tag.group(2).strip(), sections);
            }
        }

        StringBuilder html = new StringBuilder(description.strip());
        sections.forEach((tag, entries) -> {
            if (entries.isEmpty()) return;
            html.append("<p><b>").append(HEADINGS.getOrDefault(tag, tag)).append(":</b>");
            entries.forEach(entry -> html.append("<div style='margin-left:12px;'>").append(entry).append("</div>"));
        });
        return UNSUPPORTED_HTML.matcher(html).replaceAll("");
    }

    /** The description followed by one entry per block tag. An '@' inside braces or pre is not a tag. */
    private static List<String> splitBlocks(String comment) {
        List<String> blocks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int braces = 0;
        boolean preformatted = false;
        for (String line : comment.split("\\R", -1)) {
            if (braces <= 0 && !preformatted && BLOCK_TAG.matcher(line).matches()) {
                blocks.add(current.toString());
                current.setLength(0);
            }
            current.append(line).append('\n');
            for (char c : line.toCharArray()) {
                if (c == '{') braces++;
                else if (c == '}') braces--;
            }
            int opened = line.lastIndexOf("<pre");
            int closed = line.lastIndexOf("</pre>");
            if (opened >= 0 || closed >= 0) preformatted = opened > closed;
        }
        blocks.add(current.toString());
        return blocks;
    }

    private static void addSection(String tag, String body, Map<String, List<String>> sections) {
        String key = tag.equals("exception") ? "throws" : tag;
        String entry;
        if (key.equals("param") || key.equals("throws")) {
            String[] parts = body.split("\\s+", 2);
            String name = parts[0];
            if (key.equals("param") && name.startsWith("<")) {
                key = "typeparam";
                name = name.substring(1, name.length() - (name.endsWith(">") ? 1 : 0));
            }
            entry = "<code>" + escape(name) + "</code>"
                    + (parts.length > 1 ? " - " + inline(parts[1], sections) : "");
        } else if (key.equals("see") && !body.startsWith("<") && !body.startsWith("\"")) {
            entry = "<code>" + reference(body) + "</code>";
        } else {
            entry = inline(body, sections);
        }
        sections.computeIfAbsent(key, k -> new ArrayList<>()).add(entry);
    }

    /** Expands inline tags such as {@code {@code x}}, which may contain balanced braces. */
    private static String inline(String text, Map<String, List<String>> sections) {
        StringBuilder html = new StringBuilder();
        int position = 0;
        int start;
        while ((start = text.indexOf("{@", position)) >= 0) {
            int end = start + 1;
            for (int depth = 1; end < text.length(); end++) {
                if (text.charAt(end) == '{') depth++;
                else if (text.charAt(end) == '}' && --depth == 0) break;
            }
            if (end >= text.length()) break; // unclosed tag: leave it as written

            html.append(text, position, start);
            html.append(expand(text.substring(start + 2, end), sections));
            position = end + 1;
        }
        return html.append(text.substring(position)).toString();
    }

    private static String expand(String tag, Map<String, List<String>> sections) {
        int split = 0;
        while (split < tag.length() && !Character.isWhitespace(tag.charAt(split))) split++;
        String name = tag.substring(0, split);
        // Only the single separating whitespace character belongs to the tag.
        String body = split < tag.length() ? tag.substring(split + 1) : "";
        switch (name) {
            case "code":
                return "<code>" + escape(body) + "</code>";
            case "literal":
                return escape(body);
            case "link":
                return "<code>" + reference(body.strip()) + "</code>";
            case "linkplain":
            case "value":
                return reference(body.strip());
            case "snippet":
                int colon = body.indexOf(':');
                return colon < 0 ? "<i>(external snippet)</i>"
                        : "<pre>" + escape(body.substring(colon + 1).stripTrailing()) + "</pre>";
            case "inheritDoc":
                return "<i>(inherited documentation)</i>";
            case "return":
                String returned = inline(body.strip(), sections);
                sections.get("return").add(returned);
                return "Returns " + returned + ".";
            case "docRoot":
                return "";
            default:
                return inline(body, sections);
        }
    }

    /** {@code pkg.Type#member(int, int) label} is shown as the label, or else as pkg.Type.member(int, int). */
    private static String reference(String text) {
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') depth--;
            else if (depth == 0 && Character.isWhitespace(c)) return text.substring(i).strip();
        }
        return escape(text.startsWith("#") ? text.substring(1) : text.replace('#', '.'));
    }

    static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
