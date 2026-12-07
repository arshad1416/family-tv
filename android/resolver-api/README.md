# Resolver IPC SDK (protocol 1)

Shared Java-callable Android library for a host UI/player and an independently installed resolver provider. The host supplies a reviewed explicit provider package, service class, and a non-empty set of current certificate SHA-256 pins. Declare the provider package under the host manifest's `<queries>` element so Android package visibility permits pre-bind verification. No discovery, implicit intents, network code, credentials, or signing material live in this module.

## Java API

```java
ResolverClient client = new ResolverClient(context, providerPackage, serviceClass, certificatePins);
client.setDisconnectListener(code -> { /* cancel host work and invalidate playback generation */ });
client.connect(new ResolverClient.ConnectCallback() {
    public void onReady() { /* list/resolve may now be invoked */ }
    public void onFailure(String code) { /* fixed public error code */ }
});
client.list(requestId, requestJson, transientApiKey, id -> stillAuthorized(id), callback);
client.resolve(requestId, requestJson, transientApiKey, id -> stillAuthorized(id), callback);
client.cancel(requestId);
client.closeSession(sessionId);
client.close();
```

`Callback.success(String requestId, String json)` and `Callback.failure(String requestId, String code)` run on the main thread, as do connect callbacks. `RequestGuard.verify(String requestId)` runs on a guard worker and must be thread-safe and interruptible. Never touch the UI from a guard. Guard Binder entry authenticates the provider UID before invoking application code; result/error entry does the same. A remote provider must enforce its own caller UID/package/certificate policy on **every** service transaction; this client is not a substitute for provider-side authentication. The opaque `client` Binder binds requests to that host instance and must be linked to death by the provider.

`setDisconnectListener(DisconnectListener)` must be called before `connect`; null clears it before startup, and later registration throws `IllegalStateException`. Its `onDisconnected(String code)` runs on the main thread exactly once for an involuntary terminal event after readiness. Pre-ready failure remains exclusively `ConnectCallback.onFailure`; `ConnectCallback` remains one-shot. Explicit cancel, session close, or close suppresses disconnect notification, including one already queued for delivery. `isConnected()` is thread-safe and checks closed/service state plus cached `IBinder.isBinderAlive()` without pinging. Hosts must invalidate detached work/playback generations on disconnect and recheck connection before guard authorization, after asynchronous entitlement validation, and immediately before consuming a resolved result.

A client is single-use. Connection failure, Binder death, disconnection, null binding, or binding death closes it, invalidates all pending request deliveries, and releases its binding/workers. Reconnect with a new client. Explicit `close()` suppresses all pending callbacks. `cancel(id)` and `closeSession(id)` invalidate all requests, suppress pending callbacks, and close this single-use client, including unbinding and releasing guard/timer resources. A best-effort remote cancel/session-close is submitted before graceful IPC worker shutdown, so an accepted command is not discarded or interrupted by teardown. Saturation may reject the remote command; local teardown still happens. Create a new client for subsequent operations. A request ID cannot be active twice; reuse after completion has a new ownership token, so stale Binder replies cannot target the new request. Application request callback exceptions propagate on the main thread.

## Wire contract and limits

AIDL assigns transaction offsets explicitly: service `negotiate=1`, `list=2`, `resolve=3`, `cancel=4`, `close=5`; guard `verify=1`; callback `onResult=1`, `onError=2`. These are AIDL offsets (`FIRST_CALL_TRANSACTION + offset`), and must never be reordered or reused. Service operations other than negotiation are oneway; both callback methods are oneway; guard verification is synchronous.

Negotiation must return a JSON object with protocol integer `1`, `providerId` exactly `rdplus`, and booleans `list`, `resolve`, and `cancel` all true. Example: `{"protocol":1,"providerId":"rdplus","list":true,"resolve":true,"cancel":true}`. Missing, malformed or unsupported protocol/capabilities fail with `IncompatibleVersion`. Extra JSON fields permit additive evolution; new protocol versions require a reviewed SDK update.

