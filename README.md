# Expressive Keyboard

An Android keyboard built with Kotlin, Jetpack Compose and the Material 3 Expressive components
(`androidx.compose.material3` 1.5): `MaterialExpressiveTheme` with the expressive motion scheme,
`MaterialShapes`, `LoadingIndicator`, wavy progress indicators and connected toggle button groups.
Highly customizable and extensible with plugins and JavaScript mods.

<!-- Add 2–3 screenshots here, for example:
<p>
  <img src="screenshots/keyboard.png" width="250">
  <img src="screenshots/settings.png" width="250">
</p>
-->

## Download

Get the latest APK from [Releases](https://github.com/kotlalipopus/Expressive-Keyboard/releases/latest).

Requires Android 8.0 or newer.

## Features

- **Typing:** word suggestions, autocorrect, glide (swipe) typing
- **Languages:** 90+ layouts; Chinese (Pinyin, simplified and traditional) and Japanese (Romaji → Kana) input; Indic scripts (InScript)
- **Emoji:** all Unicode 16 emoji, search in English and Russian, skin tones, built-in styles (Twemoji, Noto, Blob, OpenMoji)
- **First-run setup:** new users pick a theme, how many expressive shapes they want and which features to keep
- **Designs:** Material 3 Expressive, Material 3 (Google guidelines), Liquid Glass, Classic, Neon, Neumorphism, Samsung-like, Nothing-like — one tap
- **Shapes:** lots of shapes, accents only, or no shapes at all (Settings → Colors & background)
- **App language:** Russian or English
- **Panels:** emoji, GIFs, clipboard, translator, voice input
- **Look:** Material You colors, themes and skins, custom fonts (.ttf/.otf), a photo from your gallery behind the keys
- **Layout:** key height and corner radius, spacing, keyboard width, one-handed mode
- **Feedback:** adjustable vibration and sound
- **Privacy:** incognito mode; suggestions and dictionary learning are turned off in password fields
- **Plugins and mods:** custom buttons, shortcuts, layouts, themes and JavaScript scripts that can draw and animate over the keyboard, press keys and change layouts on the fly

## Installation

1. Download and install the APK from [Releases](https://github.com/kotlalipopus/Expressive-Keyboard/releases/latest).
2. Open the app and enable the keyboard in system settings.
3. Select Expressive Keyboard as your input method.

## Permissions

| Permission | Why |
|---|---|
| Internet | GIF search (KLIPY / Giphy), translator, optional cloud AI and Whisper, dictionary and interface-language downloads (where supported), supporter services, cloud backup, update checks, and mods with network permission |
| Microphone | Voice input; system, local or cloud recognition depending on the selected mode |
| Vibration | Haptic feedback on key press |

Ordinary typing and local suggestions run on your device. Optional online features such as
translator, cloud Kumo and Whisper may send the material you submit (including live translation
previews or voice audio) to online services. See the [Privacy Policy](PRIVACY.md) for details.

## Plugins and mods

Plugins are imported in **Settings → Plugins and mods**. The format and JavaScript API are described
in [PLUGINS.md](PLUGINS.md) (in Russian); examples live in [`app/src/main/assets/plugins`](app/src/main/assets/plugins).

## Building from source

You need Android Studio (or JDK 17 and Android SDK 36). The project uses compileSdk 36 and targetSdk 36; see the Gradle configuration for the current Compose dependencies.

```bash
git clone https://github.com/kotlalipopus/Expressive-Keyboard.git
cd Expressive-Keyboard
./gradlew assembleDebug
```

Install Android NDK (Side by side) version `28.2.13676358` from the Android Studio SDK Manager to build QuickJS.
The APK will be in `app/build/outputs/apk/debug/`.

For a custom build, optional GIF provider keys can be supplied in the root `local.properties` file
using `KLIPY_API_KEY=...` and/or `GIPHY_API_KEY=...`. Do not commit keys. Build-time keys may be
embedded in the generated APK; do not treat them as confidential secrets in a distributed build.

## License

[MIT](LICENSE)
