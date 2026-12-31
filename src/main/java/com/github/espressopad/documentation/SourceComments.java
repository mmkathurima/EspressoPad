package com.github.espressopad.documentation;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds documentation comments written in the script itself, which JShell does not report. */
public final class SourceComments {
    private static final Pattern COMMENT = Pattern.compile("/\\*\\*((?:[^*]|\\*(?!/))*+)\\*/");
    private static final Pattern ANNOTATION = Pattern.compile("@[\\w.]+(\\([^)]*\\))?");
    private static final Pattern TYPE_NAME = Pattern.compile("\\b(?:class|interface|enum|record)\\s+([\\w$]+)");
    private static final Pattern LAST_NAME = Pattern.compile("([\\w$]+)\\W*$");

    private SourceComments() {
    }

    /** The comment on the declaration of {@code name}, without delimiters and leading asterisks. */
    public static Optional<String> find(String source, String name) {
        Matcher comment = COMMENT.matcher(source);
        while (comment.find()) {
            if (name.equals(declaredName(source.substring(comment.end())))) {
                return Optional.of(comment.group(1).replaceAll("(?m)^[ \\t]*\\*+ ?", "").strip());
            }
        }
        return Optional.empty();
    }

    private static String declaredName(String following) {
        String declaration = ANNOTATION.matcher(following).replaceAll("");
        int end = 0;
        while (end < declaration.length() && "{;=".indexOf(declaration.charAt(end)) < 0) end++;
        declaration = declaration.substring(0, end);

        Matcher type = TYPE_NAME.matcher(declaration);
        if (type.find()) return type.group(1);
        int parenthesis = declaration.indexOf('(');
        Matcher last = LAST_NAME.matcher(parenthesis < 0 ? declaration : declaration.substring(0, parenthesis));
        return last.find() ? last.group(1) : null;
    }
}
