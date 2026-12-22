# Локальные модели набора

В приложении две сети с архитектурой 16 → 24 → 12 → 1 и ReLU между слоями. На каждом выходном канале свой масштаб INT8. Параметры хранятся в TypingWeights.kt, а вычисления выполняет TypingRanker.kt. Входы — числовые признаки отдельного слова из короткого списка кандидатов. Итоговый балл ограничен и дополняет оценки словаря, контекста и геометрии.

TapFeatures.kt описывает касания и правки. Сеть применяется в обычном режиме для незнакомых слов от четырёх букв с полными данными касаний. В режиме SAFE остаётся прежняя оценка. Функция GlideDecoder.PathMatcher.features описывает путь для свайпа. При наличии английской CTC-гипотезы её вклад в выбор слова выше, чем вклад нового классификатора. Весовые коэффициенты проверялись на синтетических примерах. Не следует трактовать выход сети как вероятность, что пользователь хотел конкретное слово.

## Повторное обучение

Для обычной сборки достаточно уже сохранённых весов. Ниже приведены команды для PowerShell из корня проекта. На машине для обучения используются Python, NumPy и PyTorch. Все примеры генерируются локально. Переписка, история и ввод с устройства не нужны.

```powershell
.\gradlew.bat --offline -I tools/typing/train.gradle :app:testDebugUnitTest --tests '*TrainingSamples*'
python tools/typing/fit.py
.\gradlew.bat --offline :app:testDebugUnitTest :app:assembleRelease
```

Первая команда подключает генератор только на время этого запуска Gradle. Данные попадают в app/build/typing. Одна строка содержит 19 значений float32 в порядке big-endian. Первыми идут номер попытки, признак верной цели и базовая стоимость, затем 16 признаков в порядке вычисления Kotlin. Для свайпа учитываются жесты, у которых нужное слово попало в исходный список. Проверочная часть отделяется по номеру попытки до обучения. Отдельные слова могут повторяться в разных попытках.

Вторая команда перезаписывает TypingWeights.kt. После переобучения сверяйте контрольные оценки, напечатанные скриптом, с TypingRankerTest. При изменении порядка признаков обновите соответствующие тестовые векторы. Оценивайте число правильных исправлений, ложные замены и скорость, включая случаи, где нужная цель не попадает в короткий список.

## Распознавание траектории

Скрипт train_swipe.py дообучает локальную сеть SKNN v1 с двумя слоями BiGRU и функцией потерь CTC. Нужны NumPy и PyTorch только на компьютере для обучения. Для повторения прогона возьмите исходную модель до дообучения. Повторный запуск на уже обновлённом файле продолжит обучение с новых весов.

~~~powershell
python tools/typing/train_swipe.py original.bin candidate.bin --steps 1200 --batch-size 96
~~~

Скрипт чередует русский и английский словари, исключает последовательности клавиш из тестовых фраз и выделяет каждую семнадцатую оставшуюся последовательность для контроля. Он варьирует высоту рядов, скорость, срезание углов и погрешность пальца. Из контрольных точек с шагом в 100 пакетов сохраняется вариант с наименьшей суммой контрольных потерь. Выходной файл содержит веса FP16, которые существующий код C++ читает без дополнительных библиотек. Скрипт не заменяет файл приложения автоматически. Перед заменой app/src/main/assets/ml/swipe-model.bin сравните качество на одних и тех же жестах в SwipeAccuracyTest с включённым JNI. Обычный прогон без JNI проверяет геометрический поиск.

### Проверка со штатным декодером C++

В Developer PowerShell для Visual Studio x64 из корня проекта можно собрать JNI-библиотеку для компьютера. Переменная JAVA_HOME должна указывать на JDK. Для других систем поместите соответствующую библиотеку libmaterialboard_swipe.so или libmaterialboard_swipe.dylib в build/swipeCheck.

~~~powershell
$jni = (Resolve-Path app/src/main/jni).Path
$out = New-Item -ItemType Directory -Force build/swipeCheck
Push-Location $out
try {
    cl /nologo /LD /EHsc /std:c++17 /O2 /fp:fast /utf-8 "/I$env:JAVA_HOME/include" "/I$env:JAVA_HOME/include/win32" "/I$jni" "$jni/neural_swipe_jni.cpp" "$jni/swipekb/swipe_net.cpp" "$jni/swipekb/swipe_layout.cpp" /Fe:materialboard_swipe.dll
    if ($LASTEXITCODE) { throw "JNI build failed" }
} finally {
    Pop-Location
}
.\gradlew.bat --offline -I tools/typing/swipe.gradle :app:testDebugUnitTest --tests '*SwipeAccuracyTest*'
~~~

В app/build/eval/swipe.txt сохраняется проверка 720 жестов с контекстом, а в independent.txt ещё 800 с другими скоростями и без контекста. У второго набора слова берутся вне тестовых фраз и могут встречаться в обучающем словаре. Замеры времени на компьютере охватывают декодирование после отпускания, без отрисовки и Android InputConnection.

### Контроль вычислений в релизном режиме

