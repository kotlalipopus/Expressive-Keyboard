package com.expressive.keyboard

import kotlin.math.abs

/**
 * Умный поиск по настройкам на главном экране:
 * - охватывает все разделы и настройки (с русскими и английскими синонимами);
 * - ищет по нескольким словам сразу (каждое слово должно совпасть);
 * - исправляет забытую раскладку (например, «cdfqg» → «свайп», «икгк» → «blur»);
 * - прощает 1 опечатку в словах от 4 символов;
 * - ранжирует результаты по точности совпадения;
 * - передаёт ключ конкретной опции, чтобы страница прокрутилась прямо к ней и подсветила её.
 */
object SettingsSearch {
    data class Hit(
        val title: String,
        val page: SettingsPage,
        val targetKey: String = "",
        val isPage: Boolean = false
    )

    private data class Entry(
        val title: String,
        val page: SettingsPage,
        val keywords: String = "",
        val target: String = title
    )

    private val entries: List<Entry> = buildList {
        fun add(page: SettingsPage, title: String, keywords: String = "", target: String = title) {
            add(Entry(title, page, keywords, target))
        }

        // Темы
        add(SettingsPage.THEMES, "Темы", "оформление дизайн скин theme skin style", target = "")
        add(SettingsPage.THEMES, "Жидкое стекло", "liquid glass apple ios iphone прозрачный стекло блик")
        add(SettingsPage.THEMES, "Версия Liquid Glass", "старый классический v11.3.0 legacy classic liquid glass")
        add(SettingsPage.THEMES, "Слияние клавиш", "перемычки капли стекло key merging glass")
        add(SettingsPage.THEMES, "Стиль стекла", "стекло прозрачное матовое холодный лёд дымчатое tint glass")
        add(SettingsPage.THEMES, "Матовость клавиш", "frost frosted матовое стекло клавиши")
        add(SettingsPage.THEMES, "Внутренний блик", "highlight блик тень стекло")
        add(SettingsPage.THEMES, "Светлый ободок", "rim рамка кайма стекло")
        add(SettingsPage.THEMES, "Классика", "classic ios iphone стандартная обычная")
        add(SettingsPage.THEMES, "Samsung One UI", "самсунг oneui one ui samsung")
        add(SettingsPage.THEMES, "Nothing", "насинг точки матрица dot matrix")
        add(SettingsPage.THEMES, "Неоморфизм", "neumorph neumorphism мягкая объемная")
        add(SettingsPage.THEMES, "Неон", "neon свечение киберпанк glow")
        add(SettingsPage.THEMES, "Minecraft", "майнкрафт пиксели pixel игра")
        add(SettingsPage.THEMES, "Светлая или тёмная", "темная светлая ночь день amoled dark light theme mode", target = "Тема|Светлая или тёмная|Режим темы")
        add(SettingsPage.THEMES, "AMOLED", "амолед черный чёрный темная dark oled", target = "Тема|AMOLED|Режим темы")
        add(SettingsPage.THEMES, "Настройки темы", "скругление тени свечение контур шрифт акцент theme options", target = "Настройки темы|Общие настройки темы")
        add(SettingsPage.THEMES, "Скругление клавиш в теме", "углы радиус radius round", target = "Скругление клавиш в теме|Скругление клавиш|Общие настройки темы")
        add(SettingsPage.THEMES, "Шрифт в этой теме", "font шрифт темы", target = "Шрифт в этой теме|Общие настройки темы")
        add(SettingsPage.THEMES, "Красить в мой акцентный цвет", "акцент перекраска follow accent color")
        add(SettingsPage.THEMES, "Создать тему", "редактор своя тема кастомная theme editor")
        add(SettingsPage.THEMES, "Импорт темы", "json загрузить файл темы import theme")

        // Цвета
        add(SettingsPage.COLORS, "Цвета", "палитра окраска palette color", target = "")
        add(SettingsPage.COLORS, "Палитра Material You", "monet обои динамические цвета material you dynamic", target = "Палитра|Источник цветов")
        add(SettingsPage.COLORS, "Акцентный цвет", "акцент enter shift галочка подсветка accent color seed", target = "Акцент: Enter, Shift, нажатие, подсветка|Акцентный цвет")
        add(SettingsPage.COLORS, "Текст на акценте", "цвет значка enter accent text")
        add(SettingsPage.COLORS, "Клавиши букв", "цвет клавиш кнопок букв key color")
        add(SettingsPage.COLORS, "Текст на буквах", "цвет букв символов текста key text")
        add(SettingsPage.COLORS, "Служебные клавиши", "цвет шифт бэкспейс 123 пробел func")
        add(SettingsPage.COLORS, "Непрозрачность клавиш", "прозрачность кнопок альфа opacity alpha")
        add(SettingsPage.COLORS, "Подложка клавиш", "убрать кнопки без плашек прозрачные клавиши key background")
        add(SettingsPage.COLORS, "Прозрачность фона", "прозрачный фон клавиатуры bg transparency")
        add(SettingsPage.COLORS, "Вернуть цвета темы", "сброс цветов reset colors")

        // Фон и размытие
        add(SettingsPage.BACKGROUND, "Фон и размытие", "обои картинка фото видео блюр background wallpaper blur", target = "")
        add(SettingsPage.BACKGROUND, "Размытие под клавиатурой", "блюр прозрачность окна window blur backdrop")
        add(SettingsPage.BACKGROUND, "Сила размытия", "радиус блюра blur radius dp")
        add(SettingsPage.BACKGROUND, "Тени реагируют на наклон", "гироскоп датчик наклона динамические тени dynamic shadows")
        add(SettingsPage.BACKGROUND, "Выбрать фон", "фото картинка обои галерея видео photo video wallpaper", target = "Выбрать фон|Сменить фон|Фон клавиатуры")
        add(SettingsPage.BACKGROUND, "Размещение фона", "заполнить вписать растянуть масштаб ширина высота сдвиг crop zoom")
        add(SettingsPage.BACKGROUND, "Затемнение", "яркость фона dim darken")
        add(SettingsPage.BACKGROUND, "Статическое размытие фото", "блюр фото размыть картинку static blur")

        // Шрифт
        add(SettingsPage.FONT, "Шрифт", "начертание текст буквы font typeface", target = "")
        add(SettingsPage.FONT, "Толщина букв", "жирность тонкий жирный вес шрифта font weight bold light")
        add(SettingsPage.FONT, "Размер букв", "крупный мелкий шрифт масштаб букв font size scale")
        add(SettingsPage.FONT, "Загрузить свой шрифт", "ttf otf кастомный шрифт custom font")
        add(SettingsPage.FONT, "Менять шрифт в приложении", "шрифт интерфейс настройки app font ui")

        // Форма кнопок
        add(SettingsPage.BUTTON_SHAPES, "Форма кнопок", "печенька цветок волна круг выразительные формы expressive shape")
        add(SettingsPage.BUTTON_SHAPES, "Количество волн", "лепестки волны wave count")
        add(SettingsPage.BUTTON_SHAPES, "Глубина волн", "амплитуда волн wave amplitude")

        // Анимации
        add(SettingsPage.ANIMATIONS, "Анимации", "эффекты плавность движение animation motion", target = "")
        add(SettingsPage.ANIMATIONS, "Анимация нажатия", "пружина отклик клавиши press animation")
        add(SettingsPage.ANIMATIONS, "Сила анимации нажатия", "амплитуда масштаб нажатия")
        add(SettingsPage.ANIMATIONS, "Скорость нажатия клавиш", "быстро медленно speed")
        add(SettingsPage.ANIMATIONS, "Скорость переходов панелей", "скорость анимаций panel speed")
        add(SettingsPage.ANIMATIONS, "Анимация открытия клавиатуры", "появление открытие пружина open show animation")
        add(SettingsPage.ANIMATIONS, "Подсказка над клавишей", "анимация всплывающей буквы popup animation")
        add(SettingsPage.ANIMATIONS, "Переход между панелями", "волна каскад переключение панелей panel transition")
        add(SettingsPage.ANIMATIONS, "Свои анимации", "создать импорт экспорт анимаций custom animations")

        // Размеры
        add(SettingsPage.SIZE, "Размеры", "высота ширина масштаб геометрия size height width", target = "")
        add(SettingsPage.SIZE, "Высота клавиш", "высокая низкая клавиатура key height")
        add(SettingsPage.SIZE, "Скругление клавиш", "углы радиус закругление corner radius")
        add(SettingsPage.SIZE, "Промежуток между клавишами", "отступ зазор расстояние spacing gap")
        add(SettingsPage.SIZE, "Промежуток между рядами", "отступ между строками row spacing")
        add(SettingsPage.SIZE, "Отступы по бокам", "поля края side padding")
        add(SettingsPage.SIZE, "Отступ снизу", "высота снизу панель навигации bottom offset")
        add(SettingsPage.SIZE, "Режим одной руки", "одна рука сдвиг влево вправо one handed")
        add(SettingsPage.SIZE, "Плавающая клавиатура", "окошко перетаскивать floating keyboard")
        add(SettingsPage.SIZE, "Ширина клавиатуры", "планшет ширина клавиш keyboard width")
        add(SettingsPage.SIZE, "Размер клавиатуры в альбомной", "горизонтальная ориентация landscape")

        // Клавиши
        add(SettingsPage.KEYS, "Клавиши и кнопки", "кнопки элементы панель keys buttons", target = "")
        add(SettingsPage.KEYS, "Ряд цифр", "цифры сверху числовой ряд number row")
        add(SettingsPage.KEYS, "Цифровая клавиатура для чисел", "нампад телефон 4x4 number pad")
        add(SettingsPage.KEYS, "Подсказки на клавишах", "мелкие символы в углу hints")
        add(SettingsPage.KEYS, "Всплывающая буква при нажатии", "превью клавиши key preview popup")
        add(SettingsPage.KEYS, "Вид окна удержания", "панель круги квадраты фигуры popup style")
        add(SettingsPage.KEYS, "Контур клавиш", "обводка рамка границы borders")
        add(SettingsPage.KEYS, "Верхняя панель", "шапка убрать верхнюю панель header")
        add(SettingsPage.KEYS, "Скруглять верхние углы", "скругление углы верх без верхней панели rounded top corners edges")
        add(SettingsPage.KEYS, "Строка подсказок", "подсказки слов suggestions bar")
        add(SettingsPage.KEYS, "Подсказкам вся ширина", "прятать кнопки при наборе full width suggestions")
        add(SettingsPage.KEYS, "Панель редактирования", "курсор выделить копировать вставить edit bar")
        add(SettingsPage.KEYS, "Кнопка смены языка", "глобус язык на ?123 на эмодзи language globe key num emoji")
        add(SettingsPage.KEYS, "Удержание кнопки языка", "долгое нажатие глобуса globe long press")
        add(SettingsPage.KEYS, "Кнопка эмодзи", "смайлик кнопка emoji key")
        add(SettingsPage.KEYS, "Кнопка микрофона", "голос голосовой ввод mic voice")
        add(SettingsPage.KEYS, "Кнопка справа вверху", "действие кнопки микрофона mic action")
        add(SettingsPage.KEYS, "Клавиша слева от пробела", "запятая символ у пробела space left")
        add(SettingsPage.KEYS, "Клавиша справа от пробела", "точка символ у пробела space right")
        add(SettingsPage.KEYS, "Запятая и точка на странице ?123", "пунктуация punctuation")
        add(SettingsPage.KEYS, "Возврат к буквам со страницы ?123", "символы цифры пробел отправить enter оставаться на странице keep symbols open return")
        add(SettingsPage.KEYS, "Возврат к буквам после символа из меню", "символ меню плагины программирование возврат к буквам switch normal keyboard after symbol")
        add(SettingsPage.KEYS, "Раздельная клавиатура на широких экранах", "альбомная складной планшет split foldable landscape")
        add(SettingsPage.KEYS, "Удержание кнопки панели функций", "закрепить панель редактирование tools long press")

        // Раскладка и удержание
        add(SettingsPage.LAYOUT, "Свои места клавиш", "поменять клавиши местами редактор раскладки layout editor", target = "")
        add(SettingsPage.LONG_PRESS, "Символы при удержании", "свои символы долгое нажатие клавиши long press variants", target = "")

        // Панель функций и эмодзи
        add(SettingsPage.TOOLBAR, "Панель функций", "инструменты порядок кнопок меню отменить повторить toolbar undo redo", target = "")
        add(SettingsPage.EMOJI_STYLE, "Эмодзи и иконки", "смайлы стиль иконки emoji icons", target = "")
        add(SettingsPage.EMOJI_STYLE, "Стиль эмодзи", "twemoji noto blob openmoji ios apple шрифт эмодзи")
        add(SettingsPage.EMOJI_STYLE, "Показывать эмодзи горизонтально", "горизонтальная лента эмодзи horizontal emoji")
        add(SettingsPage.EMOJI_STYLE, "Размер эмодзи", "крупные мелкие смайлы emoji size")
        add(SettingsPage.EMOJI_STYLE, "Возврат к буквам после эмодзи", "закрывать эмодзи автоматически")
        add(SettingsPage.EMOJI_STYLE, "Заменить иконки кнопок", "свои иконки custom icons", target = "Заменить иконки кнопок|Иконки кнопок")

        // Языки и словарь
        add(SettingsPage.LANGUAGES, "Языки", "раскладки добавить язык словарь languages", target = "")
        add(SettingsPage.LANGUAGES, "Урду (Индия)", "urdu india урду индия ur-in", target = "Добавить язык")
        add(SettingsPage.LANGUAGES, "Бенгальский (фонетический)", "bangla bengali phonetic avro amar আমার бенгальский фонетический", target = "Добавить язык")
        add(SettingsPage.LANGUAGES, "Раскладка языка", "своя раскладка qwerty йцукен layout", target = "Включённые языки")
        add(SettingsPage.LANGUAGES, "Скачивать словарь автоматически", "словари загрузка dictionary download")
        add(SettingsPage.LANGUAGES, "Китайский (пиньинь)", "китайский pinyin zh", target = "Добавить язык")
        add(SettingsPage.LANGUAGES, "Японский (ромадзи → кана)", "японский romaji kana ja", target = "Добавить язык")
        add(SettingsPage.MY_WORDS, "Мой словарь", "свои слова добавить слово диакритика загрузить словарь my words", target = "")

        // Ввод и ИИ
        add(SettingsPage.TYPING, "Ввод и Т9", "печать автоисправление подсказки ии typing autocorrect", target = "")
        add(SettingsPage.TYPING, "Автоисправление", "т9 t9 опечатки исправлять слова autocorrect")
        add(SettingsPage.TYPING, "Подсказки эмодзи", "эмодзи смайлы подсказки emoji suggestions apple")
        add(SettingsPage.TYPING, "Кнопка ИИ при паузе", "ии пауза подсказки исправить ai fix idle suggestion")
        add(SettingsPage.TYPING, "Задержка кнопки ИИ при паузе", "ии пауза секунды задержка таймер ai fix pause delay seconds")
        add(SettingsPage.TYPING, "Вставка OTP-кодов в 1 касание", "otp код подтверждения смс whatsapp почта one tap otp")
        add(SettingsPage.TYPING, "Авто-инкогнито в приватных вкладках", "инкогнито приватный браузер chrome chatgpt incognito")
        add(SettingsPage.TYPING, "Приложения с авто-инкогнито", "chatgpt приватный браузер chrome brave incognito apps")
        add(SettingsPage.SNIPPETS, "Сниппеты", "шаблоны быстрая вставка snippets templates", target = "")
        add(SettingsPage.TEXT_SUMMARY, "Сводка набора", "скорость печати статистика слова в минуту wpm words summary", target = "")
        add(SettingsPage.TYPING, "Насколько смело исправлять", "сила автоисправления безопасное обычное strength")
        add(SettingsPage.TYPING, "Исправлять во всех приложениях", "везде поиск correct everywhere")
        add(SettingsPage.TYPING, "Системная проверка правописания", "орфография spellcheck")
        add(SettingsPage.TYPING, "Динамические зоны клавиш", "умные зоны как на iphone dynamic zones")
        add(SettingsPage.TYPING, "Заглавная в начале предложения", "автозаглавная шифт autocapitalize")
        add(SettingsPage.TYPING, "Точка двойным пробелом", "двойной пробел точка double space period")
        add(SettingsPage.TYPING, "Пробел после запятой", "автопробел знаки препинания auto space")
        add(SettingsPage.TYPING, "Знаки после пробела", "умная пунктуация smart punctuation")
        add(SettingsPage.TYPING, "Два дефиса — длинное тире", "тире дефис dash merge")
        add(SettingsPage.TYPING, "Калькулятор", "считать ответ после равно = calculator", target = "Ответ после знака «=»|Калькулятор")
        add(SettingsPage.TYPING, "Инкогнито", "приватный режим не запоминать слова буфер incognito")
        add(SettingsPage.TYPING, "Исправление текста ИИ", "нейросеть ai gemini claude openai groq openrouter languagetool api ключ", target = "Исправление текста ИИ|ИИ")

        // Жесты
        add(SettingsPage.GESTURES, "Жесты", "свайпы удержание пробел backspace gestures swipe", target = "")
        add(SettingsPage.GESTURES, "Свайп-набор", "не отрывая пальца glide swipe typing непрерывный ввод")
        add(SettingsPage.GESTURES, "След за пальцем", "линия свайпа хвост glide trail")
        add(SettingsPage.GESTURES, "Мгновенный ввод", "быстрый отклик при касании instant input")
        add(SettingsPage.GESTURES, "Свайп вверх по клавише", "быстрый символ свайп вверх flick")
        add(SettingsPage.GESTURES, "Чувствительность свайпа по клавише", "порог свайпа sensitivity")
        add(SettingsPage.GESTURES, "Свайп по пробелу", "курсор смена языка пробелом space swipe cursor")
        add(SettingsPage.GESTURES, "Выделение текста вторым пальцем с пробела", "выделение пробел курсор второй палец select text spacebar ios")
        add(SettingsPage.GESTURES, "Перемещение курсора во всех направлениях", "курсор все направления вверх вниз влево вправо all directions cursor")
        add(SettingsPage.GESTURES, "Удержание пробела", "долгое нажатие пробела space long press")
        add(SettingsPage.GESTURES, "Свайп влево по ⌫", "удаление слов свайпом бэкспейс backspace swipe")
        add(SettingsPage.GESTURES, "Ускорять удаление при удержании ⌫", "быстрое удаление слов fast backspace")
        add(SettingsPage.GESTURES, "Задержка удержания", "время долгого нажатия long press ms")
        add(SettingsPage.GESTURES, "Отправка долгим нажатием Enter", "удержание enter перенос строки")
        add(SettingsPage.GESTURES, "Парные скобки", "автоскобки кавычки auto pair")
        add(SettingsPage.GESTURES, "Свайп вниз скрывает клавиатуру", "закрыть клавиатуру свайпом swipe down hide")
        add(SettingsPage.GESTURES, "Быстрые действия при удержании", "shortcut keys copy paste cut select all undo redo c v x a z y")
        add(SettingsPage.GESTURES, "Удерживать C для копирования", "hold c copy shortcut")
        add(SettingsPage.GESTURES, "Удерживать V для вставки", "hold v paste shortcut")
        add(SettingsPage.GESTURES, "Удерживать X для вырезания", "hold x cut shortcut")
        add(SettingsPage.GESTURES, "Удерживать A для выделения всего", "hold a select all shortcut")
        add(SettingsPage.GESTURES, "Удерживать Z для отмены", "hold z undo shortcut")
        add(SettingsPage.GESTURES, "Удерживать Y для повтора", "hold y redo shortcut")
        add(SettingsPage.GESTURES, "Свои клавиши", "custom keys text shortcut snippet email suggestion hold key")

        // Буфер обмена
        add(SettingsPage.CLIPBOARD, "Буфер обмена и GIF", "история скопированное вставка гифки clipboard gif", target = "")
        add(SettingsPage.CLIPBOARD, "Быстрая вставка кнопкой буфера", "быстрая вставка клик буфер quick paste clipboard")
        add(SettingsPage.CLIPBOARD, "История буфера", "сохранять скопированное clipboard history")
        add(SettingsPage.CLIPBOARD, "Сколько хранить", "автоудаление время хранения записей clipboard keep")
        add(SettingsPage.CLIPBOARD, "Сколько записей", "лимит размер буфера clipboard size")
        add(SettingsPage.CLIPBOARD, "Скриншоты в буфер", "снимки экрана картинки screenshots")
        add(SettingsPage.CLIPBOARD, "Скрывать при начале печати", "прятать предложение вставки hide on type")
        add(SettingsPage.CLIPBOARD, "Ключ GIPHY API", "гифки giphy klipy gif api", target = "GIF|Ключ GIPHY API")

        // Отклик (вибрация и звук)
        add(SettingsPage.FEEDBACK, "Вибрация и звук", "отклик тактильный звук клавиш feedback haptics sound", target = "")
        add(SettingsPage.FEEDBACK, "Вибрация при нажатии", "вибро отдача haptics vibration")
        add(SettingsPage.FEEDBACK, "Характер отклика", "клик тик сильный свой haptic mode")
        add(SettingsPage.FEEDBACK, "Длительность и сила вибрации", "мс амплитуда vibration ms amplitude", target = "Длительность|Сила|Вибрация")
        add(SettingsPage.FEEDBACK, "Звук нажатия", "щелчки клавиш звук печати sound")
        add(SettingsPage.FEEDBACK, "Стиль звука", "механическая дерево пузырь стекло свой звук sound style")
        add(SettingsPage.FEEDBACK, "Громкость", "тише громче volume")

        // Энергосбережение
        add(SettingsPage.POWER, "Энергосбережение", "экономия заряда батарея eco battery power", target = "")
        add(SettingsPage.POWER, "Когда включать", "вместе с системой всегда никогда eco when")

        // ИИ-помощник, Поддержать, плагины, резервная копия, о приложении, главная
        add(SettingsPage.AI_ASSISTANT, "ИИ-помощник", "баги помощь диагностика починить настроить кумо ai assistant bug fix", target = "")
        add(SettingsPage.SUPPORTER, "Показывать плавающего Кумо", "кумо вернуть показать скрыть маскот kumo visible")
        add(SettingsPage.SUPPORTER, "Поддержать", "поддержать поддержка донат pro баланс telegram stars cloudtips бэкап канал лимиты expressive+ supporter", target = "")
        add(SettingsPage.TYPING, "Чистая диктовка (ИИ)", "голос диктовка эээ типо короче повторы паразиты voice clean")
        add(SettingsPage.TYPING, "Распознавание голоса Whisper (облако)", "whisper groq голос микрофон speech")
        add(SettingsPage.TYPING, "Язык голосового ввода", "голос микрофон язык другой voice language")
        add(SettingsPage.GESTURES, "Язык автодополнения и свайпа", "свайп автодополнение хинглиш hinglish hindlish hindi autocomplete glide language")
        add(SettingsPage.CLIPBOARD, "Масштаб плиток буфера", "размер буфера обмена компактный масштаб clipboard scale")
        add(SettingsPage.SIZE, "Отступ между эмодзи", "промежуток сетка эмодзи emoji spacing")
        add(SettingsPage.PLUGINS, "Плагины и моды", "скрипты js расширения plugins mods", target = "")
        add(SettingsPage.PLUGINS, "Импорт из файла", "установить плагин мод zip js json")
        add(SettingsPage.BACKUP, "Резервная копия и сброс", "бэкап экспорт импорт сброс настроек backup reset", target = "")
        add(SettingsPage.BACKUP, "Экспорт настроек", "сохранить настройки файл export")
        add(SettingsPage.BACKUP, "Импорт настроек", "восстановить настройки import")
        add(SettingsPage.BACKUP, "Сбросить настройки", "вернуть по умолчанию reset")
        add(SettingsPage.BACKUP, "Очистить выученные слова", "сброс словаря т9 clear learned")
        add(SettingsPage.BACKUP, "Очистить недавние эмодзи", "сброс недавних смайлов clear recents")
        add(SettingsPage.ABOUT, "О приложении", "версия обновления github язык интерфейса about updates", target = "")
        add(SettingsPage.HOME, "Язык приложения", "язык интерфейса русский english app language")
        add(SettingsPage.HOME, "Иконка приложения", "иконка значок лаунчер рабочий стол старая новая app icon")
        add(SettingsPage.HOME, "Классический вид настроек", "без нижней панели список classic ui")
        add(SettingsPage.HOME, "Предпросмотр клавиатуры", "мини клавиатура превью preview")
    }

