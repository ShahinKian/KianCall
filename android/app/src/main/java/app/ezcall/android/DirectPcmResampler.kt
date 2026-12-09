package app.ezcall.android

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Stateful PCM16 LE conversion. One instance per direction; reset on discontinuity. */
internal class DirectPcmResampler(private val inputRate: Int, private val outputRate: Int) {
    init {
        require(inputRate in RATES && outputRate in RATES)
        require(inputRate == TRANSPORT || outputRate == TRANSPORT)
    }
    private val ratio = maxOf(inputRate, outputRate) / minOf(inputRate, outputRate)
    private val up = outputRate > inputRate
    private val taps = lowPass(minOf(inputRate, outputRate) * 0.42 / TRANSPORT)
    private val delay = DoubleArray(taps.size)
    private var cursor = 0
    private var phase = 0

    fun reset() { delay.fill(0.0); cursor = 0; phase = 0 }

    fun convert(pcm: ByteArray): ByteArray {
        require(pcm.size % 2 == 0)
        if (ratio == 1) return pcm.copyOf()
        val n = pcm.size / 2
        val count = if (up) Math.multiplyExact(n, ratio) else ((phase.toLong() + n) / ratio).toInt()
        val result = ByteArray(Math.multiplyExact(count, 2))
        var written = 0
        fun emit(value: Double) {
            val sample = value.roundToInt().coerceIn(-32768, 32767)
            result[written++] = sample.toByte()
            result[written++] = (sample shr 8).toByte()
        }
        for (i in 0 until n) {
            val value = ((pcm[2*i].toInt() and 255) or (pcm[2*i+1].toInt() shl 8)).toDouble()
            if (up) {
                repeat(ratio) { j ->
                    push(if (j == 0) value else 0.0)
                    emit(filtered() * ratio)
                }
            } else {
                push(value)
                phase++
                if (phase == ratio) { phase = 0; emit(filtered()) }
            }
        }
        check(written == result.size)
        return result
    }

    private fun push(sample: Double) { delay[cursor] = sample; cursor = (cursor + 1) % delay.size }
    private fun filtered(): Double {
        var index = (cursor + delay.size - 1) % delay.size
        var sum = 0.0
        for (tap in taps) {
            sum += tap * delay[index]
            if (--index < 0) index = delay.lastIndex
        }
        return sum
    }

    private companion object {
        const val TRANSPORT = 48000
        val RATES = setOf(8000, 16000, TRANSPORT)
        fun lowPass(cutoff: Double): DoubleArray {
            val size = 145
            val center = (size - 1) / 2
            val values = DoubleArray(size) { i ->
                val x = i - center
                val sinc = if (x == 0) 2 * cutoff else sin(2 * PI * cutoff * x) / (PI * x)
                val w = 0.42 - 0.5 * cos(2 * PI * i / (size - 1)) + 0.08 * cos(4 * PI * i / (size - 1))
                sinc * w
            }
            val gain = values.sum()
            return DoubleArray(size) { values[it] / gain }
        }
    }
}
