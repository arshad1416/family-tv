package app.familytv.resolver.api;

import java.util.HashMap;
import java.util.Map;

/** Access is serialized by ResolverClient's state lock; tokens prevent ID reuse races. */
final class RequestOwnership {
    private final Map<String, Object> tokens = new HashMap<>();
    boolean add(String id, Object token) {
        if (tokens.size() >= 16 || tokens.containsKey(id)) return false;
        tokens.put(id, token);
        return true;
    }
    boolean owns(String id, Object token) { return tokens.get(id) == token; }
    void remove(String id) { tokens.remove(id); }
    void clear() { tokens.clear(); }
}
