package io.github.drawcraft.assets;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Tiny JSON reader for Minecraft model files. Objects become Map, arrays List. */
public final class Json {
    private final String s;
    private int i;
    private int depth;

    private Json(String s) {
        this.s = s;
    }

    public static Object parse(String text) {
        return new Json(text).value();
    }

    private Object value() {
        skip();
        char c = s.charAt(i);
        if (c == '{' || c == '[') {
            if (++depth > 64) throw new IllegalArgumentException("JSON nested too deeply");
            Object result = c == '{' ? object() : array();
            depth--;
            return result;
        }
        if (c == '"') return string();
        int start = i;
        while (i < s.length() && ",]} \r\n\t".indexOf(s.charAt(i)) < 0) i++;
        String word = s.substring(start, i);
        return switch (word) {
            case "true" -> Boolean.TRUE;
            case "false" -> Boolean.FALSE;
            case "null" -> null;
            default -> Double.valueOf(word);
        };
    }

    private Map<String, Object> object() {
        Map<String, Object> map = new LinkedHashMap<>();
        i++;
        while (true) {
            skip();
            if (s.charAt(i) == '}') { i++; return map; }
            String key = string();
            skip();
            expect(':');
            map.put(key, value());
            skip();
            if (s.charAt(i) == ',') i++;
        }
    }

    private List<Object> array() {
        List<Object> list = new ArrayList<>();
        i++;
        while (true) {
            skip();
            if (s.charAt(i) == ']') { i++; return list; }
            list.add(value());
            skip();
            if (s.charAt(i) == ',') i++;
        }
    }

    private String string() {
        expect('"');
        StringBuilder b = new StringBuilder();
        while (true) {
            char c = s.charAt(i++);
            if (c == '"') return b.toString();
            if (c == '\\') {
                char e = s.charAt(i++);
                switch (e) {
                    case 'n' -> b.append('\n');
                    case 't' -> b.append('\t');
                    case 'r' -> b.append('\r');
                    case 'b' -> b.append('\b');
                    case 'f' -> b.append('\f');
                    case 'u' -> { b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; }
                    default -> b.append(e);
                }
            } else {
                b.append(c);
            }
        }
    }

    private void expect(char c) {
        if (s.charAt(i++) != c) throw new IllegalArgumentException("expected " + c + " at " + (i - 1));
    }

    private void skip() {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
    }
}
