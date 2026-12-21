package com.nuvio.tv.fenrir

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size

/**
 * MugiVerse TV design system (Phase 2), matching the phone app's Amethyst look (owner Dec 18):
 * deep purple base, violet light from the left, lavender accents, clear glass panels, soft lavender focus glow.
 * Same token names as the phone's MugiModern / MugiGlass so both apps stay in step.
 */
object MugiDesign {
    // Colours
    val Background = Color(0xFF0F0A1A)
    val Surface = Color(0xFF1C1430)
    val SurfaceHigh = Color(0xFF2A1E44)
    val Border = Color(0xFF3E2C60)
    val Text = Color(0xFFF5F7FA)
    val Muted = Color(0xFFB9BEC9)
    /** Lavender: text accents, progress, icons, selected outlines. */
    val Accent = Color(0xFFC9A7FF)
    /** Light lavender for the focus glow. */
    val Glow = Color(0xFFDCAAFF)
    /** Violet fill that keeps white text readable (selected pills, toggles). */
    val AccentFill = Color(0xFF7C4DDB)
    /** Dark ink for text on white / lavender (focused buttons, selected capsule). */
    val Ink = Color(0xFF1A0A33)
    val Violet = Color(0xFF9B6BFF)
    val Gold = Color(0xFFFFD472)
    val Danger = Color(0xFFFF6B81)
    val Success = Color(0xFF5DD39E)

    // Glass
    /** Panel body: lit top fading into deep smoke, nearly opaque so text never fights art. */
    val Glass: Brush = Brush.verticalGradient(0f to Color(0xF23A2A5A), 0.38f to Color(0xF5261C40), 1f to Color(0xF81A1430))
    /** Denser glass for controls over bright artwork. */
    val Island: Brush = Brush.verticalGradient(0f to Color(0xF73C2C5C), 0.4f to Color(0xFA261C40), 1f to Color(0xFC160F28))
    /** Player control island: lighter, so the picture still shows through a little. */
    val PlayerIsland: Brush = Brush.verticalGradient(0f to Color(0xB33C2C5C), 0.4f to Color(0xC7261C40), 1f to Color(0xD9160F28))
    /** Clear rim, brightest along the top, never neon. */
    val Rim: Brush = Brush.verticalGradient(0f to Color(0x6BFFFFFF), 0.4f to Color(0x26FFFFFF), 1f to Color(0x17FFFFFF))
    val AccentGradient = listOf(Violet, Glow)

    /** Glass panel: body + rim. */
    fun Modifier.mugiGlass(shape: Shape, island: Boolean = false, rim: Dp = 1.dp): Modifier =
        this.background(if (island) Island else Glass, shape).border(rim, Rim, shape)

    /** The Amethyst page: violet light on the left, soft lavender on the right, a low glow at the bottom. */
    fun Modifier.mugiAmethystPage(): Modifier = this.drawBehind { drawAmethyst() }

    /** The page glows, for code that already draws its own background. */
    fun androidx.compose.ui.graphics.drawscope.DrawScope.drawAmethyst() {
        fun glow(x: Float, y: Float, r: Float, c: Color, a: Float) {
            val p = Offset(size.width * x, size.height * y)
            val radius = size.maxDimension * r
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = a), Color.Transparent), p, radius), radius, p)
        }
        glow(-0.05f, 0.25f, 0.9f, Violet, 0.22f)
        glow(1.05f, 0.65f, 0.95f, Glow, 0.12f)
        glow(0.4f, 1.0f, 0.8f, Violet, 0.10f)
    }
}

/** Player: a small glass chip showing where the video is playing from (not focusable). */
@androidx.compose.runtime.Composable
fun MugiPlayerSourceChip(source: String?, modifier: Modifier = Modifier) {
    val name = source?.takeIf { it.isNotBlank() } ?: return
    val shape = androidx.compose.foundation.shape.CircleShape
    val es = SpanishApp.enabled || FenrirSpanishMode.enabled.value
    androidx.compose.foundation.layout.Row(
        modifier = with(MugiDesign) { modifier.mugiGlass(shape) }
            .then(Modifier.padding(horizontal = 14.dp, vertical = 7.dp)),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier.padding(end = 8.dp).size(8.dp).background(MugiDesign.Success, shape)
        )
        androidx.tv.material3.Text(
            (if (es) "Desde: " else "From: ") + name,
            fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp),
            color = MugiDesign.Text,
            maxLines = 1,
        )
    }
}
