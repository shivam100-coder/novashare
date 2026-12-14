# NovaShare 1.2 • Android field test

Flutter interface and Java Android transport for offline file sharing and session chat. Install the same version on both phones. The 1.2 wire protocol is incompatible with 1.0. The signed preview targets ARM64 Android 10+.

## Pair and share
1. Join the same private Wi-Fi or hotspot. Host on one phone, scan its QR on the other or type its private IPv4 address. If several addresses appear, choose the shared network. TCP 43927 must be reachable. Alternatively pair via Android Bluetooth settings first, then select the hosting phone in Bluetooth mode.
2. Compare the six digits on both phones in person. A QR contains an address only. Confirm only if the codes match. The app starts a foreground service for the session. Allow notifications to see it.
3. Tap + to select files. Approve each file individually. Completed downloads appear in Download/NovaShare. Verify the sender before opening anything. Chat is cleared on exit.
4. During a temporary outage the app retries for approximately 90 seconds using the same endpoint. A bounded queue replays missing encrypted frames after a challenge signed with a session-derived HMAC key. Keep both processes running. Force-stop, task dismissal, IP changes or reboot can end the session. Background execution depends on Android data sync quotas and battery controls. Disconnect when done.

## Permissions and privacy
Camera is requested at scan time. Bluetooth Connect is requested on Android 12+ when opening Bluetooth mode. The system picker grants per-document access. Media categories request read access for recent items. Denial opens the document picker. Select files on the home screen or with + in chat, then use Review & send. PDF and Documents use the Android picker directly. Android socket and foreground service permissions are manifest permissions. No cloud, contacts or broad storage access. Chat is held in memory. Android may retain unfinished pending downloads after process death until cleanup.

## Build
Use Flutter 3.35.7, JDK 17 and Android SDK 36. Run `flutter pub get` then `flutter run`. Configure your own signing keys outside the repository for release. The preview APK was assembled directly with the Flutter AOT compiler, Android resources and DEX tools. The Gradle build path has not been verified here. QR support uses ZXing core 3.5.3 (Apache 2.0).

## Host test with JDK 17
```sh
mkdir -p build/check
javac -d build/check android/app/src/main/java/online/novacraft/novashare/Link.java tests/Check.java
java -cp build/check online.novacraft.novashare.Check
```
This tests the transport on loopback, including a dropped connection, byte order, UTF-8 and invalid authentication tags. It does not execute Android UI or radios.

## Before public release
Test on physical phones across Android versions with permission denial, handset rotation, camera focus, backgrounding, screen off, Bluetooth interruptions, guest networks, large transfers and storage exhaustion. Review the custom P-256 handshake, AES-GCM framing and recovery protocol independently. No speed guarantee. This preview has no desktop client, cloud sync or Wi-Fi Direct negotiation.
