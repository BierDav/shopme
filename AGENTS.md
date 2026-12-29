# ShopMe

This is a peer-to-peer shopping list. Start in `shared/` for common
Kotlin code and `rust/` for native sync. Keep platform-specific code in
the Android, desktop and iOS apps. The Gradle build logic drives Cargo.

Follow the [setup and two-peer smoke test](README.md) for native changes.
Check the relevant Gradle target with the wrapper, for example
`./gradlew :androidApp:assembleDebug`. Test with disposable data and keep
device identities and pairing material private.
