package com.expressive.keyboard

import android.content.Context
import dalvik.system.PathClassLoader
import java.io.File

/** Один прогон маскированной языковой модели: логиты словаря на позиции [MASK]. */
interface MaskModel {
    fun logits(ids: LongArray, maskPos: Int): FloatArray?
    fun close()
}

/**
 * Запуск ONNX Runtime из скачанного набора ai-engine-<abi> (Packs.kt). Его .so лежат в
 * files/packs/root/ml/lib/<abi>, а ONNX Runtime на Android ищет библиотеку только через
 * System.loadLibrary — то есть в путях загрузчика классов. Поэтому ai.onnxruntime.* и OrtMaskModel
 * загружаются из того же APK отдельным загрузчиком, у которого путь к библиотекам — папка набора.
 */
internal object AiEngine {
    private val ISOLATED = listOf("ai.onnxruntime.", "com.expressive.keyboard.ort.")

    private class EngineClassLoader(apk: String, libDir: String, parent: ClassLoader) : PathClassLoader(apk, libDir, parent) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            if (ISOLATED.none { name.startsWith(it) }) return super.loadClass(name, resolve)
            synchronized(this) {
                return findLoadedClass(name) ?: runCatching { findClass(name) }.getOrElse { super.loadClass(name, resolve) }
            }
        }
    }

    @Volatile private var loader: ClassLoader? = null

    /** Папка с .so движка, если набор скачан и подходит телефону. */
    fun libDir(context: Context): File? {
        val id = Packs.aiEngine(context) ?: return null
        val dir = File(Packs.root(context), "ml/lib/" + id.removePrefix("ai-engine-"))
        return dir.takeIf { File(it, "libonnxruntime.so").isFile && File(it, "libonnxruntime4j_jni.so").isFile }
    }

    fun open(context: Context, modelPath: String): MaskModel {
        val app = context.applicationContext
        val lib = libDir(app) ?: throw IllegalStateException("ONNX Runtime pack is not installed")
        val cl = loader ?: synchronized(this) {
            loader ?: run {
                val info = app.applicationInfo
                val apks = listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()
                EngineClassLoader(apks.joinToString(File.pathSeparator), lib.absolutePath, AiEngine::class.java.classLoader!!)
            }.also { loader = it }
        }
        return Class.forName("com.expressive.keyboard.ort.OrtMaskModel", true, cl)
            .getConstructor(String::class.java)
            .newInstance(modelPath) as MaskModel
    }
}
