package com.github.espressopad.runtime;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;

/**
 * LINQPad-style {@code dump} for scripts. It runs inside the script's JVM, so it must depend on
 * nothing but the JDK. The HTML is printed between two control characters, which the result
 * pane recognises.
 */
public final class Dump {
    public static final char START = '\u0002';
    public static final char END = '\u0003';

    private static final int MAX_DEPTH = 5;
    private static final int MAX_ROWS = 500;
    private static final int MAX_STRING = 5000;
    private static final String TABLE =
            "<table style='border-collapse: collapse; margin: 2px 0;'>";
    private static final String CELL = "style='border: 1px solid #999999; padding: 2px 6px; vertical-align: top;'";
    private static final String HEADER =
            "style='border: 1px solid #999999; padding: 2px 6px; background-color: #e4e8ee; text-align: left;'";

    private Dump() {
    }

    /** Shows a value and returns it, so it can be inserted into any expression. */
    public static <T> T dump(T value) {
        print(null, value);
        return value;
    }

    public static <T> T dump(String label, T value) {
        print(label, value);
        return value;
    }

    /** A stream can only be read once, so an equivalent one is returned. Limit infinite streams first. */
    public static <E> Stream<E> dump(Stream<E> stream) {
        List<E> items = stream.collect(Collectors.toList());
        print(null, items);
        return items.stream();
    }

    public static IntStream dump(IntStream stream) {
        int[] items = stream.toArray();
        print(null, items);
        return Arrays.stream(items);
    }

    public static LongStream dump(LongStream stream) {
        long[] items = stream.toArray();
        print(null, items);
        return Arrays.stream(items);
    }

    public static DoubleStream dump(DoubleStream stream) {
        double[] items = stream.toArray();
        print(null, items);
        return Arrays.stream(items);
    }

    private static void print(String label, Object value) {
        System.out.print(START + toHtml(label, value) + END);
        System.out.flush();
    }

    static String toHtml(String label, Object value) {
        StringBuilder html = new StringBuilder("<div>");
        if (label != null) {
            html.append("<b>").append(escape(label)).append("</b>");
        }
        render(value, html, Collections.newSetFromMap(new IdentityHashMap<>()), 0);
        return html.append("</div>").toString();
    }

    private static void render(Object value, StringBuilder html, Set<Object> ancestors, int depth) {
        if (value == null) {
            html.append("<i>null</i>");
        } else if (isSimple(value)) {
            html.append(escape(text(value)));
        } else if (ancestors.contains(value)) {
            html.append("<i>cycle</i>");
        } else if (depth >= MAX_DEPTH) {
            html.append(escape(text(value)));
        } else {
            ancestors.add(value);
            if (value instanceof Optional) {
                render(((Optional<?>) value).orElse(null), html, ancestors, depth);
            } else if (value instanceof Map) {
                renderMap((Map<?, ?>) value, html, ancestors, depth);
            } else if (value instanceof Iterable) {
                renderList(((Iterable<?>) value).iterator(), html, ancestors, depth);
            } else if (value.getClass().isArray()) {
                int length = Array.getLength(value);
                renderList(IntStream.range(0, length).mapToObj(i -> Array.get(value, i)).iterator(),
                        html, ancestors, depth);
            } else {
                renderObject(value, html, ancestors, depth);
            }
            ancestors.remove(value);
        }
    }

    private static boolean isSimple(Object value) {
        return value instanceof CharSequence || value instanceof Number || value instanceof Boolean
               || value instanceof Character || value instanceof Enum || value instanceof Path;
    }

    private static void renderMap(Map<?, ?> map, StringBuilder html, Set<Object> ancestors, int depth) {
        html.append(TABLE).append("<tr><th ").append(HEADER).append(">Key</th><th ").append(HEADER)
                .append(">Value (").append(map.size()).append(")</th></tr>");
        map.entrySet().stream().limit(MAX_ROWS).forEach(entry -> {
            html.append("<tr>");
            cell(entry.getKey(), html, ancestors, depth);
            cell(entry.getValue(), html, ancestors, depth);
            html.append("</tr>");
        });
        html.append("</table>");
        if (map.size() > MAX_ROWS) html.append("<i>truncated</i>");
    }

