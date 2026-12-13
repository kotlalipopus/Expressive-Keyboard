import java.util.Properties
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.security.MessageDigest
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Скачиваемые наборы — подробно у задачи packAssets ниже.
val emojiPackStyles = listOf("twemoji", "noto", "blob", "openmoji")
/** Папки assets, целиком уходящие в наборы. */
val packDirs = emojiPackStyles.map { "emoji/$it" }
/** Отдельные файлы assets, уходящие в наборы (.txt сжимаются в XZ внутри архива). */
val packFiles = listOf("dict/ru_bi.txt", "dict/ru_tri.txt", "dict/ru_more.txt")
/**
 * Нейросеть ruBERT-tiny2 (контекстные подсказки для русского и английского, ~54 МБ) и движок ONNX Runtime
 * (~12 МБ .so) тоже не входят в APK: их скачивает переключатель «Нейросетевые подсказки» (NeuralLM.kt).
 * Модель — общий набор "ai-model", движок — отдельный набор под каждую архитектуру ("ai-engine-<abi>").
 */
val aiModelFiles = listOf("ml/rubert_tiny2_mlm_int8.onnx", "ml/rubert_tiny2_vocab.txt")
/** Сингальская нейросеть sinhala-bert-small (~21 МБ, tools/ml/export_sinhala_bert.py) — набор "ai-model-si". */
val aiModelSiFiles = listOf("ml/sinhala_bert_small_int8.onnx", "ml/sinhala_bert_small_vocab.txt")
val onnxRuntimeVersion = "1.20.0"
val aiAbis = listOf("arm64-v8a", "armeabi-v7a")
val ortLibs = listOf("libonnxruntime.so", "libonnxruntime4j_jni.so")
/** id набора → пути в assets (папки или файлы). Пути ml/lib/… берутся из AAR ONNX Runtime (задача ortNativeLibs). */
val packSpecs: Map<String, List<String>> =
    emojiPackStyles.associate { "emoji-$it" to listOf("emoji/$it") } + mapOf("dict-ru" to packFiles) +
        mapOf("ai-model" to aiModelFiles, "ai-model-si" to aiModelSiFiles) +
        aiAbis.associate { abi -> "ai-engine-$abi" to ortLibs.map { "ml/lib/$abi/$it" } }


