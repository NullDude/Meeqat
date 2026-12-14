# Building ميقات

ميقات is a prayer-times app for Egypt: offline calculation, dual Fajr (standard + الفجر الصادق),
adhan and pre-prayer reminders with a per-prayer sound library, iqama, qibla compass, home-screen
widgets and a persistent next-prayer notification.

## Requirements

- JDK 17
- Android SDK with platform 34 and build-tools 34.0.0
- Gradle is not needed separately: the wrapper is included (Gradle 8.7)

Point the build at your SDK with `ANDROID_SDK_ROOT` (or a `local.properties` file containing
`sdk.dir=/path/to/sdk`; that file is deliberately not in this archive).

## Build

    ./gradlew assembleRelease

The release variant is `com.meeqat.prayer`, minSdk 26, targetSdk 34, R8 shrinking on
(`proguard-rules.pro` keeps the notification package). Without a signing key the output is
`app/build/outputs/apk/release/app-release-unsigned.apk`.

To sign your own build, create a key and add a signing config:

    keytool -genkeypair -keystore my-release.jks -alias mykey -keyalg RSA -keysize 4096 \
            -validity 10950

then add `signingConfigs { create("mine") { ... } }` in `app/build.gradle.kts` and point the
`release` build type at it. The build also reads `MEEQAT_STORE`, `MEEQAT_PASS` and `MEEQAT_ALIAS`
from the environment for exactly this, so no key material has to live in the tree.

## Tests

    ./gradlew test

Unit and Robolectric tests, including screenshots rendered into `app/build/outputs/`.
Instrumented tests (`app/src/androidTest`) need a device or emulator:

    ./gradlew connectedDebugAndroidTest

## Layout

- `app/src/main/java/com/noor/prayer/` - the app: `data` (settings, locations, sound libraries),
  `domain` (prayer times, Fajr al-Sadiq angle, qibla, sky scene), `notify` (alarms, adhan service,
  notifications, widgets), `ui` (Compose screens and theme).
- `app/src/main/assets/egypt_places.tsv` - the place database (governorates, markaz, villages).
- `app/src/main/res/raw/` - bundled adhan, iqama and reminder recordings.
- `docs/` - calculation parameters, the location data pipeline and its licences, the sound library.

## Data and licences

Administrative divisions come from OCHA / CAPMAS COD-AB Egypt v01 (CC BY-IGO) merged with GeoNames
(CC BY 4.0); the attribution text that must travel with any redistribution is in
`docs/LOCATIONS.md`. The Cairo font is under the SIL Open Font License (`docs/OFL-Cairo.txt`).
