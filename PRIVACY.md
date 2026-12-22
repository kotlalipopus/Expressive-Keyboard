# Privacy Policy — Expressive Keyboard

*Last updated: December 15, 2026*

Expressive Keyboard (`com.expressive.keyboard`) is an open-source Android keyboard developed by **kotlalipopus**. Your privacy is a core principle of the app: **we do not operate any backend servers, do not collect analytics or telemetry, and do not log or sell anything you type.**

---

## 1. Data Stored Locally on Your Device

All personal data remains on your device inside the app's private storage:
- **Personal dictionary and learned words** (disabled automatically in password fields and Incognito mode).
- **Clipboard history** (when enabled by you; never uploaded anywhere).
- **Settings, themes, custom fonts, backgrounds, and locally imported plugins/mods.**

You can clear learned words, clipboard history, or all app data at any time in the app settings or Android system settings.

---

## 2. Optional Network Features

Expressive Keyboard works completely offline for typing, swipe typing, autocorrect, emoji, and on-device AI proofreading (Gemini Nano via Android AICore). Internet access is used **only** when you explicitly invoke an online feature:

- **GIF search:** search queries are sent directly to the selected GIF provider (KLIPY / Giphy) subject to their privacy policies.
- **Translator:** text you explicitly enter into the translator panel is sent to the selected translation service.
- **AI proofreading / rewriting (optional):** if you configure an external AI provider (e.g., Anthropic Claude, OpenAI-compatible API, or a local server such as Ollama / LM Studio) with your own API key or URL, only the text you explicitly ask to proofread is sent directly from your device to that provider. API keys are stored encrypted on your device.
- When dictionary downloads are enabled, the keyboard fetches a signed catalog and selected language files from ai.expressivelauncher.dpdns.org. The server sees the requested language and the network address. These requests contain no typed words, gestures, or device identifiers. Automatic downloads pause in Incognito. [Sources and attribution](https://ai.expressivelauncher.dpdns.org/typing/v1/NOTICE.txt).
- **User-installed plugins/mods:** if you install a third-party mod that requests network access, its network requests are governed by that mod.
- **GitHub build only (not Play Store):** optional update checks query the GitHub Releases API for `kotlalipopus/Expressive-Keyboard`.

---

## 3. Permissions

- **Microphone (`RECORD_AUDIO`):** used only when you tap the voice input button, delegating speech recognition to Android's system SpeechRecognizer. Audio is not recorded or stored by Expressive Keyboard.
- **Vibration (`VIBRATE`):** haptic feedback on keypress.
- **Internet (`INTERNET`):** used only for the optional network features listed above.
- **Notification access (`BIND_NOTIFICATION_LISTENER_SERVICE`, optional):** used solely to display and control currently playing media (track title, play/pause/skip) in the keyboard media widget. Notification messages and personal content are filtered out and never stored or transmitted.
- **Photos / Media (`READ_MEDIA_IMAGES`, GitHub build only, optional):** used to detect newly taken screenshots for the clipboard panel. Not included in the Google Play build.

---

## 4. Children's Privacy

Expressive Keyboard does not knowingly collect personal information from anyone, including children under 13.

---

## 5. Contact

If you have questions about this Privacy Policy, please open an issue at:
https://github.com/kotlalipopus/Expressive-Keyboard/issues

---
---

# Политика конфиденциальности — Expressive Keyboard

*Дата обновления: 15 декабря 2026*

Expressive Keyboard (`com.expressive.keyboard`) — клавиатура с открытым исходным кодом от разработчика **kotlalipopus**. **Мы не используем собственные серверы, не собираем аналитику и телеметрию, не логируем и не передаём третьим лицам вводимый вами текст.**

## 1. Данные на устройстве

Все пользовательские данные хранятся исключительно локально на вашем устройстве:
- **Пользовательский словарь и выученные слова** (автоматически отключаются в полях паролей и в режиме инкогнито).
- **История буфера обмена** (если включена вами; никуда не отправляется).
- **Настройки, темы, шрифты, фоны и локально импортированные плагины/моды.**

Вы можете в любой момент очистить словарь, буфер обмена или все данные приложения.

## 2. Необязательные сетевые функции

Набор текста, свайп, автоисправление, эмодзи и локальное ИИ-исправление (Gemini Nano через Android AICore) работают полностью офлайн. Интернет используется **только** при явном вызове онлайн-функций:
- **Поиск GIF:** поисковый запрос отправляется напрямую выбранному GIF-сервису (KLIPY / Giphy).
- **Переводчик:** введённый вами в панель переводчика текст отправляется в выбранный сервис перевода.
- **ИИ-исправление через внешние API:** если вы сами указали ключ API (например, Claude, OpenAI-совместимый API или локальный Ollama / LM Studio), на этот сервер отправляется только текст, который вы сами попросили проверить. Ключи хранятся на устройстве в зашифрованном виде.
- При включённой загрузке словарей клавиатура получает подписанный каталог и файлы выбранного языка с ai.expressivelauncher.dpdns.org. Сервер видит язык и сетевой адрес. Запросы не содержат набранный текст, жесты или идентификаторы устройства. В инкогнито автоматическая загрузка приостанавливается. [Источники и авторы](https://ai.expressivelauncher.dpdns.org/typing/v1/NOTICE.txt).
- **Сборка для GitHub (не Google Play):** опциональная проверка обновлений обращается к GitHub Releases API репозитория `kotlalipopus/Expressive-Keyboard`.

## 3. Разрешения

- **Микрофон (`RECORD_AUDIO`):** только по нажатию кнопки голосового ввода через системный `SpeechRecognizer`. Клавиатура не записывает и не сохраняет аудио.
- **Вибрация (`VIBRATE`):** тактильный отклик клавиш.
- **Интернет (`INTERNET`):** только для перечисленных выше онлайн-функций.
- **Доступ к уведомлениям (`BIND_NOTIFICATION_LISTENER_SERVICE`, опционально):** используется исключительно для виджета управления плеером (название трека, пауза, переключение). Личные уведомления отфильтрованы, не сохраняются и никуда не передаются.
- **Доступ к фото (`READ_MEDIA_IMAGES`, только сборка GitHub, опционально):** автоподхват новых скриншотов в буфер обмена. В сборке для Google Play это разрешение отсутствует.

## 4. Контакты

По вопросам конфиденциальности: https://github.com/kotlalipopus/Expressive-Keyboard/issues
