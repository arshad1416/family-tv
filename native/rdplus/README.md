# RD+ resolver JNI library

Standalone GPL-3.0-only extraction; see `THIRD_PARTY_RDPLUS.md` and `LICENSE`.

The library name is `rdplus_resolver`. Static JNI methods on `app.familytv.addon.rdplus.NativeResolver` (module `android/rdplus-addon`) are `list(String identityJson, String apiKey, NativeGuard guard)` and `resolve(String identityJson, String selectionJson, String apiKey, NativeGuard guard)`. The public Java guard interface exposes `boolean verify()`. All calls are synchronous; execute them on the companion worker, not the UI thread (in the app, the RD+ layer in `app.familytv.rdplus`).

Identity JSON retains the donor schema (`title.id/show/name/year/poster`, `imdb`, `season`, `episode`). Input UTF-16 length is checked before copying and decoded UTF-8 is capped at 16 KiB for identity, 4 KiB for selection, and 512 bytes for the key. JSON errors return `InvalidResponse`; callback rejection or exceptions return `SessionChanged`; HTTP 451 and infringement videos return `ProviderBlocked`; other provider errors and caught panics return `ProviderFailure`. Responses are fixed JSON envelopes, with no raw provider diagnostics. A once-installed panic hook suppresses payload diagnostics only on the thread currently inside the resolver JNI scope, including nested calls, and delegates to the previous hook on unrelated threads or outside that scope. Scope restoration occurs after success, error, or caught unwind. JVM allocation failure may return null; the Java wrapper must treat null as failure.

List success is `{"ok":true,"items":[...]}` with each item's nonsecret `selection`, `filename`, `season`, `episode`, `resolution`, `video`, `audio`, and nullable `seeders`. The companion retains selection metadata privately and passes the exact selection to resolve; never send it to the host app. Resolve success contains only `{"ok":true,"url":"https://..."}`. Credentials are used only during the current call. The guard is invoked before and after donor blocking boundaries and once more before success serialization is returned.

Production requests use only the fixed Torrentio origin, no proxy, no redirect following, 10-second connect and 75-second global timeouts, a 2 MiB listing body limit, 500 input rows, and 40 output rows ranked stably by quality before truncation. Resolution accepts one 302 to a verified Real-Debrid HTTPS download hostname on default/443 port and the exact decoded selected filename. Static error videos and HTTP errors are terminal; there is no automatic retry or playback fallback.

Compilation using existing caches:

```sh
cargo check --offline --locked --manifest-path rdplus-native/Cargo.toml
cargo test --offline --locked --no-run --manifest-path rdplus-native/Cargo.toml
```

Run the tests with `./run-tests.sh` (CI does): it builds with the network, then runs them in a fresh loopback-only network namespace. Do not execute tests on macOS. Every Rust/native fixture, including pure unit tests in this crate, must run only through the project's approved Linux loopback-only namespace wrapper. Compilation alone is not proof that tests pass. JNI runtime/ART tests additionally require the separately authorized test environment. Do not fetch/install dependencies or use live provider credentials to verify this library.

Android packaging uses the existing NDK and Android-only linker flags in `.cargo/config.toml` for 16 KiB load-segment alignment. Run from the crate directory so Cargo loads this configuration:

```sh
cd rdplus-native
ANDROID_NDK_HOME=/path/to/existing/ndk/27.3.13750724 \
  cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 --platform 23 \
  -o ../../android/app/src/main/jniLibs \
  build --offline --locked --release
```

This writes `librdplus_resolver.so` under `android/app/src/main/jniLibs/{arm64-v8a,armeabi-v7a,x86_64}`; CI does this for every build (`.github/actions/native`) and the outputs are git-ignored. Keep build outputs untracked and distribute corresponding source with any later approved binary distribution.
