# RD+ companion (protocol 1)

Standalone application `app.familytv.addon.rdplus`, explicit exported service
`app.familytv.addon.rdplus.RdPlusService`, minSdk 23 / targetSdk and compileSdk 35 / Java 17.
The only project dependency is `:resolver-api`. There is no activity, pairing flow, local listener,
player, persisted API key, portal implementation, or billing implementation in this module.

Every service transaction captures the Binder caller UID and authenticates the exact host package
`app.familytv.rdplus`, its exclusive UID, absence of declared sharedUserId, and exactly one current
APK certificate against `-PrdplusHostPins=<sha256>[,<sha256>...]`. Empty or malformed pins deny all
callers. Signing history grants no trust. Negotiate registers a bounded, death-linked client Binder;
requests require the same live UID/client owner. Android does not expose an arbitrary Binder handle's
endpoint UID: guard/result handles come from the authenticated host transaction, and SDK guard/result
stubs independently authenticate incoming provider UID.

The host guard authorizes shared-portal membership/profile/parental scope before and after native
work and on each native callback. One guard denial is terminal. Two resolver and two guard workers
use zero-queue handoffs. Guard admission plus execution has a 10 second total deadline. Stuck calls
retain their actual bounded worker until they exit, even after cancellation or timeout. A request
expires after 150 seconds; active clients are capped at 16. Sessions are limited to two per UID and
eight globally, expire after ten monotonic minutes, and contain only the validated scope and private
native source selection. Keys remain solely in the active synchronous worker call; no queue, job,
session, timer, log, or completed result retains a key. Immutable Java strings cannot be zeroed.

Resolve requires the same owner, profile, revision, generation, and canonical validated identity.
Title IDs, revision, and generation are integral JSON values within JavaScript's safe range; revision
and generation are nonnegative and title IDs are positive. Responses expose random opaque IDs and
bounded metadata, never donor selection JSON. Quality sorting is stable, descending, with zero last.
Errors use only the SDK whitelist. Callbacks occur outside engine and client monitors. Cancellation
before delivery commitment suppresses delivery; a committed Binder message cannot be recalled, and
the SDK also invalidates the host request token during teardown.

## Verification and unsigned assembly

`./android/rdplus-addon/check-local.sh` executes dependency-free Java policy/concurrency checks,
generates frozen SDK AIDL, and compiles SDK plus companion Java against cached Android 35/JDK 17.
Outputs stay in ignored `build/verification`. Tests cover strict Unicode/JSON/byte/depth bounds,
pins and safe errors, cross-owner and same-UID/different-client isolation, stale scope/identity,
opaque response metadata, session/client/global limits and TTL, trust revocation, terminal guard
denial, guard timeout, cancellation/death suppression, worker retention until actual exit, request
deadlines, missing JNI errors through a fake native boundary, and callbacks without engine locks.
No actual native method, Android stub method, Binder runtime, network, portal, or device runs.

Gradle wires `testReleaseUnitTest` (also Debug/Candidate) to executable `CompanionChecks`; this is a
real JavaExec gate independent of JUnit discovery. Its wiring still needs Gradle execution when the
required Gradle project dependencies are available. `release`, `candidate`, and `debug` have no signingConfig and
cannot implicitly use/create a debug keystore. Default version is root `rdplus-upstream.json`
version plus exactly one `+` (currently `0.2.73+`), code base plus one (`20000001`). Public overrides:
`-PrdplusUpstreamVersion=X.Y.Z` and `-PrdplusVersionCode=<positive code>`.

After source review and successful checks, the controller may run:

```sh
./android/rdplus-addon/assemble-local-unsigned.sh [public-host-sha256-pins]
```

The helper uses only existing cached aidl/javac/D8/aapt2/zip/zipalign tools, reruns checks, and writes
`build/local-unsigned/rdplus-addon-unsigned.apk`. Optional environment overrides `JAVA_HOME`,
`ANDROID_SDK_ROOT`, `RDPLUS_UPSTREAM_VERSION`, and `RDPLUS_VERSION_CODE` select local public build
configuration. It includes both supplied ARM native libraries uncompressed with 16 KiB ZIP alignment.
It does not sign, read credentials/keystores, install, fetch dependencies, deploy, or execute Android
or JNI. A default empty-pin APK is deliberately nonfunctional until rebuilt with reviewed host pins.

The helper was prepared and shell-syntax checked but was not executed. After independent source reviews and user-approved project dependency downloads, normal Gradle `assembleRelease` and the executable companion checks passed for `0.2.73+`. The actual unsigned APK passed SDK package/version/code, public-pin, native-library hash/architecture/16KiB alignment and preserved JNI DEX signature inspection. The user must privately sign it with the same existing Lab certificate as the host.
Android binding/caller-UID/death integration, API-23 runtime behavior, native JNI execution, authorized
Linux namespace fixtures, portal entitlement integration, and device playback remain runtime gaps.
