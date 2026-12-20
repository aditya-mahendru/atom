use rand::Rng;
use rand_distr::Alphanumeric;

// Vendored and patched for this project (see rust/vendor/README.md): upstream's build.rs here
// pulled in `vergen-gitcl` purely to stamp a git SHA/commit date into the user-agent string -
// every vergen-gitcl 1.x release (the only line satisfying librespot-core's own "^1.0" pin) has a
// broken internal dependency (it requires both vergen-lib "0.1.3" directly and vergen "9.0.0",
// which itself needs vergen-lib ^9.x - two incompatible majors of the same trait crate, so it
// can't compile at all). Since none of this is functionally needed for Spotify Connect to work,
// this emits static placeholders instead of real git metadata.
fn main() -> Result<(), Box<dyn std::error::Error>> {
    println!("cargo:rustc-env=VERGEN_GIT_SHA=unknown");
    println!("cargo:rustc-env=VERGEN_GIT_COMMIT_DATE=unknown");
    println!("cargo:rustc-env=VERGEN_BUILD_DATE=unknown");

    let build_id = match std::env::var("SOURCE_DATE_EPOCH") {
        Ok(val) => val,
        Err(_) => rand::rng()
            .sample_iter(Alphanumeric)
            .take(8)
            .map(char::from)
            .collect(),
    };

    println!("cargo:rustc-env=LIBRESPOT_BUILD_ID={build_id}");
    Ok(())
}
