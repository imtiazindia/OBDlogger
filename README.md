# OBD Logger for Android

This offline pilot lets you record and review a **synthetic OBD session** on Android 12 or later. Start a replay, mark a symptom while stopped, then stop and share the CSV and Markdown report through Android’s share sheet. Session history includes marker-centered voltage and RPM traces. An amber line marks each symptom. Missing readings break the trace.

Each 40-cycle fixture includes independently timestamped simulated control-module voltage and RPM, a delayed timeout, a dip near a marker, a transport interruption and an unsupported RPM response. The displayed rates use measured elapsed time. SQLite commits each observation locally. An interrupted session ends at the last confirmed timestamp on the next launch. The app prunes sessions older than 30 days on launch. Deleting a session also removes its cached exports. Recipients manage their own exported copies.

## Build and test

Use JDK 17 and Android SDK platform 37. Set `ANDROID_HOME` to the SDK directory and run `./gradlew :app:assembleDebug` (on Windows use `gradlew.bat`). The debug APK is in `app/build/outputs/apk/debug/`.

For an update-compatible signed release, supply `OBD_KEYSTORE` and `OBD_SIGN_PASS` in the build environment. The keystore must contain alias `obdlogger`. Run `./gradlew :app:assembleRelease :app:assembleReleaseAndroidTest`. Install the release APK and its instrumentation APK on a dedicated test device. With the app idle, run `adb shell am instrument -w org.obdlogger.pilot.test/org.obdlogger.pilot.PilotCheck`. The check records one synthetic session, checks the two PID conversions, fixture events, stop behavior and matching exports, then removes its session.

## Distribution and live validation

The private AWS distribution contains the signed APK. The Android app works offline and requires no cloud account. Owner-initiated sharing is the only export path.

The identified device family is JioMotive JCR 1440 with the JioThings Android app. Jio documents eSIM connectivity and an in-car Wi-Fi hotspot. We have not verified a supported third-party local diagnostic interface or a timestamped voltage and RPM export for this model. See the [manufacturer FAQ](https://www.jio.com/jcms/jiomotive/faqs/).

Live vehicle capture requires a documented data source and a supervised stationary validation of control-module voltage and RPM. The pilot has no Bluetooth command path. Synthetic values have no diagnostic significance. A real export and readback are needed before setting up external review.
