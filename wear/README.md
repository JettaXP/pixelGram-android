# pixelGram for Wear OS

This standalone preview (`com.pixelgram.wear`) targets round Wear OS 3+ watches. Use **Sign in with QR** on the watch, then open Telegram on the phone and select **Settings → Devices → Link Desktop Device**. Scan the pixelGram code. If prompted, enter the two-step verification password on the watch. Cancel below the QR code or in the password step to return to demo chats.

Swipe left in the chat list for accounts, folders, Saved Messages, the archive and settings. Tap a folder arrow to switch lists. Scroll to load more chats. Hold a chat or message for actions. In a conversation, swipe left for the profile or tap Aa to open Wear OS input. Confirmed text is sent in real chats. The separate recording button is disabled. The offline demo never sends messages.

Settings includes language, notifications, chat display options, system colors and updates. Only the active account receives live TDLib updates. Direct notification replies require network access. Delivery after the OS terminates the client requires push infrastructure and is not supported. Forums and gallery uploads are outside the watch preview.

## Install and update

Get the [signed Wear preview](https://github.com/JettaXP/pixelGram-android/releases/tag/wear-preview). Earlier debug APKs use a different key. Switching to the signed build can require uninstalling the old app and signing in again. Updates require a watch with a package installer that allows this app to request installation. The updater checks the package, version and signing certificate before handing off to Android.

## Build

Run `./gradlew :wear:testDebugUnitTest :wear:assembleDebug` with JDK 21. For Telegram access, supply API_ID and API_HASH in local.properties and the same TDLib JNI libraries used for the phone under tdlib/src/main/jniLibs. Without those inputs the APK runs the offline demo. The main branch Wear preview workflow restores the phone build's matching native library cache and publishes the signed preview separately. If that cache expires, run the phone build first. Pull requests run without credentials.

The login QR is generated from the phone's ExpressiveQrCode source at build time. The rounded bookmark icon is from [Google Material Icons](https://github.com/google/material-design-icons/blob/master/src/action/bookmark/materialiconsround/24px.svg), licensed under Apache 2.0.
