# Shik — Project Status

Last updated: 2026-11-24 — Phase 6 implementation added

## Product goal and fixed constraints
- Native Android P2P file-sharing application using Kotlin and Jetpack Compose.
- App/package ID: `com.shik.app`.
- Minimum Android: API 33 (Android 13+); `compileSdk=34`; `targetSdk=34`.
- Kotlin 2.0.21; Android Gradle Plugin 8.6.1; JDK 17.
- Persian/English RTL/LTR, supplied Shik logo and Vazirmatn Medium font.
- In-app content picker only; do not use Android system `ACTION_GET_CONTENT` picker.

## Completed implementation phases
### Phase 1 — Foundation and visual identity
- Gradle project, manifest, Compose theme, palette, font, logo, RTL/LTR wrapper and lightweight glass modifier.

### Phase 2 — Onboarding and profile
- DataStore profile repository; AES-GCM encrypted connection password protected by Android Keystore; profile setup/edit; gallery photo picker and vector avatars; permissions UI; tutorial and animated navigation.

### Phase 3 — Home UI
- Home screen, profile header, language toggle and settings; animated Canvas rocket and receive radar; storage status card.

### Phase 4 — In-app content picker
- Apps, Photos, Videos, Files and Contacts tabs; MediaStore, PackageManager and ContactsContract extraction; multi-selection, search/category chips, thumbnails, duration/size; vCard/JSON contact serializer; pending selection handoff.

### Phase 5 — Local network and QR
- Encrypted QR payload (password-derived AES-GCM); CameraX and ML Kit scanner; ZXing QR generator; LocalOnlyHotspot receiver; WPA2/WPA3 security metadata; WifiNetworkSpecifier sender; process network binding; QR expiry and in-process replay protection.

### Phase 6 — File transfer and receiver processing
- TCP ServerSocket receiver and Socket sender.
- Protocol-v3 mutual HMAC-SHA256 challenge-response handshake: receiver supplies a random 32-byte challenge, with proofs bound to the session key, QR nonce and challenge.
- Encrypted transfer metadata header using AES-GCM.
- Independently authenticated AES-GCM chunks (64 KiB payload max per chunk) with fresh IV and contextual AAD; each chunk is verified before being written to the pending destination.
- Length-framed item protocol, per-file and total transfer size checks, metadata validation, per-file acknowledgments and final transfer acknowledgment.
- `TransferSourceFactory` adapts selected files, URI sources, APKs, split APK bundles and selected contacts (VCF) into reopenable streams.
- Foreground service `ShikTransferService` with `connectedDevice|dataSync`, persistent notification, CPU partial WakeLock and Wi-Fi lock.
- Receiver writes into `Downloads/Shik` through MediaStore pending items and only publishes verified complete files.
- Optional contact import after explicit `WRITE_CONTACTS` permission; otherwise the VCF remains saved for the user.
- APK and split APK installation via PackageInstaller session; Android user confirmation is required, no silent install.
- Compose transfer screen shows status, percent, bytes, speed, ETA, completed files, received items and cancel action.
- MainActivity wired from content picker → QR scan → network join → sender service, and Receive → hotspot/QR → receiver service.

## Security and protocol constraints
- Connection QR is protected with AES-256-GCM; its key is password-derived with PBKDF2-HMAC-SHA256.
- TCP session key is separately derived from the connection password and 24-byte QR nonce.
- HMAC proofs authenticate sender and receiver before metadata is accepted; a proof recorded from an earlier connection cannot be replayed against a fresh challenge.
- Sender and receiver metadata is encrypted; every 64 KiB content chunk has an independent AES-GCM tag.
- File metadata and content are not trusted until validated. Files remain pending until all chunks are authenticated and expected size is reached.
- Maximum 500 items, 8 GiB per item, 32 GiB total per session.
- One QR permits a single receiver session and one sender; no multi-sender queue or resume support yet.
- Sender session and receiver key handoff are process-local and short-lived; keys are cleared after consumption/cancel/service teardown.

## Known limitations / remaining verification
- No transfer resume/retry from byte offset. An interrupted transfer must be started again with a fresh session.
- App process death loses the in-memory selection/session; foreground service improves continuity but does not guarantee Android will never terminate the process.
- LocalOnlyHotspot interface/IP discovery varies by OEM. Devices must be tested; app fails closed if no unique new private IP can be identified.
- No actual Android Gradle build, APK build, or two-device hardware test has been run in this environment because Gradle, Android SDK and Gradle wrapper are absent.
- Kotlin parser scan can detect syntax/parse errors but cannot verify Android/Compose API type resolution without Android SDK and dependencies.
- A JVM crypto harness passed multi-chunk AES-GCM round-trip, ciphertext-tampering rejection, AAD file-name substitution rejection, PBKDF2/HMAC proof checks and one-time receiver credential consumption.
- JUnit tests for `TransferChunkCrypto` were added under `app/src/test`; they still need to be run through Gradle in Android Studio/Termux.
- `build-termux.sh` is included but has not been run on the user's device.

## Relevant source structure
- `connection/`: QR payload, CryptoUtils, QR scanner/generator, network manager, receiver wait screen.
- `content/`: content picker, extractors, contact serializer, pending selection store.
- `transfer/`: `TransferModels.kt`, `TransferProgressStore.kt`, `TransferSessionCrypto.kt`, `TransferChunkCrypto.kt`, `TransferSourceFactory.kt`, `SocketTransferEngine.kt`, `ReceiverServiceKeyStore.kt`, `TransferServiceController.kt`, `ShikTransferService.kt`, `ReceivedDataProcessor.kt`, `PackageInstallStatusReceiver.kt`, `TransferProgressScreen.kt`.
- `app/src/test/java/com/shik/app/transfer/TransferChunkCryptoTest.kt` and `TransferSessionCryptoTest.kt`.

## Next actions
1. Open the ZIP in Android Studio or Termux with Android SDK Platform 34 and run Gradle Sync.
2. Run `assembleDebug` and `testDebugUnitTest`; resolve any API/classpath compile issues from the real toolchain.
3. Test the sender/receiver flow on two Android 13+ devices using `PHASE6_TWO_PHONE_TEST_CHECKLIST_FA.md`.
4. Resolve OEM-specific Wi-Fi interface/network behavior and foreground-service behavior before public release.
