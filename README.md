# shopme

A shopping list for Android, iOS and the desktop that syncs directly between your devices. It is written
in Kotlin with [Compose Multiplatform](https://kotlinlang.org/compose-multiplatform/) and built with Gradle.

- [/androidApp](./androidApp) contains the Android application.
- [/desktopApp](./desktopApp) contains the desktop (JVM) application.
- [/iosApp](./iosApp) contains the Xcode project of the iOS application.
- [/shared](./shared) holds the code shared across the applications: Compose UI, business logic, and
  platform-specific implementations.
- [/rust](./rust) holds the storage library.

### Setup

You need JDK 17 or newer, [rustup](https://rustup.rs), the Android SDK with an NDK, and Xcode for iOS.
[Overdub](https://github.com/BierDav/overdub) has no release yet, so build it once, and again when its version in
[`libs.versions.toml`](./gradle/libs.versions.toml) changes:

```sh
scripts/install-overdub.sh
```

### Running

- Android app: `./gradlew :androidApp:installDebug`
- Desktop app: `./gradlew :desktopApp:run`
- iOS app: open `iosApp/module.xcodeproj` in Xcode

### Hot reload

The Android debug build shows every saved change of `shared` while it runs, and keeps its state. Install and start
it, then run this next to it:

```sh
adb reverse tcp:4280 tcp:4280
build/overdub/modules/cli/build/install/overdub/bin/overdub dev --target android
```

Changes in `androidApp`, in the Rust code or in the libraries need a new build. The release build can't be
reloaded: only the debug build contains `overdub-dev`.

### Testing

`./gradlew :shared:jvmTest`

## Storage

The shopping list lives in a [rocky](https://github.com/BierDav/rocky) database (`rocky-sdk 0.1.0-beta.42`),
wrapped by the Rust crate [`rust/shopme-store`](./rust/shopme-store). Kotlin calls it via one JSON entry point:
JNI on desktop and Android, and a C function bound through cinterop on iOS.

**Identity model.** One passkey is one identity is one database. Each installation is a trusted, full node of
that identity and holds one database.

- The passkey's WebAuthn PRF output (32 bytes, fixed salt) is the database's root secret. Rocky derives the owner
  identity from it and stores neither.
- **New database:** the first device registers a passkey and creates the database.
- **Another device:** sign in with the same passkey, paste the contact URI from an existing device
  (*Devices* screen), and confirm the code shown on both devices.
- **Desktop has no passkeys.** It uses the 24-word recovery phrase of the same secret instead. Any device can
  show it under *Devices → Show recovery phrase*.

**Sync.** rocky syncs live over [iroh](https://www.iroh.computer): commits go out as they happen, and the devices
of a database find each other.

**Ordering.** Entries are ordered by lexicographic fractional-index keys
([`FractionalIndex.kt`](./shared/src/commonMain/kotlin/storage/FractionalIndex.kt)), so a move rewrites a single row.

### Native builds

The `CargoBuild` task in [`buildSrc`](./buildSrc/src/main/kotlin/CargoBuild.kt) runs cargo:

| Task                                       | Module       | Output                                       |
|--------------------------------------------|--------------|----------------------------------------------|
| `cargoHost`                                | `shared`     | host `cdylib`, a resource of the desktop app |
| `cargoAndroid`                             | `androidApp` | `libshopme_store.so` for `arm64-v8a`         |
| `cargoIosArm64`, `cargoIosSimulatorArm64`  | `shared`     | static library inside the Kotlin framework   |

[`rust/rust-toolchain.toml`](./rust/rust-toolchain.toml) pins the compiler and targets, and builds use `--locked`.
iOS needs rocky's fixed copy of `netdev`, see `[patch.crates-io]` in
[`Cargo.toml`](./rust/shopme-store/Cargo.toml).

Supported targets:

- desktop: macOS arm64, Windows x64, Linux x64/arm64
- Android: arm64-v8a
- iOS: devices and the arm64 simulator

### Passkey domain

The relying party is `shopme.quickme.at`. It must serve:

- `/.well-known/apple-app-site-association`: `{"webcredentials":{"apps":["G5K3D2J5Y9.at.quickme.shopme"]}}`.
  The iOS app has the `webcredentials:shopme.quickme.at` entitlement.
- `/.well-known/assetlinks.json`: `delegate_permission/common.get_login_creds` for `at.quickme.shopme`, with the
  SHA-256 fingerprint of each signing certificate (debug and release).

To build your own copy of the app, use a domain, an application ID and a signing team of your own, and serve both
files there.

### Trying sync on one machine

Start two desktop instances, each with its own data directory:

```sh
SHOPME_DATA_DIR=/tmp/shopme-a ./gradlew :desktopApp:run
SHOPME_DATA_DIR=/tmp/shopme-b ./gradlew :desktopApp:run
```

Create a database in the first instance and copy its contact from *Devices*. Then sign in with the recovery
phrase in the second instance.

A headless check runs two processes over real iroh: they link, then each writes and sees the other's entry.

```sh
cd rust/shopme-store
cargo run --release --example link_smoke -- first /tmp/smoke &
cargo run --release --example link_smoke -- second /tmp/smoke
```

## License

shopme is licensed under the [Apache License 2.0](./LICENSE). Its dependencies have licenses of their own. In
particular, [rocky](https://github.com/BierDav/rocky) is under the PolyForm Noncommercial License 1.0.0, which also
applies to it inside a built app.
