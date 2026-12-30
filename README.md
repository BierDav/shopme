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
- iOS app: open `iosApp/module.xcodeproj` in Xcode and choose your signing team for device builds

### Android assistants

On Android 16 and later, Shopme exposes eight Android AppFunctions to authorized assistants such as
Gemini. Gemini requires [Connected Apps developer preview registration](https://developer.android.com/ai/appfunctions).
Until publication, only listed testers can use it. Open Shopme once to create or link a list.
Try “Add pears and two lemons to Fruit in Shopme” or “Move Bakery above Fruit in Shopme”.

The assistant can read the list, create groups, add groceries, rename rows, check or uncheck them,
move items, reorder groups with their contents and delete specific rows. The list supplies current
row IDs so two items with the same name can be edited separately. Removing a group requires the IDs
of all its items. Checks are local to the device and last until the app process restarts. Other edits
sync. Device pairing stays in the app under **⋮ → Devices**.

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
Builds use the bundled translations by default. To enable [Schmäh](https://github.com/BierDav/schmaeh),
pass `-PschmaehUrl=https://translations.example.org` to Gradle. The app checks for translations at startup, so
a better wording needs no new version of the app. `values-de` holds the German texts from the time of the build, for
the first start and without internet.

After you change an English text:

1. Build the app and commit [`schmaeh/catalog.json`](./shared/schmaeh/catalog.json), which the build writes.
2. After the push, run `schmaeh projects sync shopme`, `schmaeh languages translate shopme de` and
   `schmaeh jobs wait shopme`.
3. Run `scripts/pull-translations` and commit `values-de`.

## Crash reports and recordings

Reporting is off by default. Supplying a Sentry DSN enables crash reports and, on phones, full-session screen recordings.
Set the Gradle property `shopmeAndroidDsn`, the Xcode build setting `SHOPME_IOS_DSN` or the desktop runtime
environment variable `SHOPME_DESKTOP_DSN` for the desired platform. Android hides text, iOS masks list entries
and both mask invitation codes
(`Modifier.hiddenInReplays()`, because Sentry cannot see the texts of Compose there). Use this modifier for everything
that belongs to the user. Debug builds report as `development`.

The version of Sentry in the Xcode project has to match `sentry-multiplatform` in `libs.versions.toml`, see
[the table](https://github.com/getsentry/sentry-kotlin-multiplatform#cocoa-sdk-version-compatibility-table).

Crashes on iOS only have readable stack traces if Sentry got the debug symbols of that build before the crash. After
each release build, run `sentry debug-files upload <organization>/<project> <path to shopme.app.dSYM>`.

## Storage

The shopping list lives in a [rocky](https://github.com/BierDav/rocky) database (`rocky-sdk 0.1.0-beta.45`),
wrapped by the Rust crate [`rust/shopme-store`](./rust/shopme-store). Kotlin calls it via one JSON entry point:
JNI on desktop and Android, and a C function bound through cinterop on iOS.

### Connecting another device

1. Choose **Get started** on the first device. The shopping list works immediately.
2. On that device open **⋮ → Devices → Show QR code** and keep Shopme open.
3. On the new device choose **Scan QR code** and point the camera at the first device.
   On desktop, select **Scan QR code from image** and open a photo or screenshot of the code.

The code is a single-use Rocky invitation that expires after five minutes. It grants read and write
access to the entire list. Keep the code private and close the invitation screen to revoke an unused
code. The original device is the administrator and can add more devices. A newly enrolled device
can edit the list but cannot invite others. Removing the last administrator prevents further pairing.

Android uses Google Code Scanner through Google Play services. iOS uses VisionKit. Desktop uses
ZXing to read an image locally. The code includes the invitation and contact routes. The scanning
device generates its own identity and enrolls directly with the issuer.

**Upgrading from Rocky beta.42** requires starting over. Rocky beta.45 cannot open a beta.42
database or sync with older devices. Save any items you need before updating. Update all devices,
choose **Delete local copy** on each one, then start a new list on one device and pair the others
by QR code. Deleting a local copy is permanent.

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

### Trying sync on one machine

Start two desktop instances, each with its own data directory:

```sh
SHOPME_DATA_DIR=/tmp/shopme-a ./gradlew :desktopApp:run
SHOPME_DATA_DIR=/tmp/shopme-b ./gradlew :desktopApp:run
```

Create a list in the first instance, show its QR code and scan a screenshot of it in the second. Delete the screenshot afterwards.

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
