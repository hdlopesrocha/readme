package com.pdfreader.feature.tts.voice

/** Minimal RIFF/WAVE header parser used to validate synthesised audio and measure duration. */
object WavUtil {
    data class WavInfo(
        val sampleRate: Int,
        val channels: Int,
        val byteRate: Int,
        val dataBytes: Long,
        val durationMs: Long,
    )

    fun isValidHeader(header: ByteArray): Boolean =
        header.size >= 12 &&
            String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(header, 8, 4, Charsets.US_ASCII) == "WAVE"

    /**
     * Parses the beginning of a WAV file. [header] should contain at least the first few
     * hundred bytes; [fileLength] is the total file size in bytes.
     */
    fun parse(header: ByteArray, fileLength: Long): WavInfo? {
        if (!isValidHeader(header) || fileLength <= 44) return null
        var offset = 12
        var byteRate = 0
        var sampleRate = 0
        var channels = 0
        var dataBytes = -1L
        while (offset + 8 <= header.size) {
            val id = String(header, offset, 4, Charsets.US_ASCII)
            val size = leInt(header, offset + 4).toLong() and 0xFFFFFFFFL
            if (id == "fmt " && offset + 8 + 16 <= header.size) {
                val fmt = offset + 8
                channels = leShort(header, fmt + 2)
                sampleRate = leInt(header, fmt + 4)
                byteRate = leInt(header, fmt + 8)
                if (byteRate <= 0 && sampleRate > 0) byteRate = sampleRate * channels.coerceAtLeast(1) * 2
            } else if (id == "data") {
                val dataStart = offset + 8
                dataBytes = if (size == 0L || size == 0xFFFFFFFFL || dataStart + size > fileLength) {
                    (fileLength - dataStart).coerceAtLeast(0)
                } else {
                    size
                }
                break
            }
            val next = offset + 8 + size + (size and 1L)
            if (next <= offset || next > header.size) break
            offset = next.toInt()
        }
        if (byteRate <= 0 || dataBytes <= 0) return null
        val durationMs = (dataBytes * 1000L / byteRate).coerceAtLeast(1L)
        return WavInfo(sampleRate, channels, byteRate, dataBytes, durationMs)
    }

    private fun leInt(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16) or
            ((b[offset + 3].toInt() and 0xFF) shl 24)

    private fun leShort(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or ((b[offset + 1].toInt() and 0xFF) shl 8)
}
