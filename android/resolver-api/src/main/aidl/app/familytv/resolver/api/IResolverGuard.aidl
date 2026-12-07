package app.familytv.resolver.api;
interface IResolverGuard {
    boolean verify(String requestId) = 1;
}
