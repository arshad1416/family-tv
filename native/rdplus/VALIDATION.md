# Local compilation evidence — 2026-10-20

Status: **DoneWithConcerns**. Native fixtures and JNI/ART runtime tests have not run. This macOS host cannot satisfy the required approved Linux loopback-only network namespace. No live provider requests were made, no fixture executables were run, and no dependencies/toolchains were installed or fetched.

Successful compilation and static checks, using existing caches:

- `cargo check --offline --manifest-path rdplus-native/Cargo.toml`
- `cargo test --offline --locked --no-run --manifest-path rdplus-native/Cargo.toml`
- `cargo clippy --offline --locked --all-targets --manifest-path rdplus-native/Cargo.toml -- -D warnings`
- `cargo fmt --check --manifest-path rdplus-native/Cargo.toml`
- From `rdplus-native`: `ANDROID_NDK_HOME=/Users/arshadkazi/Library/Android/sdk/ndk/27.3.13750724 cargo ndk -t arm64-v8a -t armeabi-v7a --platform 23 -o ../android/rdplus-addon/src/main/jniLibs build --offline --locked --release`

All resolved dependency name/version pairs in this standalone lockfile are present in the donor's lockfile; only the new root package differs. Offline compilation completed without missing dependency errors. Build scripts compiled dependency code; no test/provider runtime was invoked.

The final packaged native libraries export only the two requested JNI methods and have 0x4000 (16 KiB) alignment for every ELF LOAD segment, checked with the existing NDK's `llvm-readelf` and `llvm-nm`:

| ABI | Size | SHA-256 |
| --- | ---: | --- |
| arm64-v8a | 3,659,608 bytes | `695e9a7cca13fc9a4e7cf7ee514d24c7a3d2bdf4d154a880343d548638507284` |
| armeabi-v7a | 2,367,944 bytes | `2ac57f9f76f772d44f0ff8f8c4c552ce9f46d5f16d25977d23879907b56cb38a` |

Outputs are at `android/rdplus-addon/src/main/jniLibs/<ABI>/librdplus_resolver.so`; compiled outputs are not source to commit. Runtime claims remain limited: test compilation does not establish passing fixtures, exception behavior on ART, entitlement integration, playback, or device compatibility. The final APK still needs its own packaging/alignment checks and the separately authorized verification path.

Review follow-up: the retained HTTP-status test now expects fixed error codes while keeping its one-request/no-secret assertions. The default Rust panic hook runs before `catch_unwind`, so the JNI scope now installs a once-only delegating hook with a thread-local RAII suppression flag. It suppresses diagnostics during nested JNI work and restores prior behavior afterward; unrelated threads delegate to the prior hook. Regression coverage for nested unwind, scope restoration, and unrelated-thread delegation compiles but has not run. All compilation/static checks and both ABI builds above were repeated successfully after this change; hashes in the table are refreshed. `/target/` remains ignored by `rdplus-native/.gitignore`.

Strict redirect review follow-up: download authorities must equal the verified hostname with no port, or that hostname followed by literal `:443`. This rejects malformed explicit ports that `port_u16()` represents as absent. Regression cases include alphabetic, out-of-range, empty, negative, plus-prefixed, encoded, zero-padded, repeated-colon, and non-443 ports. Offline check, test compilation (`--no-run`), strict Clippy, formatting, both Android ABI builds, and ELF export/alignment inspections succeeded after the fix. The artifact table above records these rebuilt binaries; fixtures remain unexecuted.
