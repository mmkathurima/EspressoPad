package com.github.espressopad.syntax;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * A single pass over Java source that understands just enough (strings, chars, text blocks,
 * comments and brackets) to report unbalanced or unterminated symbols.
 */
public final class LexicalScan {
    private final String code;
    private final Deque<Integer> open = new ArrayDeque<>();
    private final List<Problem> problems = new ArrayList<>();
    private boolean insideLiteralOrComment;

    private LexicalScan(String code) {
        this.code = code;
    }

    public static LexicalScan of(String code) {
        LexicalScan scan = new LexicalScan(code);
        scan.run();
        return scan;
    }

    /** True if the end of the code lies inside a string, char literal, text block or comment. */
    public boolean endsInLiteralOrComment() {
        return this.insideLiteralOrComment;
    }

    /** The brackets still open at the end of the code, innermost first. */
    public List<Character> openBrackets() {
        List<Character> brackets = new ArrayList<>();
        this.open.forEach(offset -> brackets.add(this.code.charAt(offset)));
        return brackets;
    }

    /** Every unbalanced or unterminated symbol, treating the code as complete. */
    public List<Problem> problems() {
        List<Problem> all = new ArrayList<>(this.problems);
        for (int offset : this.open) {
            char bracket = this.code.charAt(offset);
            all.add(new Problem(offset, 1, "'" + bracket + "' is never closed: expected '" + closerOf(bracket) + "'"));
        }
        return all;
    }

    private void run() {
        int length = this.code.length();
        int i = 0;
        while (i < length) {
            char c = this.code.charAt(i);
            if (this.code.startsWith("//", i)) {
                int end = this.code.indexOf('\n', i);
                if (end < 0) {
                    this.insideLiteralOrComment = true;
                    return;
                }
                i = end + 1;
            } else if (this.code.startsWith("/*", i)) {
                int end = this.code.indexOf("*/", i + 2);
                if (end < 0) {
                    this.unterminated(i, 2, "Comment is never closed: expected '*/'");
                    return;
                }
                i = end + 2;
            } else if (c == '"' || c == '\'') {
                i = this.literal(i);
            } else {
                if (c == '(' || c == '[' || c == '{') {
                    this.open.push(i);
                } else if (c == ')' || c == ']' || c == '}') {
                    this.close(c, i);
                }
                i++;
            }
        }
    }

    /** Skips the literal starting at {@code start} and returns the offset following it. */
    private int literal(int start) {
        char first = this.code.charAt(start);
        boolean textBlock = this.code.startsWith("\"\"\"", start);
        String quote = textBlock ? "\"\"\"" : String.valueOf(first);
        String kind = textBlock ? "Text block"
                : first == '"' ? "String literal" : "Character literal";

        int length = this.code.length();
        int i = start + quote.length();

        while (i < length && !this.code.startsWith(quote, i)) {
            char c = this.code.charAt(i);

            if (!textBlock && c == '\n') {
                this.problems.add(new Problem(start, i - start,
                        kind + " is not closed on this line"));
                return i;
            }

            if (c == '\\') {
                if (i + 1 >= length) {
                    this.unterminated(start, length - start,
                            kind + " is never closed: expected " + quote);
                    return length;
                }

                char escaped = this.code.charAt(i + 1);

                if (escaped == 'u') {
                    int j = i + 2;
                    while (j < length && this.code.charAt(j) == 'u') {
                        j++;
                    }
                    if (j + 4 > length
                        || !this.code.substring(j, j + 4).matches("[0-9a-fA-F]{4}")) {
                        this.problems.add(new Problem(i, Math.min(6, length - i),
                                "Malformed unicode escape: expected \\uXXXX"));
                    }
                } else if ("btnfr\"'\\s".indexOf(escaped) < 0
                           && !(escaped >= '0' && escaped <= '7')) {
                    this.problems.add(new Problem(i, 2,
                            "Illegal escape character '\\" + escaped + "'"));
                }

                i += 2;
                continue;
            }

            i++;
        }

        if (i >= length) {
            this.unterminated(start, length - start,
                    kind + " is never closed: expected " + quote);
            return length;
        }

        return i + quote.length();
    }

    private void unterminated(int offset, int length, String message) {
        this.insideLiteralOrComment = true;
        this.problems.add(new Problem(offset, length, message));
    }

    private void close(char closer, int offset) {
        if (!this.open.isEmpty() && closerOf(this.code.charAt(this.open.peek())) == closer) {
            this.open.pop();
            return;
        }
        boolean matchesOuter = this.open.stream().anyMatch(o -> closerOf(this.code.charAt(o)) == closer);
        if (!matchesOuter) {
            this.problems.add(new Problem(offset, 1, "Unexpected '" + closer + "': nothing to close"));
            return;
        }
        // The inner brackets were forgotten; report them and resynchronise.
        while (closerOf(this.code.charAt(this.open.peek())) != closer) {
            int forgotten = this.open.pop();
            char bracket = this.code.charAt(forgotten);
            this.problems.add(new Problem(forgotten, 1,
                    "'" + bracket + "' is not closed before '" + closer + "': expected '" + closerOf(bracket) + "'"));
        }
        this.open.pop();
    }

    private static char closerOf(char opener) {
        return opener == '(' ? ')' : opener == '[' ? ']' : '}';
    }
}
