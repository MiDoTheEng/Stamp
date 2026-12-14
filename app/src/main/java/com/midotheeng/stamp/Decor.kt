package com.midotheeng.stamp

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

private val Cities = listOf(
    "ABU DHABI", "CAIRO", "DUBAI", "LUXOR", "ASWAN", "ALEXANDRIA", "MUSCAT", "ISTANBUL",
    "PARIS", "LISBON", "KYOTO", "MARRAKECH", "PETRA", "SIWA", "ATHENS", "ZANZIBAR", "ROME", "BALI",
)
private val VisaWords = listOf("ARRIVAL", "ENTRY", "DEPARTURE", "ADMITTED", "TRANSIT", "VISA")
private val Inks = listOf(
    Color(0xFF34478F), Color(0xFFA0303C), Color(0xFF2E6E50), Color(0xFF6A4A92), Color(0xFF8E5A26),
)
private val Months = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")

/**
 * Passport-page background: a fine guilloche weave, an air-mail stripe and a few
 * faint travel stamps. Each page gets its own fixed set, so it never changes.
 */
@Composable
fun PassportBackground(idx: Int) {
    val tm = rememberTextMeasurer()
    Box(
        Modifier.fillMaxSize().drawWithCache {
            val rnd = Random(idx * 7919 + 17)
            val weave = buildWeave(size, density)
            val stamps = (0 until 3).map { i ->
                val ink = Inks[rnd.nextInt(Inks.size)]
                Deco(
                    kind = if (idx == 0) 0 else rnd.nextInt(3),
                    center = Offset(
                        size.width * (0.22f + rnd.nextFloat() * 0.56f),
                        size.height * (0.12f + i * 0.34f + rnd.nextFloat() * 0.12f),
                    ),
                    angle = rnd.nextFloat() * 44f - 22f,
                    ink = ink,
                    city = Cities[rnd.nextInt(Cities.size)],
                    word = VisaWords[rnd.nextInt(VisaWords.size)],
                    date = "${rnd.nextInt(1, 29)} ${Months[rnd.nextInt(12)]} 2026",
                )
            }
            val texts = stamps.map { it.measure(tm, density) }
            onDrawBehind {
                weave.forEach { drawPath(it, Color(0xFF8E7CC3).copy(alpha = 0.10f), style = Stroke(0.7f * density)) }
                stamps.forEachIndexed { i, d -> d.draw(this, texts[i]) }
                airMail(this)
            }
        }
    )
}

private fun buildWeave(size: Size, density: Float): List<Path> {
    val out = mutableListOf<Path>()
    val amp = 7f * density
    val waveLen = size.width / 2.2f
    var y = 10f * density
    var k = 0
    while (y < size.height) {
        for (phase in listOf(0f, PI.toFloat())) {
            val p = Path()
            var x = 0f
            p.moveTo(0f, y + amp * sin(phase + k * 0.6f))
            while (x <= size.width) {
                x += 4f
                p.lineTo(x, y + amp * sin(x / waveLen * 2 * PI.toFloat() + phase + k * 0.6f))
            }
            out.add(p)
        }
        y += 14f * density
        k++
    }
    return out
}

private fun airMail(ds: DrawScope) = with(ds) {
    // red / blue diagonal band along the top of the page, like an air-mail envelope
    val h = 4f * density
    val w = 7f * density
    clipRect(0f, 0f, size.width, h) {
        var x = -h
        var i = 0
        while (x < size.width + h) {
            val p = Path().apply {
                moveTo(x, h); lineTo(x + h, 0f); lineTo(x + h + w, 0f); lineTo(x + w, h); close()
            }
            drawPath(p, (if (i % 2 == 0) Color(0xFFC0392B) else Color(0xFF2E4A9E)).copy(alpha = 0.55f))
            x += w * 2 - w // stripes touch, alternating colours
            i++
        }
    }
}

private class Deco(
    val kind: Int, val center: Offset, val angle: Float, val ink: Color,
    val city: String, val word: String, val date: String,
) {
    fun measure(tm: TextMeasurer, density: Float): List<TextLayoutResult> {
        val s = TextStyle(color = ink, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
        return when (kind) {
            0 -> listOf(
                tm.measure(city, s.copy(fontSize = 8.sp, letterSpacing = 1.sp)),
                tm.measure("✈", s.copy(fontSize = 11.sp)),
                tm.measure(date, s.copy(fontSize = 6.sp)),
            )
            1 -> listOf(
                tm.measure(word, s.copy(fontSize = 9.sp, letterSpacing = 2.sp)),
                tm.measure(city, s.copy(fontSize = 7.sp)),
                tm.measure(date, s.copy(fontSize = 6.sp)),
            )
            else -> listOf(
                tm.measure("PAR AVION", s.copy(fontSize = 9.sp, letterSpacing = 1.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)),
                tm.measure("BY AIR MAIL", s.copy(fontSize = 6.sp, letterSpacing = 1.sp)),
            )
        }
    }

    fun draw(ds: DrawScope, t: List<TextLayoutResult>) = with(ds) {
        val a = 0.20f
        val c = ink.copy(alpha = a)
        val d = density
        rotate(angle, center) {
            when (kind) {
                0 -> { // round postmark
                    val r = 27f * d
                    drawCircle(c, r, center, style = Stroke(1.6f * d))
                    drawCircle(c, r - 4f * d, center, style = Stroke(0.8f * d))
                    text(t[0], center.y - 11f * d)
                    text(t[1], center.y - 3f * d)
                    text(t[2], center.y + 9f * d)
                }
                1 -> { // rectangular visa stamp
                    val w = 76f * d; val h = 42f * d
                    val tl = Offset(center.x - w / 2, center.y - h / 2)
                    drawRoundRect(c, tl, Size(w, h), CornerRadius(5f * d), style = Stroke(1.6f * d))
                    drawRoundRect(c, tl + Offset(3f * d, 3f * d), Size(w - 6f * d, h - 6f * d),
                        CornerRadius(3f * d), style = Stroke(0.7f * d))
                    text(t[0], center.y - 14f * d)
                    text(t[1], center.y - 2f * d)
                    text(t[2], center.y + 8f * d)
                }
                else -> { // air-mail label
                    val w = 70f * d; val h = 30f * d
                    val tl = Offset(center.x - w / 2, center.y - h / 2)
                    drawRect(Color(0xFF2E4A9E).copy(alpha = a * 0.8f), tl, Size(w, h), style = Stroke(2f * d))
                    drawRect(Color(0xFFC0392B).copy(alpha = a * 0.8f), tl + Offset(3f * d, 3f * d),
                        Size(w - 6f * d, h - 6f * d), style = Stroke(1f * d))
                    text(t[0], center.y - 9f * d)
                    text(t[1], center.y + 3f * d)
                }
            }
        }
    }

    private fun DrawScope.text(r: TextLayoutResult, top: Float) {
        drawText(r, topLeft = Offset(center.x - r.size.width / 2f, top), alpha = 0.20f / ink.alpha)
    }
}
