package com.blackwithersteve.lattedoom.config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// JSON with // comments and trailing commas
public final class Json {
    public static final class Node {
        public final Object value;
        public final String file;
        public final int line;

        Node(Object value, String file, int line) {
            this.value = value;
            this.file = file;
            this.line = line;
        }

        @SuppressWarnings("unchecked")
        public Map<String, Node> map() {
            return value instanceof Map ? (Map<String, Node>) value : null;
        }

        @SuppressWarnings("unchecked")
        public List<Node> list() {
            return value instanceof List ? (List<Node>) value : null;
        }

        public String text() {
            return value instanceof String s ? s : null;
        }

        public Double number() {
            return value instanceof Double d ? d : null;
        }

        public Boolean flag() {
            return value instanceof Boolean b ? b : null;
        }

        public Node get(String key) {
            final Map<String, Node> m = map();
            return m == null ? null : m.get(key);
        }

        public List<Node> listed() {
            final List<Node> l = list();
            return l != null ? l : List.of(this);
        }

        public String at() {
            return file + " line " + line;
        }
    }

    public static final class Problem extends Exception {
        public final int line;

        Problem(int line, String message) {
            super(message);
            this.line = line;
        }
    }

    private final String text, file;
    private int at, line = 1;

    private Json(String text, String file) {
        this.text = text;
        this.file = file;
    }

    public static Node parse(String text, String file) throws Problem {
        final Json j = new Json(text, file);
        final Node root = j.value();
        j.blank();
        if (j.at < text.length()) {
            throw new Problem(j.line, "the file goes on after its end");
        }
        return root;
    }

    // key by key, anything else as a whole
    public static Node lay(Node under, Node over) {
        if (under == null || under.map() == null || over.map() == null) {
            return over;
        }
        final Map<String, Node> out = new LinkedHashMap<>(under.map());
        for (Map.Entry<String, Node> e : over.map().entrySet()) {
            out.put(e.getKey(), lay(under.map().get(e.getKey()), e.getValue()));
        }
        return new Node(out, over.file, over.line);
    }

    public static Node empty(String file) {
        return new Node(new LinkedHashMap<String, Node>(), file, 0);
    }

    private void blank() {
        while (at < text.length()) {
            final char c = text.charAt(at);
            if (c == '\n') {
                line++;
                at++;
            } else if (c == ' ' || c == '\t' || c == '\r' || c == (char) 0xFEFF) {
                at++;
            } else if (c == '/' && at + 1 < text.length() && text.charAt(at + 1) == '/') {
                while (at < text.length() && text.charAt(at) != '\n') {
                    at++;
                }
            } else {
                return;
            }
        }
    }

    private Node value() throws Problem {
        blank();
        if (at >= text.length()) {
            throw new Problem(line, "the file ends in the middle");
        }
        final int here = line;
        final char c = text.charAt(at);
        if (c == '{') {
            at++;
            final Map<String, Node> map = new LinkedHashMap<>();
            for (;;) {
                blank();
                if (peek('}')) {
                    at++;
                    return new Node(map, file, here);
                }
                if (!peek('"')) {
                    throw new Problem(line, "a name in quotes or } is expected");
                }
                final String key = string();
                blank();
                if (!peek(':')) {
                    throw new Problem(line, "\":\" is expected after \"" + key + "\"");
                }
                at++;
                map.put(key, value());
                blank();
                if (peek(',')) {
                    at++;
                } else if (!peek('}')) {
                    throw new Problem(line, "\",\" or } is expected");
                }
            }
        }
        if (c == '[') {
            at++;
            final List<Node> list = new ArrayList<>();
            for (;;) {
                blank();
                if (peek(']')) {
                    at++;
                    return new Node(list, file, here);
                }
                list.add(value());
                blank();
                if (peek(',')) {
                    at++;
                } else if (!peek(']')) {
                    throw new Problem(line, "\",\" or ] is expected");
                }
            }
        }
        if (c == '"') {
            return new Node(string(), file, here);
        }
        int end = at;
        while (end < text.length() && "{}[],:\" \t\r\n".indexOf(text.charAt(end)) < 0) {
            end++;
        }
        final String word = text.substring(at, end);
        at = end;
        switch (word) {
            case "true":
                return new Node(Boolean.TRUE, file, here);
            case "false":
                return new Node(Boolean.FALSE, file, here);
            case "null":
                return new Node(null, file, here);
            default:
                try {
                    return new Node(Double.valueOf(word), file, here);
                } catch (NumberFormatException e) {
                    throw new Problem(here, "\"" + word + "\" is no value");
                }
        }
    }

    private boolean peek(char c) {
        return at < text.length() && text.charAt(at) == c;
    }

    private String string() throws Problem {
        final int start = line;
        final StringBuilder out = new StringBuilder();
        at++;
        while (at < text.length()) {
            final char c = text.charAt(at++);
            if (c == '"') {
                return out.toString();
            }
            if (c == '\n') {
                break;
            }
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (at >= text.length()) {
                break;
            }
            final char e = text.charAt(at++);
            switch (e) {
                case 'n' -> out.append('\n');
                case 't' -> out.append('\t');
                case 'r' -> out.append('\r');
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                case 'u' -> {
                    if (at + 4 > text.length()) {
                        throw new Problem(line, "\\u takes four digits");
                    }
                    try {
                        out.append((char) Integer.parseInt(text.substring(at, at + 4), 16));
                    } catch (NumberFormatException x) {
                        throw new Problem(line, "\\u takes four digits");
                    }
                    at += 4;
                }
                default -> out.append(e);
            }
        }
        throw new Problem(start, "a quote is not closed");
    }
}
