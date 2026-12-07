package app.familytv.resolver.api;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

final class ResolverPolicy {
    static final int REQUEST_BYTES = 16 * 1024;
    static final int RESULT_BYTES = 128 * 1024;
    static final Set<String> ERRORS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
        "NotInstalled", "UntrustedPeer", "IncompatibleVersion", "NotConfigured", "IdentityUnverified",
        "SessionChanged", "Cancelled", "Busy", "ExpiredSelection", "ProviderBlocked", "ProviderFailure", "InvalidResponse")));
    static boolean validId(String value) {
        return value != null && value.length() >= 1 && value.length() <= 128 && value.matches("[A-Za-z0-9_.:-]+");
    }
    static boolean validKey(String value) {
        return value != null && value.length() >= 16 && value.length() <= 512 && value.matches("[A-Za-z0-9]+");
    }
    static boolean boundedUtf8(String value, int max) {
        if (value == null || value.length() > max) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (++i >= value.length() || !Character.isLowSurrogate(value.charAt(i))) return false;
            } else if (Character.isLowSurrogate(c)) return false;
        }
        return value.getBytes(StandardCharsets.UTF_8).length <= max;
    }
    static boolean exclusiveUid(String declaredSharedUid, String provider, String[] packages) {
        return declaredSharedUid == null && packages != null && packages.length == 1 && provider.equals(packages[0]);
    }
    static boolean trustedUid(int caller, int provider) { return provider >= 0 && caller == provider; }
    static boolean boundedJson(String value, int limit) {
        return boundedUtf8(value, limit) && JsonSyntax.valid(value);
    }
    static Set<String> pins(Collection<String> input) {

        if (input == null || input.isEmpty() || input.size() > 16) return Collections.emptySet();
        Set<String> output = new HashSet<>();
        for (String pin : input) {
            if (pin == null || !pin.matches("[A-Fa-f0-9]{64}")) return Collections.emptySet();
            output.add(pin.toLowerCase(Locale.ROOT));
        }
        return Collections.unmodifiableSet(output);
    }
    static boolean trustedSigner(Set<String> pins, String[] current) {
        return pins != null && !pins.isEmpty() && current != null && current.length == 1 && pins.contains(current[0]);
    }
    static boolean protocol(Object version, Object providerId, Object list, Object resolve, Object cancel) {
        return version instanceof Integer && ((Integer) version) == 1 && "rdplus".equals(providerId)
            && Boolean.TRUE.equals(list) && Boolean.TRUE.equals(resolve) && Boolean.TRUE.equals(cancel);
    }
    static String remoteError(String code) { return ERRORS.contains(code) ? code : "ProviderFailure"; }
    private ResolverPolicy() {}
}