В check_swipe.cpp зафиксированы 20 выходных значений для обновлённой модели. Проверка нужна с флагами релиза, так как оптимизатор может менять порядок вычислений. Сравнение для одноразового эмулятора x86_64 с NDK 28.2 можно воспроизвести следующими командами. Укажите серийный номер своего тестового эмулятора.

~~~powershell
$serial = "emulator-5560"
$cc = "$env:LOCALAPPDATA/Android/Sdk/ndk/28.2.13676358/toolchains/llvm/prebuilt/windows-x86_64/bin/clang++.exe"
$adb = "$env:LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe"
$jni = "app/src/main/jni"
New-Item -ItemType Directory -Force build/swipeCheck
& $cc --target=x86_64-linux-android26 -std=c++17 -O3 -ffast-math -static-libstdc++ "-I$jni" tools/typing/check_swipe.cpp "$jni/swipekb/swipe_net.cpp" "$jni/swipekb/swipe_layout.cpp" -o build/swipeCheck/check_swipe
if ($LASTEXITCODE) { throw "Native build failed" }
& $adb -s $serial push build/swipeCheck/check_swipe app/src/main/assets/ml/swipe-model.bin /data/local/tmp/
& $adb -s $serial shell chmod 755 /data/local/tmp/check_swipe
& $adb -s $serial shell /data/local/tmp/check_swipe /data/local/tmp/swipe-model.bin
~~~

После смены весов получить контрольные оценки можно на компьютере.

~~~powershell
python -c "from tools.typing.train_swipe import ROOT, reference_scores; print(reference_scores(ROOT/'app/src/main/assets/ml/swipe-model.bin').tolist())"
~~~

## Языковая модель

В поставляемом файле ruBERT входная и выходная матрицы используют одни и те же байты. Повторно обрабатывать этот файл не требуется. Для нового исходного экспорта с двумя матрицами можно выполнить следующую команду на компьютере с Python, NumPy, ONNX и ONNX Runtime.

```powershell
python tools/typing/compact_mlm.py original.onnx compact.onnx
```

Скрипт проверяет идентичность матриц с учётом транспонирования и равенство всех выходных оценок на 20 длинах контекста. Asset с расширением onnx должен оставаться без сжатия, поскольку NeuralLM открывает его через отображение участка APK в память. В релизном APK сжимаются нативные библиотеки. После установки Android распаковывает библиотеки под архитектуру устройства. Проверка при assembleRelease ограничивает размер файла APK до 170 000 000 байт.

## Дообучение на записях и языковые пакеты v1

Пути в командах указаны от корня проекта. На машине для обучения используются Python с requests, NumPy и PyTorch. Они не входят в APK. Для выборки [FUTO Swipe](https://huggingface.co/datasets/futo-org/swipe.futo.org) применяется лицензия MIT из `app/src/main/assets/ml/FUTO-LICENSE.txt`. Скачиваются разнесённые куски train и начала dev и test. Выборка не гарантирует разделение по людям. В build сохраняются слово, отношение сторон и координаты с относительным временем, без текста предложений и идентификаторов.

```powershell
python -B tools/typing/fetch_swipes.py
python -B tools/typing/fit_real.py app/src/main/assets/ml/swipe-model.bin build/real/real.bin build/real
```

Базовая модель остаётся в swipe-model.bin. После проверки качества и времени на устройстве файл real.bin можно скопировать в swipe-latin.bin. Выбор модели в приложении зависит от наличия как минимум 20 латинских клавиш. Учитывается и исходная геометрия жеста. Число точных CTC-последовательностей в fit_real.py не является долей правильно вставленных слов.

Сборка пакетов использует открытые данные [FrequencyWords](https://github.com/hermitdave/FrequencyWords) и [Tatoeba](https://tatoeba.org/en/downloads). Срезы меняются со временем. Для воспроизведения текущих пакетов оставляйте локальный кэш build/real/corpora. Проверяйте ответы о недоступных источниках и изменения каталога до подписания. Собирайте новую версию в пустом выходном каталоге. При смене набора языков обновите список в TypingPacks, привязки Languages и подписанную тестовую копию каталога.

```powershell
python -B tools/typing/packages.py fetch build
pwsh -File tools/typing/sign-packs.ps1
.\gradlew.bat --offline -I tools/typing/packs.gradle :app:testDebugUnitTest --tests "*PackAudit*"
```

Подпись выполняется только владельцем ключа в Windows CNG. Параметр -Initialize использовался при первом создании ключа. При его утрате новое приложение должно получить новый открытый ключ. В публичный каталог Worker language-assets/typing/v1 копируются только .pack, catalog.txt, index.txt, NOTICE.txt и списки авторов из build/real/assets/typing/v1. Сохраняйте доступность файлов прошлой версии на время кэширования каталога. Публикация не входит в сборку. Проверка PackAudit разбирает каждый пакет, воспроизводит перестановки и пропуски на частотных словах и записывает build/real/multilingual.tsv. Этот срез ограничен буквами основных клавиш и пропускает совпадения опечаток со словарными словами.
