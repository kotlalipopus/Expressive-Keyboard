package com.expressive.keyboard.ort

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.expressive.keyboard.MaskModel
import java.nio.LongBuffer

/**
 * Прогон ruBERT-tiny2 через ONNX Runtime. Этот класс и ai.onnxruntime.* загружаются отдельным загрузчиком
 * классов (AiEngine), который находит скачанные .so движка: в APK их нет. Остальной код видит только MaskModel.
 */
class OrtMaskModel(modelPath: String) : MaskModel {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession = env.createSession(modelPath, OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(2)
        setInterOpNumThreads(1)
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
    })

    override fun logits(ids: LongArray, maskPos: Int): FloatArray? =
        OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1L, ids.size.toLong())).use { tIds ->
            OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(maskPos.toLong())), longArrayOf(1L)).use { tMask ->
                session.run(mapOf("input_ids" to tIds, "mask_index" to tMask)).use { result ->
                    when (val out = result[0].value) {
                        is Array<*> -> (out[0] as? FloatArray)?.copyOf()
                        is FloatArray -> out.copyOf()
                        else -> null
                    }
                }
            }
        }

    override fun close() = session.close()
}
