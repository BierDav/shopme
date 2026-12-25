# Kotlin Multiplatform project

This project is targeting Android, iOS, Desktop (JVM), built with
the [Kotlin Toolchain](https://kotlin-toolchain.org/latest/).

- [/androidApp](./androidApp) contains the Android application.
- [/desktopApp](./desktopApp) contains the desktop (JVM) application.
- [/iosApp](./iosApp) contains the iOS application.
- [/shared](./shared) holds the code shared across your applications — Compose UI,
  business logic, and platform-specific implementations. [src](./shared/src) is for common code; the
  sibling `src@<platform>` folders (for example `src@android`) hold code compiled only for the platform named in the
  folder.

The `kotlin` (macOS/Linux) and `kotlin.bat` (Windows) scripts in the project root are self-bootstrapping wrappers for
the Kotlin Toolchain: they download the pinned toolchain version on first use, so no separate installation is required.
Build the whole project with `./kotlin build`.

### Running

Run each module from the command line:

- Android app: `./kotlin run -m androidApp`
- Desktop app: `./kotlin run -m desktopApp`
- iOS app: `./kotlin run -m iosApp`

### Testing

Run the project's tests with `./kotlin test`, or `./kotlin test -m <module>` for a single module.

## Storage

The shopping list lives in a [rocky](https://github.com/BierDav/rocky) database (`rocky-sdk 0.1.0-alpha.6`),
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

**Sync.** Each installation publishes its contact in the replicated `devices` table and saves the other devices'
contacts as peers, so every device can reach every other one. The store reconciles right after each local write
and every 15 s otherwise.

**Ordering.** Entries are ordered by lexicographic fractional-index keys
([`FractionalIndex.kt`](./shared/src/storage/FractionalIndex.kt)), so a move rewrites a single row.

### Native builds

Gradle isn't used. Local Kotlin Toolchain plugins in [`plugins/`](./plugins) run cargo:

| Plugin         | Module       | Output                                                     |
|----------------|--------------|------------------------------------------------------------|
| `rust-jvm`     | `desktopApp` | host `cdylib`, bundled as a resource                       |
| `rust-android` | `androidApp` | `jniLibs/arm64-v8a/libshopme_store.so` (NDK from the SDK)  |
| `rust-ios`     | `shared`     | static library and generated cinterop `.def`               |

You need rustup; [`rust/rust-toolchain.toml`](./rust/rust-toolchain.toml) pins the compiler and targets. Builds use
`--locked`, and `Cargo.lock` pins `libc 0.2.189` because newer versions break the iOS build of iroh's
network stack.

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
SHOPME_DATA_DIR=/tmp/shopme-a ./kotlin run -m desktopApp
SHOPME_DATA_DIR=/tmp/shopme-b ./kotlin run -m desktopApp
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

---

Learn more
about [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html), [Kotlin Toolchain](https://kotlin-toolchain.org/latest/), [Compose Multiplatform](https://kotlinlang.org/compose-multiplatform/), [Kotlin/Wasm](https://kotl.in/wasm/), [Ktor](https://ktor.io/).
