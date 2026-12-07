package app.familytv.addon.rdplus;

/** Called synchronously by JNI at each native I/O boundary. */
public interface NativeGuard { boolean verify(); }
