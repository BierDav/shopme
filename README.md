<h1>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/logo/logo-white.svg">
    <img src="assets/logo/logo-wordmark.svg" alt="Shopme" height="72">
  </picture>
</h1>

A shopping list for Android, iOS and the desktop that syncs directly between your devices. It is written
in Kotlin with [Compose Multiplatform](https://kotlinlang.org/compose-multiplatform/) and built with Gradle.

- [/androidApp](./androidApp) contains the Android application.
- [/desktopApp](./desktopApp) contains the desktop (JVM) application.
- [/iosApp](./iosApp) contains the Xcode project of the iOS application.
- [/hotReload](./hotReload) adds hot reload to the debug builds for Android and iOS.
- [/shared](./shared) holds the code shared across the applications: Compose UI, business logic, and
  platform-specific implementations.
- [/rust](./rust) holds the storage library.

### Setup

You need JDK 21 or newer, [rustup](https://rustup.rs), the Android SDK with an NDK, and Xcode for iOS. Set
`ANDROID_HOME` to the folder of the Android SDK.

[Overdub](https://github.com/BierDav/overdub) and [Schmäh](https://github.com/BierDav/schmaeh) are not on Maven
Central. The first build downloads their releases from GitHub, in the versions that
[`libs.versions.toml`](./gradle/libs.versions.toml) names.

### Running

- Android app: `./gradlew :androidApp:installDebug`
- Desktop app: `./gradlew :desktopApp:run`
- iOS app: open `iosApp/module.xcodeproj` in Xcode

### Hot reload

The debug builds for Android and iOS show every saved change of `shared` while they run, and keep their state.
Build, install and start the app, then run this in the same checkout:

```sh
scripts/overdub dev
```

The app finds the computer that built it over a cable, in the same Wi-Fi or over the internet. Both phones ask once
whether Shopme may use the local network: allow it, or the changes take the longer way over the internet.

Changes in `androidApp`, `iosApp`, `hotReload`, in the Rust code or in the libraries need a new build.

A debug build runs any code that its computer sends. Release builds don't contain the module
[`hotReload`](./hotReload).

### Testing

```sh
./gradlew :shared:jvmTest
cargo test --manifest-path rust/shopme-store/Cargo.toml --lib
```

`KeyboardFuzz` is one of these tests. It uses the list like an impatient person, with a simulated keyboard, and fails if
a row jumps, shakes or hides, or if the keyboard blinks. `-Dfuzz.runs=5000` makes it more thorough, and
`-Dfuzz.seed=7` repeats run 7 and prints its frames. This does the same with the real keyboard (Gboard) of a connected
Android device or an emulator:

```sh
./gradlew :shared:connectedAndroidDeviceTest
```

Linking two devices over the real network, in two processes:

```sh
cd rust/shopme-store
cargo run --release --example link_smoke -- first /tmp/smoke &
cargo run --release --example link_smoke -- second /tmp/smoke
```

## Translations

The texts are in English in [`strings.xml`](./shared/src/commonMain/composeResources/values/strings.xml).
[Schmäh](https://schmaeh.quickme.at) translates them. The app asks it for the newest translations when it starts, so
a better wording needs no new version of the app. `values-de` holds the German texts from the time of the build, for
the first start and without internet.

After you change an English text:

1. Build the app and commit [`schmaeh/catalog.json`](./shared/schmaeh/catalog.json), which the build writes.
2. After the push, run `schmaeh projects sync shopme`, `schmaeh languages translate shopme de` and
   `schmaeh jobs wait shopme`.
3. Run `scripts/pull-translations` and commit `values-de`.

## Crash reports and recordings

The apps report crashes to Sentry, and the phones also record what is on the screen. The recordings show how the app
is used, not what is in the list: Android hides all texts, and iOS the entries of the list and the recovery phrase
(`Modifier.hiddenInReplays()`, because Sentry cannot see the texts of Compose there). Use this modifier for everything
that belongs to the user. Debug builds report as `development`.

The version of Sentry in the Xcode project has to match `sentry-multiplatform` in `libs.versions.toml`, see
[the table](https://github.com/getsentry/sentry-kotlin-multiplatform#cocoa-sdk-version-compatibility-table).

Crashes on iOS only have readable stack traces if Sentry got the debug symbols of that build before the crash. After
each release build, run `sentry debug-files upload <organization>/<project> <path to shopme.app.dSYM>`.

## Storage

The shopping list lives in a [rocky](https://github.com/BierDav/rocky) database (`rocky-sdk 0.1.0-beta.42`),
wrapped by the Rust crate [`rust/shopme-store`](./rust/shopme-store). Kotlin calls it via one JSON entry point:
JNI on desktop and Android, and a C function bound through cinterop on iOS.

**Identity model.** One passkey is one identity is one database. Each installation is a trusted, full node of
that identity and holds one database.

- The passkey's WebAuthn PRF output (32 bytes, fixed salt) is the database's root secret. Rocky derives the owner
  identity from it and stores neither.
- **New database:** the first device registers a passkey and creates the database.
- **Another device:** sign in with the same passkey while Shopme is open on a device that has the list. That is
  all: there is no code to compare and nothing to copy. Whoever has the passkey can read the list.
- **Desktop has no passkeys.** It uses the 24-word recovery phrase of the same secret instead. Phones show
  it under *Devices → Show recovery phrase*, the desktop app only once, when it creates a list.

**Finding each other.** rocky links a device through the contact of another one. An open device publishes its
contact to the lookup service that rocky uses as well (n0's pkarr relay). The address and the encryption of that
record follow from the identity's person key, which only the passkey and the devices with the list know. The device
that has the list approves the link on its own, since rocky only accepts requests that the same identity signed. See
[`rendezvous.rs`](./rust/shopme-store/src/rendezvous.rs).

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
files there. Also replace the Sentry DSNs, or the crashes of your users end up in our Sentry.

### Trying sync on one machine

Start two desktop instances, each with its own data directory:

```sh
SHOPME_DATA_DIR=/tmp/shopme-a ./gradlew :desktopApp:run
SHOPME_DATA_DIR=/tmp/shopme-b ./gradlew :desktopApp:run
```

Create a list in the first instance and copy its recovery phrase. Then sign in with it in the second instance.

A headless check runs two processes over real iroh: they link, then each writes and sees the other's entry.

```sh
cd rust/shopme-store
cargo run --release --example link_smoke -- first /tmp/smoke &
cargo run --release --example link_smoke -- second /tmp/smoke
```

## License

Shopme is licensed under the [Apache License 2.0](./LICENSE). Its dependencies have licenses of their own. The font
[Google Sans Flex](https://github.com/google/fonts/tree/main/ofl/googlesansflex) is under the
[SIL Open Font License 1.1](https://github.com/google/fonts/blob/main/ofl/googlesansflex/OFL.txt); the app has a copy
that is reduced to upright Latin letters in the weights 400 to 700. In
particular, [rocky](https://github.com/BierDav/rocky) is under the PolyForm Noncommercial License 1.0.0, which also
applies to it inside a built app.
