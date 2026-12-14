# pixelGram Android

pixelGram Android is a Telegram client for Android. It is built with Kotlin and Jetpack Compose and uses TDLib to communicate with Telegram. The UI follows Material 3 Expressive guidelines.

## User interface

- Write the UI in Kotlin using Jetpack Compose. Use only Google's official Material 3 and Material 3 Expressive components from `androidx.compose.material3`.
- Build screens from existing components. Customize them using their public parameters, standard `Defaults` objects, and the app's `MaterialTheme`.
- Do not reimplement Material components in Java, Kotlin, or any other language. Do not use Android Views, `Canvas`, or custom drawing to imitate buttons, menus, dialogs, switches, or other controls.
- Do not add third-party libraries that imitate Material Design. If the current version lacks a component you need, combine official components to serve the same purpose.

## Code

Do not add comments to the code. Choose clear names and extract complex logic into separate functions.
