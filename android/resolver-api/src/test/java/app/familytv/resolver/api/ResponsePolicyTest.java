package app.familytv.resolver.api;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ResponsePolicyTest {
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
    private static Map<String, Object> choice() {
        Map<String, Object> row = new HashMap<>();
        row.put("id", "opaque-id"); row.put("filename", "Synthetic Film.mkv");
        row.put("season", 0); row.put("episode", 0); row.put("resolution", 1080);
        row.put("video", "1080p"); row.put("audio", "AAC 2.0"); row.put("seeders", null);
        return row;
    }
    public static void main(String[] args) {
        List<Object> rows = new ArrayList<>();
        check(ResponsePolicy.list("session-id", rows));
        check(!ResponsePolicy.list("session-id", null));
        check(!ResponsePolicy.list(null, rows));
        check(!ResponsePolicy.list("bad/id", rows));
        for (int i = 0; i < 40; i++) { Map<String,Object> row = choice(); row.put("id", "id-" + i); rows.add(row); }
        check(ResponsePolicy.list("session-id", rows));
        rows.add(choice()); check(!ResponsePolicy.list("session-id", rows)); rows.remove(40);
        Map<String, Object> row = choice();
        rows.clear(); rows.add(row);
        row.remove("filename"); check(!ResponsePolicy.list("session-id", rows));
        row.put("filename", "a".repeat(1025)); check(!ResponsePolicy.list("session-id", rows));
        row.put("filename", "file.mkv"); row.put("id", "bad/id"); check(!ResponsePolicy.list("session-id", rows));
        row.put("id", "id"); row.put("season", "0"); check(!ResponsePolicy.list("session-id", rows));
        row.put("season", 0); row.put("seeders", -1); check(!ResponsePolicy.list("session-id", rows));
        row.put("seeders", null); rows.add(row); check(!ResponsePolicy.list("session-id", rows));
        check(ResponsePolicy.resolve("https://download.real-debrid.com/file.mkv"));
        check(!ResponsePolicy.resolve(null));
        check(!ResponsePolicy.resolve("http://download.real-debrid.com/file.mkv"));
        check(!ResponsePolicy.resolve("file:///etc/passwd"));
        check(!ResponsePolicy.resolve("https://user:secret@host/file"));
        check(!ResponsePolicy.resolve("https://host/file\n"));
        check(!ResponsePolicy.resolve("https://host/" + "a".repeat(8192)));
        System.out.println("ResponsePolicyTest: all checks passed");
    }
}
