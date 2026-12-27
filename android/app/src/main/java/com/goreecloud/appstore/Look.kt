package com.goreecloud.appstore

import android.animation.ValueAnimator
import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.goreecloud.ui.material3.GoreeCloudExpressiveTheme

/** The approved App Store blue, on top of GoreeCloud UI's own canvas, text and status colors. */
@Composable
internal fun StoreTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val still = remember { !ValueAnimator.areAnimatorsEnabled() }
    GoreeCloudExpressiveTheme(customAccent = Color(0xFF0A4FD6), darkTheme = dark, reduceMotion = still) {
        val brand = if (dark) Color(0xFF9CC2FF) else Color(0xFF0A4FD6)
        val onBrand = if (dark) Color(0xFF06245C) else Color.White
        val soft = if (dark) Color(0xFF16366F) else Color(0xFFDCE8FF)
        val onSoft = if (dark) Color(0xFFDCE8FF) else Color(0xFF07307F)
        MaterialTheme(
            colorScheme = MaterialTheme.colorScheme.copy(
                primary = brand, onPrimary = onBrand, primaryContainer = soft, onPrimaryContainer = onSoft,
                secondary = brand, onSecondary = onBrand, secondaryContainer = soft, onSecondaryContainer = onSoft,
                tertiary = brand, onTertiary = onBrand, tertiaryContainer = soft, onTertiaryContainer = onSoft,
                surfaceTint = brand,
            ),
        ) {
            // Words that name no color of their own would be black, also in the dark.
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground, content = content)
        }
    }
}

internal fun words(size: TextUnit, weight: Int = 400, line: Double = 1.4, tight: Double = 0.0) =
    TextStyle(fontSize = size, fontWeight = FontWeight(weight), lineHeight = size * line, letterSpacing = tight.em)

internal val PageTitle = words(32.sp, 700, 1.2, -0.02)
internal val SectionTitle = words(20.sp, 700, 1.3)
internal val RowTitle = words(17.sp, 600, 1.3)
internal val RowLine = words(14.sp)
internal val Body = words(15.sp, line = 1.45)
internal val ButtonWords = words(15.sp, 650, 1.2)

/** Pages never get wider than is comfortable to read. */
internal val PageWidth = 640.dp

@Composable
internal fun Glyph(@DrawableRes id: Int, size: Dp, tint: Color, modifier: Modifier = Modifier) =
    Icon(painterResource(id), contentDescription = null, modifier = modifier.size(size), tint = tint)

@Composable
internal fun AppIcon(icon: ImageBitmap?, size: Dp) {
    if (icon != null) Image(icon, contentDescription = null, modifier = Modifier.size(size))
    else Box(Modifier.size(size).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(size * 0.234f)))
}

internal enum class Weight { Main, Soft, Outline, Bare }

/** The store's one button shape. [says] tells a screen reader which app it is about. */
@Composable
internal fun Pill(
    label: String, weight: Weight, onClick: () -> Unit, modifier: Modifier = Modifier, says: String = label,
    style: TextStyle = ButtonWords, height: Dp = 48.dp, side: Dp = 18.dp,
) {
    val colors = MaterialTheme.colorScheme
    PillSurface(
        label, onClick, modifier, says, style, height, side,
        fill = when (weight) { Weight.Main -> colors.primary; Weight.Soft -> colors.primaryContainer; else -> Color.Transparent },
        ink = when (weight) { Weight.Main -> colors.onPrimary; Weight.Soft -> colors.onPrimaryContainer; else -> colors.primary },
        edge = if (weight == Weight.Outline) colors.primary else null, narrowest = if (weight == Weight.Bare) 48.dp else 76.dp,
    )
}

@Composable
internal fun PillSurface(
    label: String, onClick: () -> Unit, modifier: Modifier, says: String, style: TextStyle, height: Dp, side: Dp,
    fill: Color, ink: Color, edge: Color? = null, narrowest: Dp = 76.dp,
) = Surface(
    onClick = onClick,
    modifier = modifier.sizeIn(minWidth = narrowest, minHeight = height).semantics { role = Role.Button; if (says != label) contentDescription = says },
    shape = RoundedCornerShape(50), color = fill, contentColor = ink, border = edge?.let { BorderStroke(1.5.dp, it) },
) {
    Box(Modifier.padding(PaddingValues(horizontal = side, vertical = 8.dp)), contentAlignment = Alignment.Center) {
        Text(label, style = style, textAlign = TextAlign.Center)
    }
}

/** A page's name, with the way to the person's own settings beside it. */
@Composable
internal fun PageHeader(title: String, onProfile: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(title, Modifier.weight(1f).semantics { heading() }, style = PageTitle)
    PillSurface("G", onProfile, Modifier.size(48.dp), "Profile and settings", ButtonWords, 48.dp, 0.dp,
        MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
}

/** One app in a flat list. The words open its page, and [action] is what can be done right here. */
@Composable
internal fun AppRow(
    app: ShelfApp, icon: ImageBitmap?, line: String, onOpenPage: () -> Unit, modifier: Modifier = Modifier,
    lineColor: Color = MaterialTheme.colorScheme.onSurfaceVariant, lineWeight: Int = 400, lines: Int = 2,
    action: @Composable RowScope.() -> Unit,
) = Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Surface(
        onClick = onOpenPage, color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(18.dp), modifier = Modifier.weight(1f),
    ) {
        Row(
            Modifier.heightIn(min = 72.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AppIcon(icon, 52.dp)
            Column(Modifier.weight(1f)) {
                Text(app.name, style = RowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line, style = RowLine.copy(fontWeight = FontWeight(lineWeight)), color = lineColor, maxLines = lines, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Spacer(Modifier.size(12.dp))
    action()
}

/** A quiet background for an app's own page, taken from its icon. */
internal fun softTint(icon: ImageBitmap?, dark: Boolean): Color? {
    val small = icon?.asAndroidBitmap()?.let { source ->
        val plain = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
        Bitmap.createScaledBitmap(plain, 24, 24, true)
    } ?: return null
    val pixels = IntArray(24 * 24).also { small.getPixels(it, 0, 24, 0, 0, 24, 24) }
    return hueOf(pixels)?.let { Color.hsl(it, if (dark) 0.30f else 0.42f, if (dark) 0.17f else 0.92f) }
}

/** The hue that most of the strong colors share, or null for a gray picture. */
internal fun hueOf(pixels: IntArray): Float? {
    val weights = FloatArray(24)
    val hsv = FloatArray(3)
    for (pixel in pixels) {
        if (pixel ushr 24 < 128) continue
        toHsv(pixel, hsv)
        weights[(hsv[0] / 15f).toInt().coerceIn(0, 23)] += hsv[1] * hsv[2]
    }
    val best = weights.indices.maxBy { weights[it] }
    return if (weights[best] < pixels.size * 0.02f) null else best * 15f + 7.5f
}

private fun toHsv(pixel: Int, out: FloatArray) {
    val r = (pixel shr 16 and 255) / 255f
    val g = (pixel shr 8 and 255) / 255f
    val b = (pixel and 255) / 255f
    val top = maxOf(r, g, b)
    val spread = top - minOf(r, g, b)
    val sixth = when {
        spread == 0f -> 0f
        top == r -> ((g - b) / spread + 6f) % 6f
        top == g -> (b - r) / spread + 2f
        else -> (r - g) / spread + 4f
    }
    out[0] = sixth * 60f
    out[1] = if (top == 0f) 0f else spread / top
    out[2] = top
}
