package com.ferry.transfer.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ferry.transfer.ui.theme.FerryTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.random.Random

private data class Particle(
    val xf: Float,
    val yf: Float,
    val radius: Float,
    val rise: Float,
    val phase: Float,
)

/**
 * 低开销动态背景（渐变底 + 柔和光晕 + 涟漪 + 粒子）。
 *
 * 渲染优化：
 * 1. 渐变底与两处径向光晕放在独立静态绘制层，只在颜色/尺寸变化时重绘；
 * 2. 动画层不创建径向渐变 Brush，每帧只画少量纯色圆与描边圆；
 * 3. 动画进度节流到 30fps，且仅在页面 RESUMED 时运行；进度状态只在 draw 阶段读取，不触发重组；
 * 4. 粒子数 12、涟漪 4，逐帧只做少量乘加与 sin。
 */
@Composable
fun FerryAnimatedBackground(modifier: Modifier = Modifier) {
    val c = FerryTheme.colors
    val density = LocalDensity.current
    val dark = c.dark
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 每帧绘制所需参数预先算好（不随帧变化）
    val topColor = remember(c.bg, c.accent, dark) {
        lerpColor(c.bg, c.accent, if (dark) 0.16f else 0.08f)
    }
    val bottomColor = remember(c.bg, c.accent, dark) {
        lerpColor(c.bg, c.accent, if (dark) 0.13f else 0.06f)
    }
    val baseBrush = remember(c.bg, topColor, bottomColor) {
        Brush.verticalGradient(
            0f to topColor,
            0.42f to c.bg,
            0.80f to c.bg,
            1f to bottomColor,
        )
    }
    val particles = remember {
        val rnd = Random(20261228)
        List(12) {
            Particle(
                xf = rnd.nextFloat(),
                yf = rnd.nextFloat(),
                radius = 1.2f + rnd.nextFloat() * 2.0f,
                rise = 0.35f + rnd.nextFloat() * 0.75f,
                phase = rnd.nextFloat(),
            )
        }
    }

    // 动画进度：30fps 节流，后台/熄屏（非 RESUMED）时停止推进
    val progress = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(resumed) {
        if (!resumed) return@LaunchedEffect
        var lastFrame = withFrameNanos { it }
        while (isActive) {
            delay(33L)
            val now = withFrameNanos { it }
            val dt = ((now - lastFrame) / 1_000_000_000f).coerceIn(0f, 0.25f)
            lastFrame = now
            progress.floatValue = (progress.floatValue + dt / 24f) % 1f
        }
    }

    val glowA = if (dark) 0.22f else 0.15f
    val glowB = if (dark) 0.16f else 0.11f
    val ringAlpha = if (dark) 0.26f else 0.20f
    val dotAlpha = if (dark) 0.42f else 0.30f
    val transparent = Color.Transparent
    val accent = c.accent
    val px = with(density) { 1.dp.toPx() }

    Box(modifier = modifier) {
        // 静态层：渐变底 + 两处径向光晕，不随动画重绘
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas
            drawRect(brush = baseBrush, size = size)
            val centerA = Offset(w * 0.92f, h * 0.04f)
            val rA = w * 0.95f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = glowA), transparent),
                    center = centerA,
                    radius = rA,
                ),
                radius = rA,
                center = centerA,
            )
            val centerB = Offset(w * 0.02f, h * 0.94f)
            val rB = w * 1.05f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = glowB), transparent),
                    center = centerB,
                    radius = rB,
                ),
                radius = rB,
                center = centerB,
            )
        }

        // 动态层：涟漪 + 粒子（仅纯色绘制，无 Brush 分配）
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas
            val t = progress.floatValue
            drawRipples(
                center = Offset(w * 0.84f, h * 0.66f),
                maxRadius = w * 0.62f,
                t = t,
                count = 2,
                color = accent,
                alpha = ringAlpha,
                strokePx = 1.5f * px,
                speed = 0.22f,
                offset = 0f,
            )
            drawRipples(
                center = Offset(w * 0.14f, h * 0.24f),
                maxRadius = w * 0.40f,
                t = t,
                count = 2,
                color = accent,
                alpha = ringAlpha * 0.8f,
                strokePx = 1.2f * px,
                speed = 0.18f,
                offset = 0.5f,
            )
            for (p in particles) {
                val y = ((p.yf - t * p.rise) % 1f + 1f) % 1f
                val twinkle = 0.5f + 0.5f * sin3(p.phase + t * 3f)
                val a = dotAlpha * (0.35f + 0.65f * twinkle)
                drawCircle(
                    color = accent.copy(alpha = a),
                    radius = p.radius * px,
                    center = Offset(p.xf * w, y * h),
                )
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRipples(
    center: Offset,
    maxRadius: Float,
    t: Float,
    count: Int,
    color: Color,
    alpha: Float,
    strokePx: Float,
    speed: Float,
    offset: Float,
) {
    for (i in 0 until count) {
        val p = ((t * speed * count) + offset + i.toFloat() / count) % 1f
        val ease = 1f - (1f - p) * (1f - p) * (1f - p)
        val radius = maxRadius * ease
        if (radius <= 1f) continue
        val fade = (1f - p) * (1f - p)
        drawCircle(
            color = color.copy(alpha = alpha * fade),
            radius = radius,
            center = center,
            style = Stroke(width = strokePx * (1f - p * 0.6f)),
        )
    }
}

/** 2π 周期正弦，输入为“圈数”。 */
private fun sin3(cycles: Float): Float {
    val x = cycles * 6.2831855f
    return kotlin.math.sin(x)
}

private fun lerpColor(a: Color, b: Color, f: Float): Color = Color(
    red = a.red + (b.red - a.red) * f,
    green = a.green + (b.green - a.green) * f,
    blue = a.blue + (b.blue - a.blue) * f,
    alpha = 1f,
)