android {
    namespace = "com.expressive.keyboard"
    compileSdk = 35
    ndkVersion = "28.2.13676358"
    externalNativeBuild {
        ndkBuild {
            path = file("src/main/jni/Android.mk")
        }
    }

    defaultConfig {
        applicationId = "com.expressive.keyboard"
        minSdk = 26
        targetSdk = 35
        versionCode = 53
        versionName = "11.8.1"
        vectorDrawables {
            useSupportLibrary = true
        }
        // в APK остаются только нужные языки ресурсов библиотек
        resourceConfigurations += listOf("ru", "en")
        // QuickJS собирается только для ARM: это все телефоны; x86/x86_64 (эмуляторы, старые планшеты Intel)
        // добавляли к APK ~2 МБ. Без библиотеки моды работают на Rhino.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }

        // ключи GIF-сервисов — из local.properties (он не попадает в git): KLIPY_API_KEY=… и/или GIPHY_API_KEY=…
        val local = Properties().apply {
            val f = rootProject.file("local.properties")
            if (f.exists()) f.inputStream().use { load(it) }
        }
        buildConfigField("String", "KLIPY_API_KEY", "\"${local.getProperty("KLIPY_API_KEY", "").trim()}\"")
        buildConfigField("String", "GIPHY_API_KEY", "\"${local.getProperty("GIPHY_API_KEY", "").trim()}\"")
    }

    // своя подпись релиза — если в local.properties (он не попадает в git) указан keystore:
    // RELEASE_STORE_FILE=…, RELEASE_STORE_PASSWORD=…, RELEASE_KEY_ALIAS=…, RELEASE_KEY_PASSWORD=…
    // Без него релиз подписывается отладочным ключом, как раньше (иначе уже установленные копии не обновятся).
    val localProps = Properties().apply {
        val f = rootProject.file("local.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    val releaseStore = localProps.getProperty("RELEASE_STORE_FILE")?.let { rootProject.file(it) }?.takeIf { it.exists() }
    signingConfigs {
        getByName("debug") {
            enableV2Signing = true
            enableV3Signing = true
        }
        if (releaseStore != null) create("release") {
            storeFile = releaseStore
            storePassword = localProps.getProperty("RELEASE_STORE_PASSWORD")
            keyAlias = localProps.getProperty("RELEASE_KEY_ALIAS")
            keyPassword = localProps.getProperty("RELEASE_KEY_PASSWORD")
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            // ревизия git и путь к проекту не попадают в APK
            vcsInfo.include = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isDebuggable = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
        // API Material 3 Expressive (MaterialShapes, MotionScheme.expressive, LoadingIndicator) пока помечены экспериментальными
        freeCompilerArgs += "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        // проверки качества исправлений и свайпа гоняются на компьютере, без телефона
        unitTests.isReturnDefaultValues = true
    }

    lint {
        // lint-проверки из material3 1.5 (Expressive) собраны под более новый AGP и роняют lintVital — сборку не прерываем
        checkReleaseBuilds = false
    }

    androidResources {
        // большие словари попадают в APK сжатыми XZ (задача xzAssets ниже), исходные .txt — нет
        ignoreAssetsPatterns += xzAssetFiles().map { "!" + it.name }
        // скачиваемые наборы (стили эмодзи, большой русский словарь) в APK не входят — см. packAssets
        ignoreAssetsPatterns += packDirs.map { "!" + it.substringAfterLast('/') }
        ignoreAssetsPatterns += packFiles.map { "!" + it.substringAfterLast('/') }
        ignoreAssetsPatterns += (aiModelFiles + aiModelSiFiles).map { "!" + it.substringAfterLast('/') }
        // .xz уже сжат: в APK хранится как есть, без лишнего deflate и с быстрым чтением
        noCompress += "xz"
        // модели нейросетей читаются напрямую из APK, без распаковки
        noCompress += listOf("onnx", "bin")
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/*.version"
            excludes += "DebugProbesKt.bin"
            // метаданные Kotlin для рефлексии: kotlin-reflect в приложении не используется
            excludes += "kotlin/**.kotlin_builtins"
            excludes += "META-INF/*.kotlin_module"
            excludes += "META-INF/DEPENDENCIES"
            excludes += "META-INF/{LICENSE,LICENSE.txt,LICENSE.md,NOTICE,NOTICE.txt,NOTICE.md}"
            // Rhino: отладчик и консоль не входят в приложение, сообщения нужны только английские
            excludes += "org/mozilla/javascript/tools/**"
            excludes += "org/mozilla/javascript/resources/Messages_fr.properties"
        }
        jniLibs {
            // движок ONNX Runtime скачивается набором ai-engine-<abi>, в APK остаются только его классы
            excludes += ortLibs.map { "**/$it" }
            // .so хранятся в APK сжатыми: скачивать меньше (QuickJS сжимается вдвое)
            useLegacyPackaging = true
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Словари в XZ. Текстовые списки слов (dict/, ja/, zh/) — две трети APK; deflate внутри APK сжимает их
// хуже, чем LZMA2: XZ экономит ~3 МБ. В репозитории остаются .txt (их читают тесты и правят скрипты),
// а в APK кладутся <имя>.txt.xz; приложение читает их через AssetText. Словарь LZMA2 — 2 МБ:
// столько памяти нужно распаковщику (с настройками xz -9 по умолчанию было бы 64 МБ).
// ---------------------------------------------------------------------------------------------
fun xzAssetFiles(): List<File> {
    val root = file("src/main/assets")
    return listOf("dict", "ja", "zh").flatMap { dir ->
        File(root, dir).listFiles { f -> f.isFile && f.extension == "txt" && f.length() > 32 * 1024 }.orEmpty().toList()
    }.filter { it.relativeTo(root).invariantSeparatorsPath !in packFiles }.sortedBy { it.path }
}

// ---------------------------------------------------------------------------------------------
// Скачиваемые наборы. Стили эмодзи (по 3–4 МБ картинок) и большой русский словарь (пары, тройки, редкие
// слова) не кладутся в APK: приложение скачивает их из релиза «packs» этого репозитория, когда они нужны
// (Packs.kt). Имя архива содержит хэш содержимого, поэтому старые версии приложения продолжают находить
// свои архивы; в APK лежит packs/manifest.json с именами, размерами и SHA-256 для проверки.
// Workflow Release выкладывает build/packs/*.zip в релиз «packs».
// ---------------------------------------------------------------------------------------------
abstract class PackAssets : DefaultTask() {
    @get:Input abstract val specs: MapProperty<String, List<String>>
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val sources: ConfigurableFileCollection
    @get:Internal abstract val assetsRoot: DirectoryProperty
    /** Второй корень для файлов, которых нет в assets (библиотеки ONNX Runtime из AAR). */
    @get:Internal abstract val extraRoot: DirectoryProperty
    @get:OutputDirectory abstract val manifestDir: DirectoryProperty
    @get:OutputDirectory abstract val zipDir: DirectoryProperty

    @TaskAction
    fun build() {
        val root = assetsRoot.get().asFile
        val zips = zipDir.get().asFile.apply { deleteRecursively(); mkdirs() }
        val manifest = File(manifestDir.get().asFile.apply { deleteRecursively() }, "packs/manifest.json")
        manifest.parentFile.mkdirs()
        val options = org.tukaani.xz.LZMA2Options(9).apply { dictSize = 2 shl 20 }
        val entries = ArrayList<String>()
        for ((id, paths) in specs.get().toSortedMap()) {
            // путь в архиве — от того корня, где файл нашёлся: библиотеки из extraRoot иначе получали имя
            // «../../../build/ortNative/ml/lib/…», и Android отказывался распаковывать такой архив
            val files = paths.flatMap { p ->
                val base = if (File(root, p).exists()) root else extraRoot.get().asFile
                val f = File(base, p)
                val found = if (f.isDirectory) f.walkTopDown().filter { it.isFile }.toList() else listOf(f)
                found.map { it to it.relativeTo(base).invariantSeparatorsPath }
            }.sortedBy { it.second }
            val tmp = File(zips, "$id.tmp")
            var unpacked = 0L
            ZipOutputStream(tmp.outputStream().buffered()).use { zip ->
                for ((f, path) in files) {
                    require(!path.startsWith("../") && !path.startsWith("/")) { "pack $id: bad path $path" }
                    var name = path
                    var bytes = f.readBytes()
                    // большие тексты, модели и библиотеки сжимаются XZ; Packs.install распаковывает ml/*.xz обратно
                    if ((f.extension == "txt" && f.length() > 32 * 1024) || f.extension == "onnx" || f.extension == "so") {
                        val bo = ByteArrayOutputStream()
                        org.tukaani.xz.XZOutputStream(bo, options, org.tukaani.xz.XZ.CHECK_CRC32).use { it.write(bytes) }
                        bytes = bo.toByteArray()
                        name += ".xz"
                    }
                    unpacked += bytes.size
                    // STORED с постоянной датой: архив одинаков при каждой сборке, и его хэш не меняется
                    val e = ZipEntry(name).apply {
                        method = ZipEntry.STORED
                        size = bytes.size.toLong()
                        compressedSize = bytes.size.toLong()
                        crc = CRC32().also { it.update(bytes) }.value
                        setTimeLocal(LocalDateTime.of(2020, 1, 1, 0, 0))
                    }
                    zip.putNextEntry(e)
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
            val sha = MessageDigest.getInstance("SHA-256").digest(tmp.readBytes()).joinToString("") { "%02x".format(it) }
            val name = "$id-${sha.take(12)}.zip"
            val out = File(zips, name)
            tmp.renameTo(out)
            entries += """{"id":"$id","file":"$name","sha256":"$sha","size":${out.length()},"unpacked":$unpacked}"""
            logger.lifecycle("pack $name: ${out.length() / 1024} KB")
        }
        manifest.writeText(entries.joinToString(",\n", "[\n", "\n]\n"))
    }
}

// .so движка ONNX Runtime достаются из его AAR и раскладываются как ml/lib/<abi>/ для наборов ai-engine-<abi>
val ortNative: Configuration by configurations.creating { isTransitive = false }
dependencies { ortNative("com.microsoft.onnxruntime:onnxruntime-android:$onnxRuntimeVersion@aar") }
val ortNativeLibs = tasks.register<Sync>("ortNativeLibs") {
    from({ zipTree(ortNative.singleFile) }) {
        include(aiAbis.flatMap { abi -> ortLibs.map { "jni/$abi/$it" } })
        eachFile { path = "ml/lib/" + path.removePrefix("jni/") }
        includeEmptyDirs = false
    }
    into(layout.buildDirectory.dir("ortNative"))
}

val packAssets = tasks.register<PackAssets>("packAssets") {
    specs.set(packSpecs)
    sources.from(packSpecs.values.flatten().map { file("src/main/assets/$it") }.filter { it.exists() })
    sources.from(ortNativeLibs)
    assetsRoot.set(layout.projectDirectory.dir("src/main/assets"))
    extraRoot.set(layout.buildDirectory.dir("ortNative"))
    manifestDir.set(layout.buildDirectory.dir("generated/packManifest"))
    zipDir.set(layout.buildDirectory.dir("packs"))
}

abstract class XzAssets : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val sources: ConfigurableFileCollection
    @get:Internal abstract val assetsRoot: DirectoryProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun compress() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        val root = assetsRoot.get().asFile
        val options = org.tukaani.xz.LZMA2Options(9).apply { dictSize = 2 shl 20 }
        for (src in sources.files.sortedBy { it.path }) {
            val dst = File(out, src.relativeTo(root).path + ".xz")
            dst.parentFile.mkdirs()
            dst.outputStream().buffered().use { o ->
                org.tukaani.xz.XZOutputStream(o, options, org.tukaani.xz.XZ.CHECK_CRC32).use { x -> src.inputStream().use { it.copyTo(x) } }
            }
        }
    }
}

val xzAssets = tasks.register<XzAssets>("xzAssets") {
    sources.from(xzAssetFiles())
    assetsRoot.set(layout.projectDirectory.dir("src/main/assets"))
    outputDir.set(layout.buildDirectory.dir("generated/xzAssets"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(xzAssets, XzAssets::outputDir)
        variant.sources.assets?.addGeneratedSourceDirectory(packAssets, PackAssets::manifestDir)
    }
}

// ---------------------------------------------------------------------------------------------
// Ротация ключа подписи (APK Signature Scheme v3).
// 11.2.0 был собран в CI чужим ключом, и у всех, кто его поставил, подпись отличается от 11.1.9 и старше.
// Release APK подписывается цепочкой «ключ 11.2.0 → наш ключ» (signing/rotation.lineage):
// Android 9+ ставит обновление поверх обеих подписей без удаления приложения и без потери словаря.
// Старый ключ хранится вне репозитория, путь и пароли — в local.properties (ROTATION_OLD_*).
// ---------------------------------------------------------------------------------------------
abstract class RotationSignApk : DefaultTask() {
    @get:Internal abstract val apkDir: DirectoryProperty
    @get:Internal abstract val lineage: RegularFileProperty
    @get:Internal abstract val oldStore: RegularFileProperty
    @get:Internal abstract val oldStorePass: Property<String>
    @get:Internal abstract val oldAlias: Property<String>
    @get:Internal abstract val oldKeyPass: Property<String>
    @get:Internal abstract val newStore: RegularFileProperty
    @get:Internal abstract val newStorePass: Property<String>
    @get:Internal abstract val newAlias: Property<String>
    @get:Internal abstract val newKeyPass: Property<String>
    @get:Internal abstract val minSdk: Property<Int>

    private fun signer(name: String, store: File, storePass: String, alias: String, keyPass: String): com.android.apksig.ApkSigner.SignerConfig {
        val ks = runCatching {
            KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it, storePass.toCharArray()) } }
        }.getOrElse {
            KeyStore.getInstance("JKS").apply { store.inputStream().use { load(it, storePass.toCharArray()) } }
        }
        val key = ks.getKey(alias, keyPass.toCharArray()) as PrivateKey
        val certs = ks.getCertificateChain(alias).map { it as X509Certificate }
        return com.android.apksig.ApkSigner.SignerConfig.Builder(name, com.android.apksig.KeyConfig.Jca(key), certs).build()
    }

    @TaskAction
    fun sign() {
        val lin = com.android.apksig.SigningCertificateLineage.readFromFile(lineage.get().asFile)
        val old = signer("OLD", oldStore.get().asFile, oldStorePass.get(), oldAlias.get(), oldKeyPass.get())
        val new = signer("CERT", newStore.get().asFile, newStorePass.get(), newAlias.get(), newKeyPass.get())
        val apks = apkDir.get().asFile.listFiles { f -> f.extension == "apk" }.orEmpty()
        check(apks.isNotEmpty()) { "Release APK не найден в ${apkDir.get().asFile}" }
        for (apk in apks) {
            val src = File(apk.parentFile, apk.name + ".unrotated")
            apk.copyTo(src, overwrite = true)
            com.android.apksig.ApkSigner.Builder(listOf(old, new))
                .setSigningCertificateLineage(lin)
                .setMinSdkVersion(minSdk.get())
                .setMinSdkVersionForRotation(28)
                .setV1SigningEnabled(false)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .setInputApk(src)
                .setOutputApk(apk)
                .build()
                .sign()
            src.delete()
            val r = com.android.apksig.ApkVerifier.Builder(apk).setMinCheckedPlatformVersion(minSdk.get()).build().verify()
            check(r.isVerified && r.isVerifiedUsingV3Scheme) { "Подпись ${apk.name} не прошла проверку: ${r.errors}" }
            val got = r.v3SchemeSigners.first().certificate
            check(got == new.certificates.first()) { "${apk.name} подписан не тем ключом" }
            check(r.signingCertificateLineage?.size() == lin.size()) { "В ${apk.name} нет цепочки ротации ключа" }
            logger.lifecycle("${apk.name}: подписан с ротацией ключа (${lin.size()} сертификата в цепочке)")
        }
    }
}

run {
    val lp = Properties().apply {
        val f = rootProject.file("local.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    val lineageFile = rootProject.file("signing/rotation.lineage")
    val oldStore = lp.getProperty("ROTATION_OLD_STORE_FILE")?.let { file(it) }?.takeIf { it.exists() }
    val relStore = lp.getProperty("RELEASE_STORE_FILE")?.let { rootProject.file(it) }?.takeIf { it.exists() }
    val isCi = System.getenv("CI") == "true"
    if (lineageFile.exists() && oldStore == null && !isCi) {
        throw GradleException(
            "Нет старого ключа для ротации подписи: укажите ROTATION_OLD_STORE_FILE в local.properties. " +
                "Без него обновление не встанет у тех, кто поставил 11.2.0."
        )
    }
    if (lineageFile.exists() && oldStore != null) {
        val rotate = tasks.register<RotationSignApk>("rotationSignRelease") {
            dependsOn("packageRelease")
            apkDir.set(layout.buildDirectory.dir("outputs/apk/release"))
            lineage.set(lineageFile)
            this.oldStore.set(oldStore)
            oldStorePass.set(lp.getProperty("ROTATION_OLD_STORE_PASSWORD", ""))
            oldAlias.set(lp.getProperty("ROTATION_OLD_KEY_ALIAS", "release"))
            oldKeyPass.set(lp.getProperty("ROTATION_OLD_KEY_PASSWORD", lp.getProperty("ROTATION_OLD_STORE_PASSWORD", "")))
            if (relStore != null) {
                newStore.set(relStore)
                newStorePass.set(lp.getProperty("RELEASE_STORE_PASSWORD"))
                newAlias.set(lp.getProperty("RELEASE_KEY_ALIAS"))
                newKeyPass.set(lp.getProperty("RELEASE_KEY_PASSWORD"))
            } else {
                newStore.set(File(System.getProperty("user.home"), ".android/debug.keystore"))
                newStorePass.set("android")
                newAlias.set("androiddebugkey")
                newKeyPass.set("android")
            }
            minSdk.set(26)
            outputs.upToDateWhen { false }
        }
        tasks.matching { it.name == "assembleRelease" }.configureEach { dependsOn(rotate) }
    }
}

// Strong skipping (меньше лишних перекомпозиций: лямбды и нестабильные параметры тоже пропускаются, если не
// изменились) включён в компиляторе Compose по умолчанию с Kotlin 2.0.20 — отдельная настройка не нужна

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.06.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")

    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.6")
    implementation("androidx.savedstate:savedstate-ktx:1.2.1")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3:1.5.0-alpha13")
    implementation("androidx.compose.material:material-icons-extended")

    // пароли и логины из Google Паролей (и других служб автозаполнения) в строке подсказок, как в Gboard
    implementation("androidx.autofill:autofill:1.1.0")

    // исправление текста Gemini Nano прямо на телефоне (через AICore, без ключа и интернета)
    implementation("com.google.mlkit:genai-proofreading:1.0.0-beta1")

    implementation("io.coil-kt:coil-compose:2.6.0")
    implementation("io.coil-kt:coil-gif:2.6.0")

    // JavaScript для модов (плагинов со скриптами): чистая Java, работает в режиме интерпретатора
    implementation("org.mozilla:rhino:1.7.15")

    // распаковка словарей, которые лежат в APK в XZ (см. xzAssets): только декодер, ~40 КБ после R8
    implementation("org.tukaani:xz:1.10")

    // ставит baseline-профили Compose при установке: быстрее первый показ клавиатуры и прокрутка
    implementation("androidx.profileinstaller:profileinstaller:1.3.1")

    // Локальный нейросетевой движок ONNX Runtime для T9 (ruBERT-tiny2 INT8: русский + английский)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:$onnxRuntimeVersion")

    testImplementation("junit:junit:4.13.2")
}
