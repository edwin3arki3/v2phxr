package com.v2ray.ang.ui.mobile.compose

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R

/**
 * v2pher: the look of the app, the same as the desktop app's (V2pherStyles.axaml): one dark theme, a near-black
 * ground with panels a shade above it, warm white text, and three signal colours.
 */
object V2pher {
    val Ground = Color(0xFF0B0B0C)
    val Surface = Color(0xFF141415)
    val SurfaceLow = Color(0xFF101011)
    val SurfaceHigh = Color(0xFF1C1C1E)
    val Edge = Color(0xFF26262A)
    val Text = Color(0xFFEDEBE6)
    val Dim = Color(0xFF9B9891)
    val Green = Color(0xFF35E07A)
    val Red = Color(0xFFFF5A36)
    val Yellow = Color(0xFFFFD21F)

    /** Buttons, fields and other controls. */
    val Control = RoundedCornerShape(8.dp)

    /** Panels and cards. */
    val Panel = RoundedCornerShape(12.dp)

    val Sans = FontFamily(
        Font(R.font.geist_regular, FontWeight.Normal),
        Font(R.font.geist_medium, FontWeight.Medium),
        Font(R.font.geist_semibold, FontWeight.SemiBold),
        Font(R.font.geist_semibold, FontWeight.Bold),
    )

    /** Numbers and addresses. */
    val Mono = FontFamily(
        Font(R.font.geist_mono_regular, FontWeight.Normal),
        Font(R.font.geist_mono_medium, FontWeight.Medium),
    )

    val Colors = darkColorScheme(
        primary = Green,
        onPrimary = Ground,
        primaryContainer = Color(0xFF12351F),
        onPrimaryContainer = Green,
        secondary = Green,
        onSecondary = Ground,
        secondaryContainer = SurfaceHigh,
        onSecondaryContainer = Text,
        tertiary = Yellow,
        onTertiary = Ground,
        tertiaryContainer = Color(0xFF3A3108),
        onTertiaryContainer = Yellow,
        error = Red,
        onError = Ground,
        errorContainer = Color(0xFF3D160D),
        onErrorContainer = Red,
        background = Ground,
        onBackground = Text,
        surface = Ground,
        onSurface = Text,
        surfaceVariant = Surface,
        onSurfaceVariant = Dim,
        outline = Color(0xFF4A4A50),
        outlineVariant = Edge,
        inverseSurface = Text,
        inverseOnSurface = Ground,
        inversePrimary = Color(0xFF12351F),
        scrim = Color(0xFF000000),
        surfaceTint = Color(0x00000000),
        surfaceContainerLowest = Ground,
        surfaceContainerLow = SurfaceLow,
        surfaceContainer = Surface,
        surfaceContainerHigh = SurfaceHigh,
        surfaceContainerHighest = Color(0xFF242427),
    )

    val Type: Typography = Typography().let { base ->
        base.copy(
            displayLarge = base.displayLarge.copy(fontFamily = Sans),
            displayMedium = base.displayMedium.copy(fontFamily = Sans),
            displaySmall = base.displaySmall.copy(fontFamily = Sans),
            headlineLarge = base.headlineLarge.copy(fontFamily = Sans),
            headlineMedium = base.headlineMedium.copy(fontFamily = Sans),
            headlineSmall = base.headlineSmall.copy(fontFamily = Sans),
            titleLarge = base.titleLarge.copy(fontFamily = Sans, fontWeight = FontWeight.SemiBold),
            titleMedium = base.titleMedium.copy(fontFamily = Sans),
            titleSmall = base.titleSmall.copy(fontFamily = Sans),
            bodyLarge = base.bodyLarge.copy(fontFamily = Sans),
            bodyMedium = base.bodyMedium.copy(fontFamily = Sans),
            bodySmall = base.bodySmall.copy(fontFamily = Sans),
            labelLarge = base.labelLarge.copy(fontFamily = Sans),
            labelMedium = base.labelMedium.copy(fontFamily = Sans),
            labelSmall = base.labelSmall.copy(fontFamily = Sans),
        )
    }

    /** The flag of the country [code] names, two letters; "" when it is no such code. */
    fun flagOf(code: String?): String {
        val letters = code?.trim()?.uppercase().orEmpty()
        if (letters.length != 2 || letters.any { it !in 'A'..'Z' }) return ""
        val first = Character.toChars(0x1F1E6 + (letters[0] - 'A'))
        val second = Character.toChars(0x1F1E6 + (letters[1] - 'A'))
        return String(first) + String(second)
    }

    /** The English name of the country [code] names; the code itself when it has none. */
    fun countryNameOf(code: String?): String {
        val letters = code?.trim().orEmpty()
        if (letters.length != 2) return letters
        val name = java.util.Locale.Builder().setRegion(letters.uppercase()).build().getDisplayCountry(java.util.Locale.ENGLISH)
        return name.ifBlank { letters }
    }

    /** [bytes] in the unit that reads best: "0 B", "12.3 MB". */
    fun bytesText(bytes: Long): String {
        if (bytes < 1024) return "${maxOf(bytes, 0)} B"
        val units = listOf("KB", "MB", "GB", "TB")
        var value = bytes / 1024.0
        var unit = 0
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return String.format(java.util.Locale.ENGLISH, if (value >= 100) "%.0f %s" else "%.1f %s", value, units[unit])
    }

    /** [seconds] as a clock: "00:42", "1:02:03". */
    fun durationText(seconds: Long): String {
        val s = maxOf(seconds, 0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val r = s % 60
        return if (h > 0) String.format(java.util.Locale.ENGLISH, "%d:%02d:%02d", h, m, r)
        else String.format(java.util.Locale.ENGLISH, "%02d:%02d", m, r)
    }
}
