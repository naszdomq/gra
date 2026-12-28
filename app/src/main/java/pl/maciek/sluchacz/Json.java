package pl.maciek.sluchacz;

import java.util.*;

/** Mały parser JSON: obiekt = Map, tablica = List, liczby = Double lub Long. */
final class Json {
    private final String s; private int i;
    private Json(String s) { this.s = s; }

    static Object parse(String s) {
        try { Json j = new Json(s); return j.val(0); }
        catch (RuntimeException e) { throw new IllegalArgumentException("zły JSON"); }
    }
    private void ws() { while (i < s.length() && s.charAt(i) <= ' ') i++; }
    private Object val(int depth) {
        if (depth > 200) throw new IllegalArgumentException();
        ws();
        char c = s.charAt(i);
        if (c == '{') {
            Map<String, Object> m = new LinkedHashMap<>(); i++; ws();
            if (s.charAt(i) == '}') { i++; return m; }
            while (true) {
                ws(); String k = str(); ws(); need(':'); m.put(k, val(depth + 1)); ws();
                if (s.charAt(i) == ',') { i++; continue; }
                need('}'); return m;
            }
        }
        if (c == '[') {
            List<Object> l = new ArrayList<>(); i++; ws();
            if (s.charAt(i) == ']') { i++; return l; }
            while (true) {
                l.add(val(depth + 1)); ws();
                if (s.charAt(i) == ',') { i++; continue; }
                need(']'); return l;
            }
        }
        if (c == '"') return str();
        if (s.startsWith("true", i)) { i += 4; return true; }
        if (s.startsWith("false", i)) { i += 5; return false; }
        if (s.startsWith("null", i)) { i += 4; return null; }
        int b = i;
        while (i < s.length() && "+-.eE0123456789".indexOf(s.charAt(i)) >= 0) i++;
        String n = s.substring(b, i);
        try { return Long.parseLong(n); } catch (NumberFormatException e) { return Double.parseDouble(n); }
    }
    private void need(char c) { if (s.charAt(i++) != c) throw new IllegalArgumentException(); }
    private String str() {
        need('"'); StringBuilder b = new StringBuilder();
        while (true) {
            char c = s.charAt(i++);
            if (c == '"') return b.toString();
            if (c != '\\') { b.append(c); continue; }
            c = s.charAt(i++);
            switch (c) {
                case 'n': b.append('\n'); break;
                case 't': b.append('\t'); break;
                case 'r': b.append('\r'); break;
                case 'b': b.append('\b'); break;
                case 'f': b.append('\f'); break;
                case 'u': b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                default: b.append(c);
            }
        }
    }

    static Object get(Object o, String... path) {
        for (String p : path) { if (!(o instanceof Map)) return null; o = ((Map<?, ?>) o).get(p); }
        return o;
    }
    /** Wszystkie wartości danego klucza, na dowolnej głębokości. */
    static void find(Object o, String key, List<Object> out) {
        if (o instanceof Map) for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) {
            if (key.equals(e.getKey())) out.add(e.getValue());
            find(e.getValue(), key, out);
        } else if (o instanceof List) for (Object x : (List<?>) o) find(x, key, out);
    }
}