List responses require an opaque ASCII `sessionId` and a `choices` array with at most 40 objects. Each choice requires a unique bounded opaque `id`, `filename` (1–1024 UTF-8 bytes), `video`/`audio` (0–128 bytes), integer `season`/`episode` (0–10000), integer `resolution` (0–8640), and nullable non-negative integer `seeders`. Text fields reject control characters. Resolve responses require a URL of at most 8192 UTF-8 bytes with HTTPS, a host, no user information or fragment, and default/443 port. The provider remains responsible for the download-host allowlist. The response is validated against the operation stored with the request ownership token; a list object cannot satisfy resolve or vice versa. Missing fields or over-40 arrays fail `InvalidResponse`.

Request/result JSON must be a single object, at most **16 KiB / 128 KiB of UTF-8** respectively, with valid raw-source Unicode, valid decoded UTF-16 surrogate pairs in JSON strings (including escaped pairs), and nesting no deeper than 32. IDs match `[A-Za-z0-9_.:-]{1,128}`. Provider ID is at most 64 characters. Keys match `[A-Za-z0-9]{16,512}`, are passed in the separate AIDL argument, and are never stored in SDK request/session state or an executor queue. The caller owns its original immutable String lifetime. The SDK makes no key logs or exception-message logs.

At most 16 accepted requests, two IPC workers, and two guard workers exist per client. Both worker pools have zero queued operations. A saturated request fails `Busy`. Guard calls have a **10 second** wait deadline and timeout interrupts the guard and returns false. An application guard or synchronous local implementation that ignores interrupts may retain one bounded worker until it exits. Handshake has a 10 second deadline; Java cannot forcibly terminate a stuck Binder transaction, so closing invalidates it and releases logical ownership while its bounded daemon worker may remain blocked until Android returns.

Remote errors are restricted to `NotInstalled`, `UntrustedPeer`, `IncompatibleVersion`, `NotConfigured`, `IdentityUnverified`, `SessionChanged`, `Cancelled`, `Busy`, `ExpiredSelection`, `ProviderBlocked`, `ProviderFailure`, and `InvalidResponse`. Unknown error strings become `ProviderFailure`; exception strings never cross into callbacks. Invalid local ID/JSON fails `InvalidResponse`, invalid key fails `NotConfigured`, and missing guard fails `IdentityUnverified`.

## Trust policy

Pins are exactly 64 hexadecimal SHA-256 digits, case-insensitive; any malformed pin invalidates the whole pin set. Empty pins deny binding. The SDK checks the explicit service and package before binding and rechecks the connected component and current certificate before negotiation. Only **one current APK signer** is accepted; signing-history certificates are not trusted. Declared `sharedUserId`, non-unique packages for the UID, and multiple current signers are rejected to prevent ambiguous callback identities. Signing rotation therefore requires a reviewed pin update matching the current signer. No package-name-only trust fallback exists.

## Local verification

The dependency-free `ResolverPolicyTest`, `ResponsePolicyTest`, `GuardExecutorTest`, and `CancelTeardownTest`, and `ConnectionLifecycleTest` main classes can be compiled/run together using `ResolverSdkChecks` with local JDK17. They cover byte/Unicode/depth limits, pin policy, capabilities/protocol, whitelist behavior, UID checks, active request ownership/reused IDs/clear, the 16-request limit, two-worker saturation, timeout cancellation, successful guards, and shutdown rejection. They also cover deferred disconnect ordering/exactly-once delivery, explicit-close suppression, pre-ready failure separation, provider identity, declared shared UID rejection, missing/malformed response fields, 40/41 choices, URL shape, and accepted-command preservation during teardown. Gradle exposes `:resolver-api:checkDebugResolverSdk` and `:resolver-api:checkReleaseResolverSdk`; the corresponding `testDebugUnitTest`/`testReleaseUnitTest` tasks depend on these executable checks. Ordinary JUnit discovery excludes only the five standalone suite classes, their nested helpers, and `ResolverSdkChecks`, because they have main methods and need no JUnit dependency; future ordinary test classes remain discoverable; even when the discovery task reports NO-SOURCE, its JavaExec dependency must execute successfully. Classpaths come from the AGP JavaCompile destination providers rather than hardcoded output paths. This gate wiring has not been evaluated locally because the baseline Kotlin plugin is not cached.

The module's AIDL and all Java sources are also compilable with the installed Android SDK's `aidl` and `android.jar`. These checks do not prove actual Android binding/Looper/Binder integration. Device or Robolectric lifecycle/UID tests remain necessary when the build dependencies are available. No device or credential access is needed for the pure checks.
