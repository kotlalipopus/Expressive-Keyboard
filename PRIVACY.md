# Privacy Policy — Expressive Keyboard

*Last updated: January 2, 2027*

Expressive Keyboard (`com.expressive.keyboard`) is an open-source Android keyboard developed by **kotlalipopus**. Ordinary typing, suggestions, swipe typing and emoji run on your device. Some optional features use network services, including Expressive Cloud.

## 1. Data on your device

The keyboard stores its personal dictionary and learned words, clipboard history (when enabled), settings, themes, fonts, backgrounds and locally imported plugins/mods in app-private storage. Dictionary learning is disabled in password fields and Incognito mode. Clipboard history is local and is not included in the keyboard's settings backup. You can clear learned words, clipboard history or app data through the relevant app or Android settings.

## 2. Network features

- **GIF search:** queries go to the selected GIF provider (KLIPY / Giphy).
- **Translator:** text entered in the translator panel is sent to the translation service with source/target language information. The online preview can send text as you type in that panel, before you press Insert.
- **AI proofreading, rewriting and Kumo:** when an online AI feature or cloud fallback is used, Expressive Cloud can process the submitted text, task, language, mode, instructions, device identifier, selected model and, if applicable, supporter key. Assistant requests may include conversation messages, app diagnostics and tool descriptions. Expressive Cloud may route these requests to third-party model providers. If you configure a personal external provider or local server, requests may instead go there. API keys are stored on your device in encrypted form.
- **Voice input:** Android's system speech recognizer or an on-device recognizer may be used. When cloud Whisper voice input is used, the app records audio for the request and uploads it to Expressive Cloud, together with language, device identifier and, if applicable, model and supporter information. The recognition service processes the audio; optional AI cleanup can also process the resulting text.
- **Dictionary downloads:** the keyboard fetches a signed catalog and selected language files from ai.expressivelauncher.dpdns.org. These requests do not include typed text or gestures. Automatic dictionary downloads pause in Incognito. [Sources and attribution](https://ai.expressivelauncher.dpdns.org/typing/v1/NOTICE.txt).
- **App-interface language downloads (in builds supporting this feature):** catalog and selected translation packages are downloaded from locales.expressivelauncher.dpdns.org and cached locally. Requests identify the catalog and package, not the text you type.
- **Supporter services, Telegram sign-in and cloud backup:** Expressive Cloud processes device identifiers and labels, account/supporter information, and, when you use cloud backup, the exported settings payload. A cloud backup is stored on the server for later restoration. Local settings exports and cloud backups are distinct.
- **User-installed plugins/mods:** third-party mods with network access can send data they are permitted to access. Review their permissions before installing them.
- **GitHub build only (not Play Store):** optional update checks query the GitHub Releases API for `kotlalipopus/Expressive-Keyboard`.

## 3. Cloud processing and retention

Expressive Cloud uses Cloudflare infrastructure. Online AI and speech requests may be forwarded to the providers selected by the service or by your settings (for example, Groq for Whisper). These services have their own data-processing policies. Server operations may process IP addresses, request authentication data, usage/quota records and operational diagnostics (including provider/model, token counts, timing or errors).

The server can temporarily cache some text-editing inputs and results in memory for reuse. The cache's configured validity is five minutes; this is not a guarantee of deletion within five minutes from all systems. Account/supporter records and cloud backups are stored for their respective functions. Provider and infrastructure retention may differ; no universal deletion deadline is promised here.

## 4. Permissions

- **Microphone (`RECORD_AUDIO`):** used for voice input when invoked. Depending on the recognition mode, audio may be processed by the system recognizer, on-device recognition or the cloud speech service described above.
- **Vibration (`VIBRATE`):** haptic feedback.
- **Internet (`INTERNET`):** used for the network features, downloads, update checks and cloud services described above.
- **Notification access (`BIND_NOTIFICATION_LISTENER_SERVICE`, optional):** displays and controls currently playing media in the keyboard's media widget. The feature is intended for media metadata and controls, not personal notification messages.
- **Photos / Media (`READ_MEDIA_IMAGES`, GitHub build only, optional):** detects newly taken screenshots for the clipboard panel; not included in the Google Play build.

## 5. Children and contact

The keyboard is not designed to solicit children's personal information. For questions about privacy, cloud processing or deletion of account/backup data, please contact the developer via https://github.com/kotlalipopus/Expressive-Keyboard/issues. Do not include passwords, API keys, supporter keys, personal text or other sensitive information in a public issue.

---

# Политика конфиденциальности — Expressive Keyboard

*Дата обновления: 2 января 2027*

Expressive Keyboard (`com.expressive.keyboard`) — клавиатура с открытым исходным кодом от разработчика **kotlalipopus**. Обычный набор текста, подсказки, свайп и эмодзи работают на устройстве. Некоторые необязательные функции используют сетевые сервисы, в том числе Expressive Cloud.

## 1. Данные на устройстве

Пользовательский словарь, выученные слова, история буфера обмена (если включена), настройки, темы, шрифты, фоны и локально импортированные плагины/моды хранятся в закрытом хранилище приложения. Обучение словаря отключается в полях паролей и режиме инкогнито. История буфера локальна и не входит в резервную копию настроек клавиатуры. Вы можете очистить выученные слова, историю буфера или данные приложения в соответствующих настройках приложения или Android.

## 2. Сетевые функции

- **Поиск GIF:** запросы отправляются выбранному GIF-сервису (KLIPY / Giphy).
- **Переводчик:** текст, введённый в панель переводчика, отправляется сервису перевода вместе с информацией об исходном и целевом языках. При предварительном онлайн-переводе текст может отправляться по мере ввода в этой панели, ещё до нажатия кнопки вставки.
- **ИИ-исправление, переписывание и Kumo:** при использовании онлайн-ИИ или облачного резервного варианта Expressive Cloud может обрабатывать отправленный текст, тип задачи, язык, режим, инструкции, идентификатор устройства, выбранную модель и, при наличии, ключ поддержки. Запросы помощника могут включать сообщения диалога, диагностику приложения и описания инструментов. Expressive Cloud может передавать такие запросы сторонним поставщикам моделей. Если вы настроили свой внешний API или локальный сервер, запросы могут отправляться туда. Ключи API хранятся на устройстве в зашифрованном виде.
- **Голосовой ввод:** может использоваться системное или локальное распознавание речи. При облачном голосовом вводе Whisper приложение записывает звук для запроса и передаёт его в Expressive Cloud вместе с языком, идентификатором устройства и, при наличии, информацией о модели и поддержке. Сервис распознаёт речь; необязательное ИИ-исправление может дополнительно обработать полученный текст.
- **Загрузка словарей:** клавиатура получает подписанный каталог и файлы выбранного языка с ai.expressivelauncher.dpdns.org. Запросы не содержат набранный текст или жесты. Автоматическая загрузка словарей приостанавливается в инкогнито. [Источники и авторы](https://ai.expressivelauncher.dpdns.org/typing/v1/NOTICE.txt).
- **Загрузка языков интерфейса (в сборках с этой функцией):** каталог и выбранные пакеты переводов загружаются с locales.expressivelauncher.dpdns.org и сохраняются локально. Запросы указывают каталог и пакет, а не вводимый текст.
- **Поддержка проекта, вход через Telegram и облачная резервная копия:** Expressive Cloud обрабатывает идентификаторы и названия устройств, сведения об аккаунте/поддержке, а при использовании облачной копии — экспортированные настройки. Облачная копия хранится на сервере для последующего восстановления. Локальный экспорт и облачное резервное копирование — разные функции.
- **Плагины/моды:** сторонние моды с доступом к сети могут передавать данные, к которым им разрешён доступ. Проверяйте разрешения перед установкой.
- **Сборка для GitHub (не Google Play):** необязательная проверка обновлений обращается к GitHub Releases API репозитория `kotlalipopus/Expressive-Keyboard`.

## 3. Облачная обработка и хранение

Expressive Cloud использует инфраструктуру Cloudflare. Онлайн-запросы ИИ и распознавания речи могут передаваться поставщикам, выбранным сервисом или в ваших настройках (например, Groq для Whisper). У сторонних сервисов действуют собственные правила обработки данных. При работе сервера могут обрабатываться IP-адреса, данные аутентификации запроса, сведения об использовании и лимитах, а также техническая диагностика (включая поставщика, модель, количество токенов, время или ошибки).

Сервер может временно кешировать в памяти некоторые запросы текстового исправления и их результаты для повторного использования. Срок действительности кеша настроен на пять минут; это не гарантия удаления данных из всех систем за пять минут. Данные аккаунта/поддержки и облачные копии хранятся для работы соответствующих функций. Сроки хранения у поставщиков моделей и инфраструктуры могут отличаться; единый срок удаления здесь не заявляется.

## 4. Разрешения

- **Микрофон (`RECORD_AUDIO`):** используется для голосового ввода при его вызове. В зависимости от режима звук обрабатывается системным, локальным или описанным выше облачным сервисом.
- **Вибрация (`VIBRATE`):** тактильный отклик.
- **Интернет (`INTERNET`):** для перечисленных сетевых функций, загрузок, проверки обновлений и облачных сервисов.
- **Доступ к уведомлениям (`BIND_NOTIFICATION_LISTENER_SERVICE`, опционально):** показывает сведения о текущем воспроизведении и позволяет управлять плеером в виджете клавиатуры. Функция предназначена для медиа, а не личных уведомлений.
- **Доступ к фото/медиа (`READ_MEDIA_IMAGES`, только сборка GitHub, опционально):** автоподхват новых скриншотов в буфер обмена. В сборке Google Play не используется.

## 5. Дети и контакты

Клавиатура не предназначена для сбора персональных данных детей. По вопросам конфиденциальности, облачной обработки или удаления данных аккаунта и резервных копий обращайтесь к разработчику: https://github.com/kotlalipopus/Expressive-Keyboard/issues. Не указывайте пароли, API-ключи, ключи поддержки, личный текст или другие чувствительные данные в публичных issues.
