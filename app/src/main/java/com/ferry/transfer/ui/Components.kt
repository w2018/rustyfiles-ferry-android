package com.ferry.transfer.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ferry.transfer.ui.theme.FerryIcon
import com.ferry.transfer.ui.theme.FerryTheme

@Composable
fun FerryText(
    text: String,
    size: TextUnit,
    color: Color,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal,
    lineHeight: TextUnit = TextUnit.Unspecified,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    textAlign: TextAlign? = null,
    fontFamily: FontFamily? = null,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size,
        fontWeight = weight,
        lineHeight = lineHeight,
        letterSpacing = letterSpacing,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        textAlign = textAlign,
        fontFamily = fontFamily,
        style = TextStyle(),
    )
}

@Composable
fun FerryCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    dim: Boolean = false,
    padding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 15.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = FerryTheme.colors
    val shape = RoundedCornerShape(13.dp)
    var m = modifier.fillMaxWidth().padding(bottom = 10.dp)
    if (dim) m = m.alpha(0.5f)
    m = m.shadow(1.dp, shape, clip = false).clip(shape).background(c.card).border(1.dp, c.border, shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Column(modifier = m.padding(padding), content = content)
}

@Composable
fun FerryIconBox(
    name: String,
    tint: Color = FerryTheme.colors.text2,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.size(24.dp), contentAlignment = Alignment.TopCenter) {
        FerryIcon(name, size = size, tint = tint)
    }
}

@Composable
fun FerrySwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val c = FerryTheme.colors
    val track by animateColorAsState(if (checked) c.accent else c.track, label = "switchTrack")
    val offset by animateDpAsState(if (checked) 20.dp else 0.dp, label = "switchThumb")
    Box(
        modifier = modifier
            .size(48.dp, 28.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(track)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .padding(start = 3.dp)
                .offset(x = offset)
                .size(22.dp)
                .shadow(1.5.dp, CircleShape)
                .clip(CircleShape)
                .background(if (c.dark) Color(0xFFF2F2F0) else Color.White),
        )
    }
}

@Composable
fun StatusPill(on: Boolean) {
    val c = FerryTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .height(28.dp)
            .clip(shape)
            .background(if (on) c.accentSoft else c.card)
            .then(if (on) Modifier else Modifier.border(1.dp, c.border, shape))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (on) c.accent else Color(0xFFA0A09C)),
        )
        FerryText(if (on) "运行中" else "已关闭", 12.sp, if (on) c.accent else c.text2, weight = FontWeight.SemiBold)
    }
}

@Composable
fun IconCircleButton(
    icon: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = FerryTheme.colors.text,
    iconSize: Dp = 21.dp,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .size(38.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        FerryIcon(icon, size = iconSize, tint = tint)
    }
}

enum class BtnStyle { Normal, Primary, PrimarySoft, DangerSoft, Danger }

@Composable
fun FerryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: BtnStyle = BtnStyle.Normal,
    small: Boolean = false,
    block: Boolean = false,
    enabled: Boolean = true,
    leadingIcon: String? = null,
    iconSize: Dp = 14.dp,
) {
    val c = FerryTheme.colors
    val shape = RoundedCornerShape(if (block) 12.dp else if (small) 8.dp else 9.dp)
    val bg = when (style) {
        BtnStyle.Normal -> c.segOn
        BtnStyle.Primary -> c.accent
        BtnStyle.PrimarySoft -> c.accentSoft
        BtnStyle.DangerSoft -> c.dangerSoft
        BtnStyle.Danger -> c.danger
    }
    val border = when (style) {
        BtnStyle.Normal -> c.border
        BtnStyle.Primary -> c.accent
        BtnStyle.Danger -> c.danger
        else -> Color.Transparent
    }
    val fg = when (style) {
        BtnStyle.Normal -> c.text
        BtnStyle.Primary -> c.onAccent
        BtnStyle.PrimarySoft -> c.accent
        BtnStyle.DangerSoft -> c.danger
        BtnStyle.Danger -> if (c.dark) Color(0xFF2A0F0C) else Color.White
    }
    val h = if (block) 46.dp else if (small) 32.dp else 38.dp
    val fs = if (block) 15.sp else if (small) 12.5.sp else 13.5.sp
    val weight = if (style != BtnStyle.Normal) FontWeight.SemiBold else FontWeight.Medium
    val padH = if (block) 12.dp else if (small) 12.dp else 16.dp
    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .height(h)
            .then(if (block) Modifier.fillMaxWidth() else Modifier)
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = padH),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leadingIcon != null) {
            FerryIcon(leadingIcon, size = iconSize, tint = fg)
            Spacer(Modifier.width(5.dp))
        }
        FerryText(text, fs, fg, weight = weight, maxLines = 1)
    }
}

@Composable
fun LinkButton(text: String, color: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 4.dp),
    ) {
        FerryText(text, 12.5.sp, color, weight = FontWeight.SemiBold)
    }
}

@Composable
fun VisibilitySeg(selected: String, onSelect: (String) -> Unit, enabled: Boolean = true) {
    val c = FerryTheme.colors
    val segShape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(c.segment)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        listOf("off" to "无人", "trusted" to "受信任设备", "everyone" to "所有人").forEach { (key, label) ->
            val on = selected == key
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
                    .then(if (on) Modifier.shadow(1.dp, segShape) else Modifier)
                    .clip(segShape)
                    .background(if (on) c.segOn else Color.Transparent)
                    .clickable(enabled = enabled) { onSelect(key) },
                contentAlignment = Alignment.Center,
            ) {
                FerryText(
                    text = label,
                    size = 12.5.sp,
                    color = if (on) (if (key == "everyone") c.accent else c.text) else c.text2,
                    weight = if (on) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun CheckMark(on: Boolean, radio: Boolean = false, size: Dp = 22.dp, showCheck: Boolean = true) {
    val c = FerryTheme.colors
    val shape = if (radio) CircleShape else RoundedCornerShape(7.dp)
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(if (on) c.accent else Color.Transparent)
            .border(1.5.dp, if (on) c.accent else c.text3, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (on && showCheck) {
            FerryIcon("check", size = if (radio) 13.dp else 14.dp, tint = c.onAccent)
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    FerryText(
        text = text,
        size = 14.sp,
        color = FerryTheme.colors.text,
        weight = FontWeight.Bold,
        letterSpacing = (-0.07).sp,
        modifier = modifier,
    )
}

@Composable
fun GrabHandle() {
    Box(
        modifier = Modifier
            .padding(top = 2.dp, bottom = 14.dp)
            .size(36.dp, 4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(FerryTheme.colors.track),
    )
}

@Composable
fun RowScope.GrowSpacer() {
    Spacer(Modifier.weight(1f))
}