<p align="center"><img src="assets/banners/readme-1600x400.png" alt="yotsubaSTP" width="100%"></p>

# Interactive Stadium Seating Map

Android app (Kotlin): pick concert seats on a stadium map drawn on one Canvas. Demo only: offline, simulated data, no real tickets.

Demo video: _TODO (link)_

## Build and run
JDK 17+, Android SDK (compileSdk 37, minSdk 24).
```bash
cd android
./gradlew assembleDebug        # APK in app/build/outputs/apk/debug/
./gradlew testDebugUnitTest    # JVM unit tests
./gradlew installDebug         # connected device
```
`backend/`, `infra/`, `contracts/` are later portfolio work; the app does not need them.

## Architecture
_TODO_
