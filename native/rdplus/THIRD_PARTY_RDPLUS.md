# RD+ native resolver provenance and license

`rdplus-native` is a derivative of the Family TV Rust RD+ implementation from the read-only donor checkout `family-tv-stremio-cloud-20261017`, commit `9693319a467cbca36f27020f9212ddddf4ec8a3e`. The Kotlin fork's starting commit is `4ae4dc45fe4314a55ec1ebfae2b3e18eee043dd9`.

The retained source is licensed **GPL-3.0-only**. The complete donor license is included at `rdplus-native/LICENSE`; this notice does not replace that license. Preserve existing copyright notices. This extraction does not grant an exception for linking, combining, or redistributing the resulting library with other software.

Extracted donor files:

- `crates/ftv-core/src/media/rd_plus.rs`: configured discovery and selected-source resolution, secret-reflection rejection, origin/redirect/filename validation, release ranking, and all RD+ adversarial tests.
- `crates/ftv-core/src/media/rd_plus/release_details.rs`: video, first-audio-track, and seeder hints.
- `crates/ftv-core/src/media/discovery.rs`: identity/source/cancellation data types, IMDb/hash/HTTPS validation, and bounded pure source parser only.
- `crates/ftv-core/src/debrid/names.rs`: pure video/sample/name parsing and applicable tests; pack inheritance omitted.
- `crates/ftv-core/src/debrid/client.rs`: filename identity validation and combined-episode grammar only; no account, torrent preparation, download, or unrestriction API client.
- `crates/ftv-core/src/trakt/title_match.rs`: Unicode title comparison key only.
- `crates/ftv-core/src/media/open_subtitles.rs`: synthetic loopback HTTP test server helper only.

Modifications include a standalone Cargo package, fixed error codes, proxy disabling, narrowly scoped nonsecret row serialization, selection revalidation, and the JNI bridge. No Slint, SQLite, TMDB network client, portal client, or direct-RD preparation is included. JNI 0.21.1 is added; the other direct dependency versions match the donor. `Cargo.lock` records resolved dependencies, whose own licenses remain applicable.

Corresponding source for this GPL component is the complete `rdplus-native` directory, Cargo manifests/lockfile, and build scripts/configuration needed to reproduce the shipped library, together with relevant integration sources as required by GPL. Distributors must provide the complete corresponding source for their actual shipped combination under the applicable GPL obligations; a commit identifier or this notice alone is not a source offer. Preserve this notice, the license, and source when preparing any release. Since this crate was merged into the Family TV repository (native/rdplus), every Family TV build compiles it into the app, and the repository (https://github.com/arshad1416/family-tv) is the source offer for the whole app, which is GPL-3.0 (see the root LICENSE and NOTICE).

All Rust and native streaming fixtures require an approved Linux network namespace with loopback only. They must not execute directly on macOS or rely on Cargo offline mode as a network boundary. Local compilation is allowed, but test execution remains unverified until that environment is available.
