# JNI resolves these exact class and method names.
-keep class app.familytv.addon.rdplus.NativeResolver { *; }
-keep interface app.familytv.addon.rdplus.NativeGuard { *; }
-keepclassmembers class * implements app.familytv.addon.rdplus.NativeGuard { public boolean verify(); }
-keep class app.familytv.addon.rdplus.RdPlusService { public <init>(); }
