package app.familytv.rdplus;

/**
 * Exact JNI ABI of the RD+ resolver (native/rdplus). Keys belong solely to the active synchronous call.
 * Loading this class loads the library, so nothing may touch it unless RD+ is switched on for the viewer.
 */
public final class NativeResolver {
    static { System.loadLibrary("rdplus_resolver"); }
    public static native String list(String identityJson, String apiKey, NativeGuard guard);
    public static native String resolve(String identityJson, String selectionJson, String apiKey, NativeGuard guard);
    private NativeResolver() {}
}
