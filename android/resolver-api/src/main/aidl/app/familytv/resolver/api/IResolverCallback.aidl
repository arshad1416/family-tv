package app.familytv.resolver.api;
interface IResolverCallback {
    oneway void onResult(String requestId, String responseJson) = 1;
    oneway void onError(String requestId, String code) = 2;
}
