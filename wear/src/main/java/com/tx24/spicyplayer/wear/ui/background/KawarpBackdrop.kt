package com.tx24.spicyplayer.wear.ui.background

import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.tx24.spicyplayer.wear.settings.BackgroundStyle
import com.tx24.spicyplayer.wear.ui.theme.WearColors
import kotlin.math.cos
import kotlin.math.sin

/**
 * The screen behind the lyrics.
 *
 * The phone sends a blurred still of the cover with every song, and the watch runs the phone's own
 * Kawarp shader on it where the GPU can (Android 13+): the same domain warp and grading the phone
 * draws, at a watch's size. Older watches get the blurred still itself, drifting slowly rather
 * than a grid of cells pretending to be a shader. With no still at all, the song's colour is built
 * into a few soft fields instead.
 *
 * The lyrics are drawn over it, so it dims itself by the setting and darkens at the rim.
 */
/** The background's own frame rate: a shader at sixty is most of a watch's GPU budget. */
private const val BACKGROUND_FRAME_NS = 1_000_000_000L / 24

/** How dark the bed under the words goes, and where it is centred, as a share of the height. */
private const val TEXT_BED = 0.34f
private const val TEXT_BED_Y = 0.46f

@Composable
internal fun SongBackdrop(
    style: BackgroundStyle,
    backdrop: ImageBitmap?,
    cover: ImageBitmap?,
    accent: Color,
    motion: Boolean,
    dim: Float,
    modifier: Modifier = Modifier,
) {
    var time by remember { mutableLongStateOf(0L) }
    LaunchedEffect(motion) {
        if (!motion) return@LaunchedEffect
        // The warp is slow, so twenty-four redraws a second look the same as sixty and leave the
        // frame budget to the words.
        var last = 0L
        while (true) {
            withFrameNanos { nanos ->
                if (last == 0L || nanos - last >= BACKGROUND_FRAME_NS) {
                    last = nanos
                    time = nanos
                }
            }
        }
    }
    val renderer = remember { KawarpRenderer() }
    val still = if (style == BackgroundStyle.Kawarp) backdrop ?: cover else null
    // A software canvas (an emulator without a GPU, a screenshot) can't run a RuntimeShader.
    val hardware = LocalView.current.isHardwareAccelerated
    val paint = remember(style, still, hardware) {
        if (style == BackgroundStyle.Kawarp && still != null && hardware &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            runCatching { kawarpPaint(still) }.getOrNull()
        } else null
    }
    // Two layers: the picture, which moves, and the shade over it, which doesn't. Drawn in one
    // canvas the shade would be four full-screen passes every background frame for nothing.
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(WearColors.Background)
            val seconds = if (motion) time / 1_000_000_000f else 0f
            when (style) {
            BackgroundStyle.Kawarp -> {
                // A still background is a still: no shader work, no battery, when the motion
                // setting is off.
                val warped = motion && paint != null && renderer.draw(this, paint, seconds, motion = true)
                when {
                    warped -> Unit
                    still != null -> drawHeldStill(still, seconds, motion, zoom = 1.12f, turn = 1.2f)
                    else -> drawColourField(accent, seconds)
                }
            }
            BackgroundStyle.Cover -> {
                if (cover != null) drawHeldStill(cover, seconds, motion, zoom = 1.16f, turn = 1.8f)
                else drawColourField(accent, seconds)
            }
            BackgroundStyle.Song -> drawColourField(accent, seconds)
            BackgroundStyle.Black -> return@Canvas
            }
        }
        if (style == BackgroundStyle.Black) return@Box
        Canvas(Modifier.fillMaxSize()) {
            // The lyrics are the brightest thing on the screen, so the background steps back.
            drawRect(Color.Black.copy(alpha = dim))
            drawVignette()
            // A soft bed under the words, where the song's brightest colours would otherwise sit
            // right behind them: the rim keeps the full picture, the middle keeps the text legible.
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color.Black.copy(alpha = TEXT_BED), Color.Transparent),
                    center = Offset(size.width / 2f, size.height * TEXT_BED_Y),
                    radius = size.height * 0.58f,
                ),
            )
        }
    }
}