    /** Items with the same fields (or maps with the same keys) become one table with a column each. */
    private static void renderList(Iterator<?> iterator, StringBuilder html, Set<Object> ancestors, int depth) {
        List<Object> items = new ArrayList<>();
        while (iterator.hasNext() && items.size() < MAX_ROWS) items.add(iterator.next());

        List<Map<String, Object>> rows = asRows(items);
        html.append(TABLE).append("<tr><th ").append(HEADER).append(">#</th>");
        if (rows == null) {
            html.append("<th ").append(HEADER).append(">Value</th></tr>");
        } else {
            for (String column : rows.get(0).keySet()) {
                html.append("<th ").append(HEADER).append(">").append(escape(column)).append("</th>");
            }
            html.append("</tr>");
        }
        for (int i = 0; i < items.size(); i++) {
            html.append("<tr><td ").append(CELL).append(">").append(i).append("</td>");
            if (rows == null) {
                cell(items.get(i), html, ancestors, depth);
            } else {
                for (Object field : rows.get(i).values()) cell(field, html, ancestors, depth);
            }
            html.append("</tr>");
        }
        html.append("</table>");
        if (iterator.hasNext()) html.append("<i>truncated</i>");
    }

    private static List<Map<String, Object>> asRows(List<Object> items) {
        List<Map<String, Object>> rows = new ArrayList<>(items.size());
        for (Object item : items) {
            Map<String, Object> row;
            if (item instanceof Map) {
                row = new LinkedHashMap<>();
                for (Map.Entry<?, ?> entry : ((Map<?, ?>) item).entrySet()) {
                    row.put(String.valueOf(entry.getKey()), entry.getValue());
                }
            } else if (item != null && !isSimple(item)) {
                row = fields(item);
            } else {
                return null;
            }
            if (row.isEmpty() || !rows.isEmpty() && !rows.get(0).keySet().equals(row.keySet())) return null;
            rows.add(row);
        }
        // Keep columns in the same order in every row.
        for (int i = 1; i < rows.size(); i++) {
            Map<String, Object> ordered = new LinkedHashMap<>();
            for (String column : rows.get(0).keySet()) ordered.put(column, rows.get(i).get(column));
            rows.set(i, ordered);
        }
        return rows.isEmpty() ? null : rows;
    }

    private static void renderObject(Object value, StringBuilder html, Set<Object> ancestors, int depth) {
        Map<String, Object> fields = fields(value);
        if (fields.isEmpty()) {
            html.append(escape(text(value)));
            return;
        }
        html.append(TABLE).append("<tr><th ").append(HEADER).append(" colspan='2'>")
                .append(escape(value.getClass().getSimpleName())).append("</th></tr>");
        fields.forEach((name, field) -> {
            html.append("<tr><th ").append(HEADER).append(">").append(escape(name)).append("</th>");
            cell(field, html, ancestors, depth);
            html.append("</tr>");
        });
        html.append("</table>");
    }

    /** Instance fields of script and library classes; JDK internals are not opened up. */
    private static Map<String, Object> fields(Object value) {
        Map<String, Object> fields = new LinkedHashMap<>();
        for (Class<?> type = value.getClass(); type != null && !type.getName().startsWith("java.")
                                              && !type.getName().startsWith("jdk."); type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) continue;
                try {
                    field.setAccessible(true);
                    fields.putIfAbsent(field.getName(), field.get(value));
                } catch (ReflectiveOperationException | RuntimeException e) {
                    fields.putIfAbsent(field.getName(), "<inaccessible>");
                }
            }
        }
        return fields;
    }

    private static void cell(Object value, StringBuilder html, Set<Object> ancestors, int depth) {
        html.append("<td ").append(CELL).append(">");
        render(value, html, ancestors, depth + 1);
        html.append("</td>");
    }

    private static String text(Object value) {
        try {
            String text = String.valueOf(value);
            return text.length() > MAX_STRING ? text.substring(0, MAX_STRING) + "..." : text;
        } catch (RuntimeException e) {
            return "<toString threw " + e.getClass().getSimpleName() + ">";
        }
    }

    /** XML-escapes, writing non-ASCII as references so the process's charset does not matter. */
    private static String escape(String s) {
        StringBuilder out = new StringBuilder(s.length());
        s.codePoints().forEach(c -> {
            if (c == '&') out.append("&amp;");
            else if (c == '<') out.append("&lt;");
            else if (c == '>') out.append("&gt;");
            else if (c == '\n') out.append("<br/>");
            else if (c == '\t' || c >= 32 && c < 127) out.appendCodePoint(c);
            else if (c >= 160 && !(c >= 0xD800 && c <= 0xDFFF) && c != 0xFFFE && c != 0xFFFF) {
                out.append("&#").append(c).append(';');
            } else out.append('?');
        });
        return out.toString();
    }
}
