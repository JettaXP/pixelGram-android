# pixelGram for Wear OS

This standalone preview (`com.pixelgram.wear`) targets round Wear OS 3+ watches. Use **Sign in with QR** on the watch, then open Telegram on the phone and select **Settings → Devices → Link Desktop Device**. Scan the pixelGram code. If prompted, enter the two-step verification password on the watch. Cancel below the QR code or in the password step to return to demo chats.

The three offline demo chats remain separate. After signing in, messages, voice notes and poll votes go to real Telegram chats. Tap Aa or swipe left in a writable conversation to open the system input picker (emoji, dictation or keyboard). The separate microphone button records a voice note. Swipe horizontally in the chat list to switch folders. Confirming text input sends it. Voice notes require microphone access and an explicit tap on Send. Swipe back to cancel. Settings control avatars, previews, photo loading and time stamps.

The preview supports the main chat list, older history, photos, videos, voice playback, captioned albums, polls, common service events and channel comment threads. Forum navigation, background notifications and media uploads from the gallery are outside this preview. A watch keyboard, audio codecs and microphone are device dependent.

## Build

Run `./gradlew :wear:testDebugUnitTest :wear:assembleDebug` with JDK 21. For Telegram access, supply API_ID and API_HASH in local.properties and the same TDLib JNI libraries used for the phone under tdlib/src/main/jniLibs. Without those inputs the APK runs the offline demo. The main branch Wear preview workflow restores the phone build's matching native library cache and packages the debug APK separately. If that cache expires, run the phone build first. Pull requests run without credentials.

The login QR is generated from the phone's ExpressiveQrCode source at build time. The rounded bookmark icon is from [Google Material Icons](https://github.com/google/material-design-icons/blob/master/src/action/bookmark/materialiconsround/24px.svg), licensed under Apache 2.0.
