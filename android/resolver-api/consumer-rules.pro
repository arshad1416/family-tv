# Public Binder names are part of the protocol and must survive host/provider shrinking.
-keep public interface app.familytv.resolver.api.IResolver* { *; }
-keep public class app.familytv.resolver.api.IResolver*$Stub { *; }
