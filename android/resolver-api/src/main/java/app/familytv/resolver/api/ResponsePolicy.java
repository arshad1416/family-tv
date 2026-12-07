package app.familytv.resolver.api;

import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Operation-specific protocol shape checks, independent of Android JSON classes. */
final class ResponsePolicy {
    static boolean list(Object sessionId, Object choices) {
        if (!(sessionId instanceof String) || !ResolverPolicy.validId((String) sessionId) || !(choices instanceof List<?>)) return false;
        List<?> rows = (List<?>) choices;
        if (rows.size() > 40) return false;
        Set<String> ids = new HashSet<>();
        for (Object item : rows) {
            if (!(item instanceof Map<?, ?>)) return false;
            Map<?, ?> row = (Map<?, ?>) item;
            Object id = row.get("id");
            if (!(id instanceof String) || !ResolverPolicy.validId((String) id) || !ids.add((String) id)
                || !text(row.get("filename"), 1024, false) || !text(row.get("video"), 128, true)
                || !text(row.get("audio"), 128, true) || !integer(row.get("season"), 10000)
                || !integer(row.get("episode"), 10000) || !integer(row.get("resolution"), 8640)
                || !row.containsKey("seeders") || (row.get("seeders") != null && !integer(row.get("seeders"), Integer.MAX_VALUE))) return false;
        }
        return true;
    }
    static boolean resolve(Object url) {
        if (!(url instanceof String) || !text(url, 8192, false)) return false;
        try {
            URI parsed = new URI((String) url);
            return "https".equalsIgnoreCase(parsed.getScheme()) && parsed.getHost() != null
                && parsed.getRawUserInfo() == null && parsed.getRawFragment() == null
                && (parsed.getPort() == -1 || parsed.getPort() == 443);
        } catch (Exception e) { return false; }
    }
    private static boolean integer(Object value, int max) {
        return value instanceof Integer && (Integer) value >= 0 && (Integer) value <= max;
    }
    private static boolean text(Object value, int max, boolean empty) {
        if (!(value instanceof String) || !ResolverPolicy.boundedUtf8((String) value, max) || (!empty && ((String) value).isEmpty())) return false;
        String text = (String) value;
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) < 32 || text.charAt(i) == 127) return false;
        return true;
    }
    private ResponsePolicy() {}
}
