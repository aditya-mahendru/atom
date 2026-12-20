# Vendored `librespot-core`

`librespot-core-0.8.0/` is a copy of the published crates.io source for `librespot-core` 0.8.0,
with one change: `build.rs` no longer uses `vergen-gitcl`.

## Why

`librespot-core`'s `build.rs` pulls in `vergen-gitcl` purely to stamp a git SHA/commit date into
the user-agent string. Every `vergen-gitcl` 1.x release (1.0.0 through 1.0.8 - the only 1.x line,
and the only one `librespot-core`'s own `"^1.0"` requirement can resolve to) has a broken internal
dependency: it pins `vergen-lib = "0.1.3"` directly for itself, but also depends on `vergen =
"9.0.0"`, which itself needs `vergen-lib ^9.x` - two incompatible major versions of the same
trait-definition crate end up in one build, and `librespot-core`'s build.rs (written against the
old `vergen-lib` API) fails to compile. This isn't specific to our dependency choices - it
reproduces identically against `librespot-core` 0.6.0, 0.7.x, 0.8.0, and current git `main` (all
checked directly, Dec 2026). `vergen-gitcl` has since moved to a 2.x/9.x/10.x line that presumably
fixed this, but that's a different major version than `librespot-core` requires, so ordinary
dependency resolution can't reach it, and Cargo's `[patch]` can't substitute a semver-incompatible
version either.

None of this is functionally needed for Spotify Connect to work, so `build.rs` here just emits
static placeholders (`VERGEN_GIT_SHA=unknown` etc.) instead of real git metadata, and the
`vergen-gitcl` build-dependency is removed from `Cargo.toml` entirely.

## How it's used

`rust/librespot-bridge/Cargo.toml` has:

```toml
[patch.crates-io]
librespot-core = { path = "../vendor/librespot-core-0.8.0" }
```

Every other `librespot-*` crate (connect, playback, discovery, oauth, protocol, audio, metadata)
still comes from crates.io normally - only `librespot-core`'s build.rs has this problem.

## Re-vendoring against a newer librespot-core release

1. Check whether the upstream bug is actually fixed first - try a plain `cargo check` against the
   new version without this vendored copy (temporarily remove the `[patch]` block and bump the
   `librespot` version requirement). If it compiles cleanly, delete this vendored copy and the
   `[patch]` block entirely.
2. If not, fetch the new version's source: `cargo fetch` after bumping the version requirement,
   then copy it from `~/.cargo/registry/src/index.crates.io-*/librespot-core-<version>/` into a
   new `rust/vendor/librespot-core-<version>/` directory here.
3. Delete its `Cargo.lock`, `.cargo-ok` and `.cargo_vcs_info.json` (registry-internal bookkeeping,
   not needed).
4. Re-apply the same `build.rs` change (drop the `vergen-gitcl`/`vergen` usage, emit static
   `cargo:rustc-env=VERGEN_*`/`LIBRESPOT_BUILD_ID` values instead - diff this version's `build.rs`
   against the previous vendored copy to see exactly what changed upstream).
5. Remove the `[build-dependencies.vergen-gitcl]` block from its `Cargo.toml`.
6. Update the `path` in `rust/librespot-bridge/Cargo.toml`'s `[patch.crates-io]` to point at the
   new directory, and delete the old one.