    private const val EN_KEYS = "`qwertyuiop[]asdfghjkl;'zxcvbnm,./"
    private const val RU_KEYS = "ёйцукенгшщзхъфывапролджэячсмитьбю."

    private fun norm(s: String): String = s.trim().lowercase().replace('ё', 'е')

    /** Проверяет, соответствует ли заголовок пункта/секции целевому ключу из поиска. */
    fun matchesTarget(targetKey: String, candidateTitle: String): Boolean {
        if (targetKey.isBlank() || candidateTitle.isBlank()) return false
        val candRaw = norm(candidateTitle)
        val candTr = norm(tr(candidateTitle))
        for (part in targetKey.split('|')) {
            val tRaw = norm(part)
            if (tRaw.isEmpty()) continue
            val tTr = norm(tr(part))
            if (candRaw == tRaw || candTr == tTr || candRaw == tTr || candTr == tRaw) return true
            if (tRaw.length >= 6 && (candRaw.startsWith(tRaw) || candTr.startsWith(tTr))) return true
        }
        return false
    }

    private fun swapLayout(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            val ei = EN_KEYS.indexOf(c)
            if (ei >= 0) {
                sb.append(RU_KEYS[ei])
                continue
            }
            val ri = RU_KEYS.indexOf(c)
            if (ri >= 0) {
                sb.append(EN_KEYS[ri])
                continue
            }
            sb.append(c)
        }
        return sb.toString().replace('ё', 'е')
    }

    private fun editDistanceAtMost1(a: String, b: String): Boolean {
        if (abs(a.length - b.length) > 1) return false
        var i = 0
        var j = 0
        var diff = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) {
                i++
                j++
            } else {
                if (++diff > 1) return false
                when {
                    a.length > b.length -> i++
                    b.length > a.length -> j++
                    else -> {
                        // проверяем также перестановку двух соседних букв («шрфит» → «шрифт»)
                        if (i + 1 < a.length && a[i] == b[j + 1] && a[i + 1] == b[j]) {
                            i += 2
                            j += 2
                        } else {
                            i++
                            j++
                        }
                    }
                }
            }
        }
        return diff + (a.length - i) + (b.length - j) <= 1
    }

    private fun tokenScore(token: String, titleWords: List<String>, allWords: List<String>, titleFull: String, hayFull: String): Int {
        if (titleWords.any { it == token }) return 32
        if (titleWords.any { it.startsWith(token) }) return 26
        if (titleFull.contains(token)) return 20
        if (allWords.any { it == token }) return 18
        if (allWords.any { it.startsWith(token) }) return 14
        if (hayFull.contains(token)) return 10
        if (token.length >= 4) {
            if (titleWords.any { it.length >= 4 && editDistanceAtMost1(token, it.take(minOf(it.length, token.length + 1))) }) return 12
            if (allWords.any { it.length >= 4 && editDistanceAtMost1(token, it.take(minOf(it.length, token.length + 1))) }) return 7
        }
        return 0
    }

    private fun scoreQuery(q: String, title: String, hay: String): Int {
        if (q.isEmpty()) return 0
        val tokens = q.split(Regex("[\\s,.;:/()—–-]+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return 0
        val titleWords = title.split(Regex("[\\s,.;:/()—–-]+")).filter { it.isNotEmpty() }
        val allWords = hay.split(Regex("[\\s,.;:/()—–-]+")).filter { it.isNotEmpty() }
        var sum = 0
        for (tok in tokens) {
            val ts = tokenScore(tok, titleWords, allWords, title, hay)
            if (ts == 0) return 0
            sum += ts
        }
        // бонусы за цельную фразу в заголовке
        if (title == q) sum += 80
        else if (title.startsWith(q)) sum += 50
        else if (title.contains(q)) sum += 30
        else if (hay.contains(q)) sum += 12
        return sum
    }

    fun find(query: String): List<Hit> {
        val q0 = norm(query)
        if (q0.isEmpty()) return emptyList()
        val qSwap = swapLayout(q0)
        val candidates = ArrayList<Pair<Hit, Int>>()

        // 1) сами разделы настроек
        for (p in SettingsPage.entries) {
            if (p == SettingsPage.HOME || p == SettingsPage.THEME_EDITOR) continue
            val disp = tr(p.title)
            val tNorm = norm(disp)
            val hay = "$tNorm ${norm(p.title)} ${norm(tr(p.subtitle))} ${norm(p.subtitle)}"
            val s0 = scoreQuery(q0, tNorm, hay)
            val s1 = if (qSwap != q0) (scoreQuery(qSwap, tNorm, hay) * 4) / 5 else 0
            val best = maxOf(s0, s1)
            if (best > 0) candidates += Hit(disp, p, targetKey = "", isPage = true) to (best + 5)
        }

        // 2) конкретные пункты и синонимы
        for (e in entries) {
            val disp = tr(e.title)
            val tNorm = norm(disp)
            val pageNorm = "${norm(tr(e.page.title))} ${norm(e.page.title)}"
            val hay = "$tNorm ${norm(e.title)} ${norm(e.keywords)} $pageNorm"
            val s0 = scoreQuery(q0, tNorm, hay)
            val s1 = if (qSwap != q0) (scoreQuery(qSwap, tNorm, hay) * 4) / 5 else 0
            val best = maxOf(s0, s1)
            if (best > 0) candidates += Hit(disp, e.page, targetKey = e.target, isPage = e.target.isEmpty()) to best
        }

        val seen = LinkedHashSet<Pair<String, SettingsPage>>()
        return candidates
            .sortedByDescending { it.second }
            .mapNotNull { (hit, _) ->
                if (seen.add(hit.title to hit.page)) hit else null
            }
            .take(30)
    }
}
