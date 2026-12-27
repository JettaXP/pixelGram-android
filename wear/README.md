# pixelGram Wear preview

The first round-screen prototype uses official Wear Compose Material 3, with a chat list, conversation and local reply draft. Messages are demo data. Drafts stay on the watch and are never sent to Telegram.

Build with `./gradlew :wear:assembleDebug`. The Wear preview workflow uploads its APK as an Actions artifact. Phone builds ignore commits containing only Wear source and its workflow. Shared project changes still build the phone client.

The preview requires Wear OS 3 or later. It uses the phone application's package name for future Data Layer integration, with an independent namespace and APK. Use the existing signing identity before enabling phone integration. It currently declares itself non-standalone because Telegram sign-in has not been connected.

Next connect a minimal shared TDLib client, QR sign-in and 2FA, then replace demo chats with real messages. Test crown and bezel scrolling on physical Pixel Watch and Galaxy Watch devices, system text sizing, reply input and lifecycle behavior before a public release.

The rounded bookmark icon is from [Google Material Icons](https://github.com/google/material-design-icons/blob/master/src/action/bookmark/materialiconsround/24px.svg), licensed under Apache 2.0.
