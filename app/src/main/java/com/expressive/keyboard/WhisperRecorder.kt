package com.expressive.keyboard

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.io.File

// ============================================================================
// ОПЦИОНАЛЬНЫЙ ГОЛОСОВОЙ ВВОД ЧЕРЕЗ GROQ WHISPER (whisper-large-v3-turbo)
// Записывает компактный моно-звук 16 кГц (M4A/AAC) во временный кэш,
// отправляет в общий Cloudflare Worker (/v1/whisper) и сразу удаляет файл.
// ============================================================================

class WhisperRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    @Volatile var isRecording: Boolean = false
        private set
    @Volatile var startedAtMs: Long = 0L
        private set

    fun maxAmplitude(): Int = if (!isRecording) 0 else runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)

    fun elapsedSeconds(): Int = if (!isRecording || startedAtMs <= 0L) 0 else ((SystemClock.elapsedRealtime() - startedAtMs) / 1000L).toInt().coerceAtLeast(0)

    fun start(): Result<Unit> = runCatching {
        stopAndDiscard()
        val file = File(context.cacheDir, "whisper_${System.currentTimeMillis()}.m4a")
        val rec = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        rec.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioChannels(1)
            setAudioSamplingRate(16_000)
            setAudioEncodingBitRate(32_000)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        recorder = rec
        outputFile = file
        startedAtMs = SystemClock.elapsedRealtime()
        isRecording = true
    }.onFailure {
        stopAndDiscard()
    }

    /** Останавливает запись и возвращает готовый файл (вызывающий должен удалить его после отправки). */
    fun stop(): File? {
        val rec = recorder
        val file = outputFile
        recorder = null
        outputFile = null
        isRecording = false
        startedAtMs = 0L
        if (rec != null) {
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }
        return file?.takeIf { it.exists() && it.length() > 128 }
    }

    fun stopAndDiscard() {
        val file = stop()
        runCatching { file?.delete() }
    }

    suspend fun stopAndTranscribe(
        lang: String,
        cleanAfter: Boolean,
        onRaw: (suspend (String) -> Unit)? = null
    ): Result<String> {
        val file = stop() ?: return Result.failure(IllegalStateException(tr("Запись слишком короткая")))
        return try {
            ExpressiveCloud.transcribeWhisper(context, file, lang, cleanAfter, onRaw)
        } finally {
            runCatching { file.delete() }
        }
    }
}
