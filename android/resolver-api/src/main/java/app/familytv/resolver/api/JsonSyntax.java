package app.familytv.resolver.api;

/** Strict bounded-depth JSON grammar gate before Android's permissive recursive parser. */
final class JsonSyntax {
    private final String text;
    private int pos;
    private JsonSyntax(String text) { this.text = text; }
    static boolean valid(String text) {
        JsonSyntax parser = new JsonSyntax(text);
        return parser.value(0) && parser.space() == text.length();
    }
    private int space() {
        while (pos < text.length() && (text.charAt(pos) == ' ' || text.charAt(pos) == '\n' || text.charAt(pos) == '\r' || text.charAt(pos) == '\t')) pos++;
        return pos;
    }
    private boolean take(char c) {
        space();
        if (pos >= text.length() || text.charAt(pos) != c) return false;
        pos++; return true;
    }
    private boolean value(int depth) {
        space();
        if (pos >= text.length()) return false;
        char c = text.charAt(pos);
        if (c == '{' || c == '[') {
            if (depth >= 32) return false;
            pos++;
            boolean object = c == '{';
            char end = object ? '}' : ']';
            if (take(end)) return true;
            do {
                if (object && (!string() || !take(':'))) return false;
                if (!value(depth + 1)) return false;
                if (take(end)) return true;
            } while (take(','));
            return false;
        }
        if (c == '"') return string();
        if (text.startsWith("true", pos)) { pos += 4; return true; }
        if (text.startsWith("false", pos)) { pos += 5; return true; }
        if (text.startsWith("null", pos)) { pos += 4; return true; }
        return number();
    }
    private boolean string() {
        if (!take('"')) return false;
        boolean needsLowSurrogate = false;
        while (pos < text.length()) {
            char decoded = text.charAt(pos++);
            if (decoded == '"') return !needsLowSurrogate;
            if (decoded < 32) return false;
            if (decoded == '\\') {
                if (pos >= text.length()) return false;
                char escaped = text.charAt(pos++);
                if (escaped == 'u') {
                    int code = 0;
                    for (int i = 0; i < 4; i++) {
                        if (pos >= text.length()) return false;
                        char h = text.charAt(pos++);
                        int digit = h >= '0' && h <= '9' ? h - '0'
                            : h >= 'a' && h <= 'f' ? h - 'a' + 10
                            : h >= 'A' && h <= 'F' ? h - 'A' + 10 : -1;
                        if (digit < 0) return false;
                        code = code * 16 + digit;
                    }
                    decoded = (char) code;
                } else {
                    switch (escaped) {
                        case '"': case '\\': case '/': decoded = escaped; break;
                        case 'b': decoded = '\b'; break;
                        case 'f': decoded = '\f'; break;
                        case 'n': decoded = '\n'; break;
                        case 'r': decoded = '\r'; break;
                        case 't': decoded = '\t'; break;
                        default: return false;
                    }
                }
            }
            // Pair decoded units, regardless of literal versus escaped representation.
            if (needsLowSurrogate) {
                if (!Character.isLowSurrogate(decoded)) return false;
                needsLowSurrogate = false;
            } else if (Character.isHighSurrogate(decoded)) needsLowSurrogate = true;
            else if (Character.isLowSurrogate(decoded)) return false;
        }
        return false;
    }
    private boolean number() {
        int start = pos;
        if (pos < text.length() && text.charAt(pos) == '-') pos++;
        if (pos >= text.length()) return false;
        if (text.charAt(pos) == '0') pos++;
        else {
            if (text.charAt(pos) < '1' || text.charAt(pos) > '9') return false;
            digits();
        }
        if (pos < text.length() && text.charAt(pos) == '.') { pos++; if (!digits()) return false; }
        if (pos < text.length() && (text.charAt(pos) == 'e' || text.charAt(pos) == 'E')) {
            pos++;
            if (pos < text.length() && (text.charAt(pos) == '+' || text.charAt(pos) == '-')) pos++;
            if (!digits()) return false;
        }
        return pos > start;
    }
    private boolean digits() {
        int start = pos;
        while (pos < text.length() && text.charAt(pos) >= '0' && text.charAt(pos) <= '9') pos++;
        return pos > start;
    }
}
