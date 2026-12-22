package com.expressive.keyboard

/** A small dense layer with signed INT8 weights and one scale per output. */
internal class QuantizedLayer(
    private val bias: FloatArray,
    private val scale: FloatArray,
    private val weights: ByteArray
) {
    val size get() = bias.size

    fun apply(input: FloatArray, output: FloatArray, relu: Boolean = true) {
        var offset = 0
        for (i in bias.indices) {
            var sum = 0f
            for (j in input.indices) sum += weights[offset++].toInt() * input[j]
            val value = bias[i] + scale[i] * sum
            output[i] = if (relu) maxOf(0f, value) else value
        }
    }
}

/** Scores only the short list. Thread-local scratch holds numbers, never words or gestures. */
internal class TypingRanker(
    private val mean: FloatArray,
    private val inverseStd: FloatArray,
    private val first: QuantizedLayer,
    private val second: QuantizedLayer,
    private val last: QuantizedLayer
) {
    private val scratch = ThreadLocal.withInitial {
        arrayOf(FloatArray(mean.size), FloatArray(first.size), FloatArray(second.size), FloatArray(1))
    }

    fun score(features: FloatArray): Float {
        val (x, a, b, result) = scratch.get()!!
        for (i in mean.indices) x[i] = ((features[i] - mean[i]) * inverseStd[i]).coerceIn(-5f, 5f)
        first.apply(x, a)
        second.apply(a, b)
        last.apply(b, result, relu = false)
        return result[0]
    }
}
