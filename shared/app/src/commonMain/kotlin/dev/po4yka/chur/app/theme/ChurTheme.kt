package dev.po4yka.chur.app.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class ChurColors(
    val canvas: Color,
    val surface: Color,
    val surfaceSubtle: Color,
    val surfaceRaised: Color,
    val surfaceSunken: Color,
    val ink: Color,
    val inkMuted: Color,
    val accent: Color,
    val accentPressed: Color,
    val accentSoft: Color,
    val focus: Color,
    val selectionSoft: Color,
    val brandCord: Color,
    val warning: Color,
    val error: Color,
    val errorSoft: Color,
    val outline: Color,
    val dark: Boolean,
) {
    val onInk: Color get() = if (dark) Color(0xFF0A0A0A) else Color(0xFFFFFFFF)
}

val ChurLightColors = ChurColors(
    canvas = Color(0xFFFAFAF9),
    surface = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFF4F4F2),
    surfaceRaised = Color(0xFFFFFFFF),
    surfaceSunken = Color(0xFFEEEEEB),
    ink = Color(0xFF171717),
    inkMuted = Color(0xFF5C5C58),
    accent = Color(0xFF315EF7),
    accentPressed = Color(0xFF2448C9),
    accentSoft = Color(0xFFE9EEFF),
    focus = Color(0xFF5B7CFF),
    selectionSoft = Color(0xFFDDE6FF),
    brandCord = Color(0xFFA01818),
    warning = Color(0xFF986600),
    error = Color(0xFFC93434),
    errorSoft = Color(0xFFFCE7E7),
    outline = Color(0xFFDCDCD8),
    dark = false,
)

val ChurDarkColors = ChurColors(
    canvas = Color(0xFF0A0A0A),
    surface = Color(0xFF111111),
    surfaceSubtle = Color(0xFF171717),
    surfaceRaised = Color(0xFF1D1D1D),
    surfaceSunken = Color(0xFF050505),
    ink = Color(0xFFF5F5F3),
    inkMuted = Color(0xFFA3A39D),
    accent = Color(0xFF7D98FF),
    accentPressed = Color(0xFFA7B7FF),
    accentSoft = Color(0xFF1C2852),
    focus = Color(0xFF9FB1FF),
    selectionSoft = Color(0xFF253569),
    brandCord = Color(0xFFD54A47),
    warning = Color(0xFFD5AA52),
    error = Color(0xFFF06C6C),
    errorSoft = Color(0xFF451919),
    outline = Color(0xFF2A2A2A),
    dark = true,
)

object ViewerColors {
    val canvas = Color(0xFF000000)

    val chromeScrim = Color(0xB8000000)

    val content = Color(0xFFFFFFFF)
}

object ChurSpacing {
    val hairline = 2.dp

    val one = 4.dp

    val two = 8.dp

    val three = 12.dp

    val gutter = 16.dp

    val gutterMedium = 24.dp

    val gutterExpanded = 32.dp

    val largeGroup = 48.dp

    val section = 64.dp

    val sectionMedium = 96.dp

    val sectionExpanded = 128.dp
}

val LocalChurColors: ProvidableCompositionLocal<ChurColors> =
    staticCompositionLocalOf { ChurLightColors }

private val churTypography = Typography().let { base ->
    base.copy(
        headlineMedium = base.headlineMedium.copy(
            fontWeight = FontWeight.W600,
            letterSpacing = (-0.4).sp,
        ),
        headlineSmall = base.headlineSmall.copy(
            fontWeight = FontWeight.W600,
            letterSpacing = (-0.3).sp,
        ),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.W600),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.W500),
    )
}

val DiagnosticTextStyle: TextStyle = TextStyle(
    fontSize = 13.sp,
    fontWeight = FontWeight.W400,
    letterSpacing = 0.sp,
)

@Composable
fun churOutlinedTextFieldColors(): TextFieldColors {
    val colors = LocalChurColors.current
    return OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.focus,
        focusedLabelColor = colors.focus,
        cursorColor = colors.focus,
    )
}

@Composable
fun DestructiveButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = LocalChurColors.current
    val haptics = LocalHapticFeedback.current
    Button(
        enabled = enabled,
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            onClick()
        },
        modifier = modifier.heightIn(min = ChurSize.target),
        colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onInk),
        content = content,
    )
}

@Composable
fun ChurTheme(
    dark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (dark) ChurDarkColors else ChurLightColors
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = colors.ink,
        onPrimary = colors.onInk,
        primaryContainer = colors.ink,
        onPrimaryContainer = colors.onInk,
        inversePrimary = if (dark) ChurLightColors.accent else ChurDarkColors.accent,
        secondary = colors.accent,
        onSecondary = colors.onInk,
        secondaryContainer = colors.accentSoft,
        onSecondaryContainer = colors.ink,
        tertiary = colors.inkMuted,
        onTertiary = colors.onInk,
        tertiaryContainer = colors.surfaceSubtle,
        onTertiaryContainer = colors.ink,
        background = colors.canvas,
        onBackground = colors.ink,
        surface = colors.surface,
        onSurface = colors.ink,
        surfaceVariant = colors.surfaceSubtle,
        onSurfaceVariant = colors.inkMuted,
        surfaceTint = Color.Transparent,
        inverseSurface = colors.ink,
        inverseOnSurface = colors.onInk,
        error = colors.error,
        onError = colors.onInk,
        errorContainer = colors.surfaceSubtle,
        onErrorContainer = colors.error,
        outline = colors.outline,
        outlineVariant = colors.outline,
        scrim = Color.Black,
        surfaceBright = colors.surfaceRaised,
        surfaceDim = colors.surfaceSunken,
        surfaceContainerLowest = if (dark) colors.surfaceSunken else colors.surface,
        surfaceContainerLow = colors.surfaceSubtle,
        surfaceContainer = colors.surfaceSubtle,
        surfaceContainerHigh = if (dark) colors.surfaceRaised else colors.surfaceSunken,
        surfaceContainerHighest = if (dark) colors.surfaceRaised else colors.surfaceSunken,
        primaryFixed = ChurLightColors.ink,
        primaryFixedDim = ChurLightColors.inkMuted,
        onPrimaryFixed = Color.White,
        onPrimaryFixedVariant = Color.White,
        secondaryFixed = ChurLightColors.accentSoft,
        secondaryFixedDim = ChurDarkColors.accent,
        onSecondaryFixed = ChurLightColors.ink,
        onSecondaryFixedVariant = ChurLightColors.ink,
        tertiaryFixed = ChurLightColors.surfaceSubtle,
        tertiaryFixedDim = ChurLightColors.surfaceSunken,
        onTertiaryFixed = ChurLightColors.ink,
        onTertiaryFixedVariant = ChurLightColors.inkMuted,
    )
    val selectionColors = TextSelectionColors(
        handleColor = colors.accent,
        backgroundColor = colors.selectionSoft,
    )
    CompositionLocalProvider(
        LocalChurColors provides colors,
        LocalChurMotion provides ChurMotion(reducedMotion = rememberReducedMotion()),
        LocalTextSelectionColors provides selectionColors,
    ) {
        MaterialTheme(colorScheme = scheme, typography = churTypography, content = content)
    }
}
