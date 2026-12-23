<p align="center"><img src="docs/logo.svg" width="112" height="112" alt="pixelGram"></p>

<h1 align="center">pixelGram Android</h1>

<p align="center"><a href="README.ru.md">Русский</a></p>

<p align="center"><a href="https://rookieenough.github.io/Orion-Data/app/?id=pixelgram"><img src="https://raw.githubusercontent.com/RookieEnough/Orion-Store/refs/heads/main/assets/orion-badge.png" alt="Get it on Orion Store" height="56"></a></p>

A Telegram client for Android written from scratch in Kotlin and Jetpack Compose with Material 3 Expressive, built on [TDLib](https://github.com/tdlib/td).

Companion of [pixelGram Desktop](https://github.com/JettaXP/pixelGram).

## Demo chats

Build and open the isolated debug app on a connected Android device with the following commands.

```sh
./gradlew :app:installDebug -PpixelgramTest=true
adb shell am start -n com.pixelgram.android.demo/com.pixelgram.android.MainActivity
```

The demo uses local sample chats. To render the chat list and appearance settings without a device, run the Robolectric tests. Images are written to `app/build/screens/`.

```sh
./gradlew :app:testDebugUnitTest --tests '*.Screens.chats' --tests '*.Screens.customTitle*' --tests '*.ChatListTitleTest'
```

## Screenshots

| | | |
|:-:|:-:|:-:|
| <img src="docs/screenshots/chats.png" width="240" alt="Chats"> | <img src="docs/screenshots/chat.png" width="240" alt="Chat"> | <img src="docs/screenshots/message_menu.png" width="240" alt="Message menu"> |
| <img src="docs/screenshots/player.png" width="240" alt="Player"> | <img src="docs/screenshots/profile.png" width="240" alt="Profile"> | <img src="docs/screenshots/pixel_settings.png" width="240" alt="pixelGram settings"> |

## Status

Early development. Working now: sign in by phone, code, 2FA password and QR; chat list with folders as chips and archive; chats with replies and swipe-to-reply; contacts; profile with an expressive QR code; active sessions; pixelGram Settings (theme, dynamic color, monochrome, avatar shapes, hidden phone number).

## Building

1. Build TDLib for Android (`example/android` in the TDLib repository, commit pinned in `.github/workflows/build.yml`) and put the resulting `.so` files into `tdlib/src/main/jniLibs/<abi>/`.
2. Add your Telegram API credentials from [my.telegram.org](https://my.telegram.org) to `local.properties`:
   ```
   API_ID=...
   API_HASH=...
   ```
3. Run `./gradlew :app:assembleDebug` (optionally `-PtargetAbi=arm64-v8a`).

CI does all of this automatically and caches the TDLib build.

## Credits

- [TDLib](https://github.com/tdlib/td) — Telegram Database Library
- [Mategram](https://github.com/MG-Devs-Team/Mategram) — design ideas for the numeric keypad and swipe-to-reply
- Material 3 Expressive by Google
- [Telegram for Android](https://github.com/DrKLO/Telegram/blob/eee720ef5e48e1c434f4c5a83698dc4ada34aaa9/TMessagesProj/src/main/java/org/telegram/ui/Adapters/DrawerLayoutAdapter.java#L261-L290) — original seasonal drawer icons and [holiday dates](https://github.com/DrKLO/Telegram/blob/4a0740dc2a41e53bbb563eee9dafdcf3999bb8d7/TMessagesProj/src/main/java/org/telegram/ui/ActionBar/Theme.java#L4255-L4272)
- [Google Fonts](https://fonts.google.com/metadata/fonts) — family names and categories for the font catalog

## License

GPL-3.0, see [LICENSE](LICENSE)
