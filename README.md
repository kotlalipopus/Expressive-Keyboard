# Expressive Keyboard

An Android keyboard built with Kotlin, Jetpack Compose, and Material 3 Expressive components (`androidx.compose.material3`). Highly customizable with themes, neural glide typing, AI writing tools, and built-in/custom plugins.

> **Original Project & Credits:** Originally created by **[@kotlalipopus](https://github.com/kotlalipopus)** ([kotlalipopus/Expressive-Keyboard](https://github.com/kotlalipopus/Expressive-Keyboard)) with contributions from **[@PythonEather](https://github.com/PythonEather)**.  
> **Modified by Bhavneet** ([bhavneetv/Expressive-keyboard](https://github.com/bhavneetv/Expressive-keyboard)) under the [MIT License](LICENSE).

## Modifications in This Fork (by Bhavneet)

- **16 KB Page Size Compatibility:** Upgraded ONNX Runtime (`1.22.0`) for Android 15/16+ 16 KB ELF alignment support.
- **Spacebar Trackpad & 2nd-Finger Text Selection:** Hold spacebar to blur/disable surrounding keys and select text iOS-style with a second finger, plus all-direction cursor movement and improved background blur.
- **Quick Hold Actions & Custom Key Snippets:** Hold `C` / `V` / `X` / `A` / `Z` / `Y` for copy, paste, cut, select all, undo, redo; create custom key-value snippets linked to hold keys or suggestion chips.
- **Upgraded AI Writing Tools & Generate Screen:** Full-body comparison UI with word-level diff, side-swipe variant pager, `+ More` generation, staggered line-by-line skeleton shimmer, visible scrollbars, blinking prompt cursor, 5-second idle AI quick icon, and improved Groq API generation prompts.
- **Hinglish Glide & Auto-Complete:** Built-in Hinglish (Hindi + English) lexicon with a dedicated setting (**Settings → Gestures & speed → Glide & auto-complete language**) to choose the glide & autocomplete dictionary.
- **Built-in Coding Plugin:** Added `Coding` plugin with brackets, operators, arrows, developer cursor/navigation keys, and text-wrapping/case transforms.
- **Privacy, OTP & Productivity:** Auto-incognito in private browser tabs and selected apps, in-memory-only One-Tap OTP extraction (clipboard & notifications), Snippets manager panel, and privacy-safe numeric Typing Summary.
- **Emoji & Layout Improvements:** Bundled iOS emoji style, horizontal emoji grid option, flexible language key placement (`KEY` / `?123` / `Emoji` / `OFF`) + toolbar language switch, and unlinked auto-updater.

## Original Features

- **Typing:** word suggestions, autocorrect, neural glide (swipe) typing
- **Languages:** 90+ layouts; Chinese (Pinyin), Japanese (Romaji → Kana), Korean (Hangul), Indic scripts, and Hinglish
- **Emoji:** Unicode 16 emoji, search, skin tones, built-in styles (iOS, Twemoji, Noto, Blob, OpenMoji)
- **Designs:** Material 3 Expressive, Material 3, Liquid Glass, Classic, Neon, Neumorphism, Samsung-like, Nothing-like
- **Panels:** emoji, GIFs, clipboard, translator, voice input, snippets, plugins & coding tools
- **Privacy:** incognito mode, auto-incognito in private tabs/apps, password field protection

## Building from Source

```bash
git clone https://github.com/bhavneetv/Expressive-keyboard.git
cd Expressive-keyboard
./gradlew assembleDebug
```

Requirements:
- JDK 21 (or JDK 17+)
- Android SDK (`compileSdk 36`)
- Android NDK `28.2.13676358` (to build QuickJS & native swipe libraries)

## License

Licensed under the [MIT License](LICENSE).  
Copyright (c) 2026 [@kotlalipopus](https://github.com/kotlalipopus)  
Copyright (c) 2026 [@PythonEather](https://github.com/PythonEather)  
Modifications by Bhavneet.