/**
 * The phone's blurred texture through its own shader. It draws straight into the screen's canvas:
 * a RuntimeShader needs the GPU, and an offscreen bitmap is a software canvas, so there is nothing
 * to gain by pretending to draw it at half size. If the canvas refuses a shader (an emulator with
 * software rendering), the caller draws the blurred still instead, once.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class KawarpRenderer {
    private var failed = false

    fun draw(scope: DrawScope, paint: Paint, seconds: Float, motion: Boolean): Boolean {
        if (failed) return false
        return runCatching {
            val shader = paint.shader as RuntimeShader
            shader.setFloatUniform("uResolution", scope.size.width, scope.size.height)
            shader.setFloatUniform("uTime", WARP_START_SECONDS + if (motion) seconds * WARP_SPEED else 0f)
            scope.drawIntoCanvas { it.nativeCanvas.drawPaint(paint) }
            true
        }.getOrElse {
            Log.w("SpicyWear", "Kawarp shader unavailable; drawing the blurred still", it)
            failed = true
            false
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun kawarpPaint(image: ImageBitmap): Paint {
    val bitmap = image.asAndroidBitmap()
    val texture = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        filterMode = BitmapShader.FILTER_MODE_LINEAR
    }
    val shader = RuntimeShader(KAWARP_AGSL).apply {
        setFloatUniform("uBlend", 0f)
        setFloatUniform("uIntensity", WARP_INTENSITY)
        setFloatUniform("uSaturation", WARP_SATURATION)
        setFloatUniform("uDithering", 0.006f)
        setFloatUniform("uScale", 1f)
        setInputShader("texCur", texture)
        setInputShader("texNext", texture)
    }
    return Paint().apply {
        this.shader = shader
        isAntiAlias = false
    }
}

/** A blurred still, drifting and turning slowly: the fallback where the shader can't run. */
private fun DrawScope.drawHeldStill(image: ImageBitmap, seconds: Float, motion: Boolean, zoom: Float, turn: Float) {
    val t = if (motion) seconds else 0f
    val grow = zoom + 0.025f * sin(t * 0.09f)
    val degrees = sin(t * 0.05f) * turn
    rotate(degrees = degrees, pivot = Offset(size.width / 2f, size.height / 2f)) {
        scale(scaleX = grow, scaleY = grow, pivot = Offset(size.width / 2f, size.height / 2f)) {
            drawImage(
                image = image,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(image.width, image.height),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                filterQuality = FilterQuality.Low,
            )
        }
    }
}

/** No still to work from: soft fields of the song's colour, drifting slowly past each other. */
private fun DrawScope.drawColourField(accent: Color, seconds: Float) {
    val deep = lerp(Color.Black, accent, 0.62f)
    val glow = lerp(accent, Color.White, 0.16f)
    val t = seconds * 0.07f
    val phases = floatArrayOf(0f, 2.1f, 4.2f, 1.1f)
    for (index in phases.indices) {
        val phase = t + phases[index]
        val centre = Offset(
            x = size.width * (0.5f + 0.25f * sin(phase * 0.85f + index * 1.4f)),
            y = size.height * (0.44f + 0.21f * cos(phase * 1.05f + index * 1.7f)),
        )
        val radius = size.maxDimension * (0.62f - index * 0.08f)
        val colour = if (index == 0) glow else deep
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colour.copy(alpha = 0.44f - index * 0.075f), Color.Transparent),
                center = centre,
                radius = radius,
            ),
            radius = radius,
            center = centre,
        )
    }
}

/** A round screen's rim, darker than its middle, so the lyrics sit in light rather than on an edge. */
private fun DrawScope.drawVignette() {
    val centre = Offset(size.width / 2f, size.height / 2f)
    drawRect(
        brush = Brush.radialGradient(
            0f to Color.Transparent,
            0.62f to Color.Transparent,
            1f to Color.Black.copy(alpha = 0.60f),
            center = centre,
            radius = size.maxDimension * 0.66f,
        ),
        size = size,
    )
}

/** How far into the warp's slow motion the background starts. */
private const val WARP_START_SECONDS = 40f
/** How fast the watch's clock feeds the shader: slower than the phone, so it reads under lyrics. */
private const val WARP_SPEED = 0.35f
private const val WARP_INTENSITY = 0.72f
private const val WARP_SATURATION = 1.35f
