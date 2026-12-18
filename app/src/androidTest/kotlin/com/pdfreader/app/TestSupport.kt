package com.pdfreader.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.ParcelFileDescriptor
import com.pdfreader.core.pdfengine.engine.PdfFileProvider
import java.io.File
import java.io.FileOutputStream
import java.net.URI

/** Local-file PdfFileProvider used by instrumented tests (no SAF needed). */
class TestFileProvider : PdfFileProvider {
    override fun openDescriptor(uri: String): ParcelFileDescriptor {
        val file = toFile(uri)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun localFile(uri: String, cacheKey: String): File = toFile(uri)

    override fun isAccessible(uri: String): Boolean = toFile(uri).exists()

    fun toFile(uri: String): File = if (uri.startsWith("file:")) File(URI(uri)) else File(uri)
}

/**
 * Generates a deterministic test PDF with the platform PdfDocument API.
 * Page 0 has a title, an English chapter heading, paragraphs; page 1 has a Portuguese chapter.
 */
fun createTestPdf(
    context: Context,
    name: String,
    pages: Int = 5,
    withText: Boolean = true,
    pageWidth: Int = 595,
    pageHeight: Int = 842,
    linesPerPage: Int = 10,
): File {
    val file = File(context.cacheDir, name)
    val document = PdfDocument()
    val titlePaint = Paint().apply { color = Color.BLACK; textSize = 24f; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD) }
    val headingPaint = Paint().apply { color = Color.BLACK; textSize = 17f; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD) }
    val bodyPaint = Paint().apply { color = Color.BLACK; textSize = 11f; typeface = Typeface.SERIF }
    try {
        for (p in 0 until pages) {
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, p + 1).create()
            val page = document.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)
            if (withText) {
                var y = 60f
                if (p == 0) {
                    canvas.drawText("The Art of Reading PDFs", 60f, y, titlePaint); y += 34f
                    canvas.drawText("Chapter 1", 60f, y, headingPaint); y += 26f
                } else if (p == 1) {
                    canvas.drawText("Capítulo 2", 60f, y, headingPaint); y += 26f
                } else {
                    canvas.drawText("Chapter ${p + 1}", 60f, y, headingPaint); y += 26f
                }
                var line = 0
                while (line < linesPerPage && y < pageHeight - 80) {
                    val text = when {
                        p == 1 && line % 3 == 0 -> "Este documento contém texto em português europeu para leitura assistida."
                        p == 1 && line % 3 == 1 -> "O utilizador pode ouvir o texto enquanto acompanha a página."
                        line % 3 == 0 -> "Incremental speech synthesis starts as soon as the first chunk is ready."
                        line % 3 == 1 -> "The reader follows the story while text and audio stay synchronized."
                        else -> "Generated page ${p + 1} line ${line + 1} of the test document."
                    }
                    canvas.drawText(text, 60f, y, bodyPaint)
                    y += 16f
                    line++
                }
                if (p > 0) {
                    canvas.drawText("${p + 1}", pageWidth / 2f - 4f, pageHeight - 30f, bodyPaint)
                }
            } else {
                // Scanned-like page: only graphics, no text layer.
                val paint = Paint().apply { color = Color.DKGRAY; style = Paint.Style.STROKE; strokeWidth = 6f }
                canvas.drawRect(80f, 120f, pageWidth - 80f, pageHeight - 120f, paint)
                canvas.drawCircle(pageWidth / 2f, pageHeight / 2f, 120f, paint)
            }
            document.finishPage(page)
        }
        FileOutputStream(file).use { out -> document.writeTo(out) }
    } finally {
        document.close()
    }
    return file
}

fun Bitmap.nonWhitePixelCount(step: Int = 7): Int {
    var count = 0
    var y = 0
    while (y < height) {
        var x = 0
        while (x < width) {
            if (getPixel(x, y) != Color.WHITE) count++
            x += step
        }
        y += step
    }
    return count
}

/** Writes a WAV file with a quiet sine tone so playback advances in real time. */
fun writeToneWav(file: File, durationMs: Int, sampleRate: Int = 16000, frequency: Double = 440.0): File {
    val samples = sampleRate * durationMs / 1000
    val dataSize = samples * 2
    val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    header.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
    header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
    header.put("data".toByteArray()).putInt(dataSize)
    FileOutputStream(file).use { out ->
        out.write(header.array())
        val pcm = java.nio.ByteBuffer.allocate(dataSize).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until samples) {
            val value = (kotlin.math.sin(2.0 * Math.PI * frequency * i / sampleRate) * 2000).toInt().toShort()
            pcm.putShort(value)
        }
        out.write(pcm.array())
    }
    return file
}

/**
 * Generates a PDF whose headings are drawn glyph by glyph with uniform letter tracking and
 * wider gaps between words (as many typesetting tools do for display headings), plus normal
 * body text. Extracted headings must keep correct word boundaries.
 */
fun createLetterSpacedPdf(context: Context, name: String): File {
    val file = File(context.cacheDir, name)
    val document = PdfDocument()
    val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
    val canvas = page.canvas
    canvas.drawColor(Color.WHITE)
    val spaced = Paint().apply { color = Color.BLACK; textSize = 20f; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD) }
    val spacedSmall = Paint().apply { color = Color.BLACK; textSize = 14f; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD) }
    val body = Paint().apply { color = Color.BLACK; textSize = 11f; typeface = Typeface.SERIF }

    fun drawTracked(text: String, x: Float, y: Float, paint: Paint, trackingEm: Float) {
        val tracking = paint.textSize * trackingEm
        var cx = x
        for (ch in text) {
            if (ch == ' ') {
                cx += paint.measureText(" ") + tracking * 2.4f
                continue
            }
            val glyph = ch.toString()
            canvas.drawText(glyph, cx, y, paint)
            cx += paint.measureText(glyph) + tracking
        }
    }

    var y = 90f
    drawTracked("2 Previous Work", 60f, y, spaced, 0.35f); y += 40f
    drawTracked("2.1 Binary Segmented Data", 60f, y, spacedSmall, 0.22f); y += 36f
    canvas.drawText("This is normal body text with regular word spacing and punctuation.", 60f, y, body); y += 18f
    canvas.drawText("Second line of the paragraph continues without letter spacing.", 60f, y, body); y += 44f
    drawTracked("3 Surface Nets", 60f, y, spaced, 0.28f)
    document.finishPage(page)
    FileOutputStream(file).use { out -> document.writeTo(out) }
    document.close()
    return file
}
