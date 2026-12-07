package app.familytv.resolver.api;

import java.util.Arrays;
import java.util.Collections;

/** Dependency-free JVM regression checks; run with java -ea. */
public final class ResolverPolicyTest {
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) {
        check(ResolverPolicy.validId("session:123-x.y"));
        check(!ResolverPolicy.validId(""));
        check(!ResolverPolicy.validId("a\n"));
        check(!ResolverPolicy.validId("é"));
        check(!ResolverPolicy.validId("a".repeat(129)));
        check(ResolverPolicy.validKey("A9".repeat(8)));
        check(!ResolverPolicy.validKey("a".repeat(15)));
        check(!ResolverPolicy.validKey("a".repeat(513)));
        check(!ResolverPolicy.validKey("a".repeat(16) + "_"));
        check(ResolverPolicy.boundedUtf8("é".repeat(8192), 16384));
        check(!ResolverPolicy.boundedUtf8("é".repeat(8193), 16384));
        check(!ResolverPolicy.boundedUtf8("a".repeat(131073), 131072));
        check(!ResolverPolicy.boundedUtf8("\ud800", 100));
        check(ResolverPolicy.exclusiveUid(null, "provider", new String[]{"provider"}));
        check(!ResolverPolicy.exclusiveUid("declared.shared", "provider", new String[]{"provider"}));
        check(!ResolverPolicy.exclusiveUid(null, "provider", new String[]{"provider", "other"}));
        check(ResolverPolicy.trustedUid(123, 123));
        check(!ResolverPolicy.trustedUid(124, 123));
        check(!ResolverPolicy.trustedUid(-1, -1));
        check(ResolverPolicy.boundedJson("{\"a\":\"{\\\"}\"}", 100));
        check(!ResolverPolicy.boundedJson("{'a':'text'}", 100));
        check(!ResolverPolicy.boundedJson("{\"a\":1} trailing", 100));
        check(!ResolverPolicy.boundedJson("{\"a\":01}", 100));
        check(!ResolverPolicy.boundedJson("{\"a\":true,}", 100));
        check(!ResolverPolicy.boundedJson("{/*comment*/\"a\":1}", 100));
        check(ResolverPolicy.boundedJson("{\"a\":[true,false,null,-1.25e+3]}", 100));
        check(!ResolverPolicy.boundedJson("[".repeat(33) + "]".repeat(33), 100));
        check(ResolverPolicy.boundedJson("[".repeat(32) + "]".repeat(32), 100));
        check(!ResolverPolicy.boundedJson("{\"a\":\"unterminated}", 100));
        check(!ResolverPolicy.boundedJson("{\"x\":\"\\uD800\"}", 100));
        check(!ResolverPolicy.boundedJson("{\"x\":\"\\uDC00\"}", 100));
        check(!ResolverPolicy.boundedJson("{\"x\":\"\\uDC00\\uD800\"}", 100));
        check(!ResolverPolicy.boundedJson("{\"x\":\"\\uD800A\"}", 100));
        check(!ResolverPolicy.boundedJson("{\"x\":\"\\uD800\\uD801\"}", 100));
        check(ResolverPolicy.boundedJson("{\"x\":\"\\uD83D\\uDE00\"}", 100));
        check(ResolverPolicy.boundedJson("{\"x\":\"😀\"}", 100));
        // The syntax gate checks decoded code units even when escape styles mix.
        check(JsonSyntax.valid("{\"x\":\"\\uD83D" + (char) 0xde00 + "\"}"));
        check(JsonSyntax.valid("{\"x\":\"" + (char) 0xd83d + "\\uDE00\"}"));
        check(!JsonSyntax.valid("{\"x\":\"\\uD83D" + (char) 0xd83d + "\"}"));
        check(!JsonSyntax.valid("{\"x\":\"" + (char) 0xde00 + "\\uD83D\"}"));
        // The outer UTF-8 gate additionally rejects unpaired raw source code units.
        check(!ResolverPolicy.boundedJson("{\"x\":\"\\uD83D" + (char) 0xde00 + "\"}", 100));
        check(ResolverPolicy.pins(Collections.emptySet()).isEmpty());

        check(ResolverPolicy.pins(Collections.singleton("ab".repeat(32))).size() == 1);
        check(ResolverPolicy.pins(Arrays.asList("ab".repeat(32), "bad")).isEmpty());
        check(ResolverPolicy.trustedSigner(Collections.singleton("ab".repeat(32)), new String[]{"ab".repeat(32)}));
        check(!ResolverPolicy.trustedSigner(Collections.singleton("ab".repeat(32)), new String[]{"cd".repeat(32)}));
        check(!ResolverPolicy.trustedSigner(Collections.singleton("ab".repeat(32)), new String[]{"ab".repeat(32), "cd".repeat(32)}));
        check(ResolverPolicy.protocol(1, "rdplus", Boolean.TRUE, Boolean.TRUE, Boolean.TRUE));
        check(!ResolverPolicy.protocol(1, "other.provider", Boolean.TRUE, Boolean.TRUE, Boolean.TRUE));
        check(!ResolverPolicy.protocol(2, "rdplus", Boolean.TRUE, Boolean.TRUE, Boolean.TRUE));
        check(!ResolverPolicy.protocol(1, "rdplus", "true", Boolean.TRUE, Boolean.TRUE));
        check(!ResolverPolicy.protocol(1, "rdplus", Boolean.TRUE, null, Boolean.TRUE));
        check("ProviderFailure".equals(ResolverPolicy.remoteError("exception with secret")));
        check("Cancelled".equals(ResolverPolicy.remoteError("Cancelled")));
        RequestOwnership owner = new RequestOwnership();
        Object old = new Object(), current = new Object();
        check(owner.add("a", old));
        check(!owner.add("a", current));
        check(owner.owns("a", old));
        owner.remove("a");
        check(owner.add("a", current));
        check(!owner.owns("a", old)); // queued old reply cannot target a reused ID
        owner.clear();
        check(!owner.owns("a", current)); // close/disconnect invalidates queued delivery
        for (int i = 0; i < 16; i++) check(owner.add("r" + i, new Object()));
        check(!owner.add("overflow", new Object()));
        System.out.println("ResolverPolicyTest: all checks passed");
    }
}
