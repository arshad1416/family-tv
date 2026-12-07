package app.familytv.addon.rdplus;

/** Exact JNI ABI. Keys belong solely to the active synchronous call. */
public final class NativeResolver {
    static { System.loadLibrary("rdplus_resolver"); }
    public static native String list(String identityJson, String apiKey, NativeGuard guard);
    public static native String resolve(String identityJson, String selectionJson, String apiKey, NativeGuard guard);
    private NativeResolver() {}
}
