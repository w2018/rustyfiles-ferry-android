package com.ferry.transfer.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.ferry.transfer.ui.theme.FerryTheme
import kotlin.random.Random

private data class Particle(
    val xf: Float,
    val yf: Float,
    val radius: Float,
    val rise: Float,
    val phase: Float,
)

/**
 * GPU 加速动态背景（无纯色底）。
 *
 * 渲染优化：
 * 1. 动画进度 State 只在 Canvas 的 draw 阶段读取（不在 Composable 作用域读取），
 *    每帧仅触发绘制层重绘，不触发任何重组；
 * 2. 只使用 GPU 原生的 drawCircle / 径向渐变 / 线性渐变，不使用大路径、路径虚线、旋转矩阵与逐帧 Path 解析；
 * 3. 粒子坐标与随机参数在 remember 中预计算，逐帧只做少量乘加与 sin。
 *
 * 视觉：纵向渐变底 + 两处柔和径向光晕 + 缓慢扩散的同心涟漪 + 少量上浮闪烁粒子。
 */
@Composable
fun FerryAnimatedBackground(modifier: Modifier = Modifier) {
    val c = FerryTheme.colors
    val density = LocalDensity.current
    val dark = c.dark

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
        List(26) {
            Particle(
                xf = rnd.nextFloat(),
                yf = rnd.nextFloat(),
                radius = 1.2f + rnd.nextFloat() * 2.2f,
                rise = 0.35f + rnd.nextFloat() * 0.75f,
                phase = rnd.nextFloat(),
            )
        }
    }

    val progress: State<Float> = rememberInfiniteTransition(label = "ferry_bg").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(24000, easing = LinearEasing), RepeatMode.Restart),
        label = "p",
    )

    val glowA = if (dark) 0.22f else 0.15f
    val glowB = if (dark) 0.16f else 0.11f
    val ringAlpha = if (dark) 0.26f else 0.20f
    val dotAlpha = if (dark) 0.42f else 0.30f
    val transparent = Color.Transparent
    val accent = c.accent
    val px = with(density) { 1.dp.toPx() }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val t = progress.value

        // 1. 渐变底
        drawRect(brush = baseBrush, size = size)

        // 2. 柔和径向光晕（GPU shader）
        val rA = w * 0.95f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accent.copy(alpha = glowA), transparent),
                center = Offset(w * 0.92f, h * 0.04f),
                radius = rA,
            ),
            radius = rA,
            center = Offset(w * 0.92f, h * 0.04f),
        )
        val rB = w * 1.05f
        val cb = Offset(w * 0.02f, h * 0.94f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accent.copy(alpha = glowB), transparent),
                center = cb,
                radius = rB,
            ),
            radius = rB,
            center = cb,
        )

        // 3. 同心涟漪：两处锚点，错相扩散并淡出
        drawRipples(
            center = Offset(w * 0.84f, h * 0.66f),
            maxRadius = w * 0.62f,
            t = t,
            count = 4,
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
            count = 3,
            color = accent,
            alpha = ringAlpha * 0.8f,
            strokePx = 1.2f * px,
            speed = 0.18f,
            offset = 0.5f,
        )

        // 4. 上浮粒子（坐标预计算，逐帧仅取模与 sin 闪烁）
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

/** 2π 周期正弦，输入为“圈数”，避免引入 Math.PI 常量名冲突。 */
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