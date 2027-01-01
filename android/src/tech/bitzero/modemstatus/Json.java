package tech.bitzero.modemstatus;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tiny zero-dependency JSON parser so providers can be unit-tested on plain JVM
 * without relying on Android's stubbed android.jar org.json classes.
 */
public final class Json {
    private final String s;
    private int i;

    private Json(String s) { this.s = s; }

    public static Obj parseObject(String text) {
        if (text == null) return new Obj(new LinkedHashMap<>());
        Json p = new Json(text);
        p.skipWs();
        Object v = p.readValue();
        return v instanceof Obj ? (Obj) v : new Obj(new LinkedHashMap<>());
    }

    public static final class Obj {
        private final Map<String, Object> map;
        Obj(Map<String, Object> map) { this.map = map; }

        public boolean has(String k) { return map.containsKey(k) && map.get(k) != null; }
        public java.util.Set<String> keys() { return map.keySet(); }
        public Obj obj(String k) { Object v = map.get(k); return v instanceof Obj ? (Obj) v : null; }
        @SuppressWarnings("unchecked")
        public List<Object> arr(String k) { Object v = map.get(k); return v instanceof List ? (List<Object>) v : null; }

        public String str(String k, String def) {
            Object v = map.get(k);
            return v == null ? def : String.valueOf(v);
        }

        public int intVal(String k, int def) {
            Integer v = optInt(k);
            return v != null ? v : def;
        }

        public Integer optInt(String k) {
            Object v = map.get(k);
            if (v == null) return null;
            if (v instanceof Number) return ((Number) v).intValue();
            try { return Integer.parseInt(String.valueOf(v).trim()); } catch (Exception e) { return null; }
        }

        public Integer optIntClean(String k) {
            Object v = map.get(k);
            if (v == null) return null;
            if (v instanceof Number) return ((Number) v).intValue();
            try { return Integer.parseInt(String.valueOf(v).replaceAll("[^0-9-]", "")); } catch (Exception e) { return null; }
        }

        public Double optDouble(String k) {
            Object v = map.get(k);
            if (v == null) return null;
            if (v instanceof Number) return ((Number) v).doubleValue();
            try { return Double.parseDouble(String.valueOf(v).trim()); } catch (Exception e) { return null; }
        }

        public Double optDoubleClean(String k) {
            Object v = map.get(k);
            if (v == null) return null;
            if (v instanceof Number) return ((Number) v).doubleValue();
            try { return Double.parseDouble(String.valueOf(v).replaceAll("[^0-9.-]", "")); } catch (Exception e) { return null; }
        }

        public Boolean optBool(String k) {
            Object v = map.get(k);
            if (v == null) return null;
            if (v instanceof Boolean) return (Boolean) v;
            String t = String.valueOf(v).trim();
            if ("true".equalsIgnoreCase(t) || "1".equals(t)) return Boolean.TRUE;
            if ("false".equalsIgnoreCase(t) || "0".equals(t)) return Boolean.FALSE;
            return null;
        }
    }

    private void skipWs() {
        while (i < s.length() && s.charAt(i) <= ' ') i++;
    }

    private Object readValue() {
        skipWs();
        if (i >= s.length()) return null;
        char c = s.charAt(i);
        if (c == '{') return readObject();
        if (c == '[') return readArray();
        if (c == '"') return readString();
        if (c == 't' && s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
        if (c == 'f' && s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
        if (c == 'n' && s.startsWith("null", i)) { i += 4; return null; }
        return readNumber();
    }

    private Obj readObject() {
        i++; // '{'
        Map<String, Object> m = new LinkedHashMap<>();
        skipWs();
        if (i < s.length() && s.charAt(i) == '}') { i++; return new Obj(m); }
        while (i < s.length()) {
            skipWs();
            if (i >= s.length() || s.charAt(i) != '"') break;
            String key = readString();
            skipWs();
            if (i < s.length() && s.charAt(i) == ':') i++;
            Object val = readValue();
            m.put(key, val);
            skipWs();
            if (i < s.length() && s.charAt(i) == ',') { i++; continue; }
            if (i < s.length() && s.charAt(i) == '}') { i++; break; }
            break;
        }
        return new Obj(m);
    }

    private List<Object> readArray() {
        i++; // '['
        List<Object> list = new ArrayList<>();
        skipWs();
        if (i < s.length() && s.charAt(i) == ']') { i++; return list; }
        while (i < s.length()) {
            list.add(readValue());
            skipWs();
            if (i < s.length() && s.charAt(i) == ',') { i++; continue; }
            if (i < s.length() && s.charAt(i) == ']') { i++; break; }
            break;
        }
        return list;
    }

    private String readString() {
        i++; // '"'
        StringBuilder sb = new StringBuilder();
        while (i < s.length()) {
            char c = s.charAt(i++);
            if (c == '"') return sb.toString();
            if (c == '\\' && i < s.length()) {
                char e = s.charAt(i++);
                switch (e) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'u':
                        if (i + 4 <= s.length()) {
                            sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                            i += 4;
                        }
                        break;
                    default: sb.append(e);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private Object readNumber() {
        int start = i;
        while (i < s.length()) {
            char c = s.charAt(i);
            if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') i++;
            else break;
        }
        String tok = s.substring(start, i);
        if (tok.isEmpty()) return null;
        try {
            if (tok.indexOf('.') >= 0 || tok.indexOf('e') >= 0 || tok.indexOf('E') >= 0) {
                return Double.valueOf(tok);
            }
            return Long.valueOf(tok);
        } catch (Exception e) {
            return tok;
        }
    }
}
