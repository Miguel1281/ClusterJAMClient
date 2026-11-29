package com.clusterjam.mobile.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import com.clusterjam.mobile.R

private fun clusterJamColorScheme(ink: Color, background: Color) =
    lightColorScheme(
        primary = ink,
        onPrimary = JamColors.Surface,
        primaryContainer = JamColors.Highlight,
        onPrimaryContainer = ink,
        secondary = JamColors.Muted,
        onSecondary = JamColors.Surface,
        secondaryContainer = JamColors.Highlight,
        onSecondaryContainer = ink,
        tertiary = JamColors.Muted,
        onTertiary = JamColors.Surface,
        tertiaryContainer = JamColors.Highlight,
        onTertiaryContainer = ink,
        background = background,
        onBackground = JamColors.Text,
        surface = JamColors.Surface,
        onSurface = JamColors.Text,
        surfaceVariant = JamColors.Highlight,
        onSurfaceVariant = JamColors.Muted,
        surfaceTint = ink,
        surfaceBright = JamColors.Surface,
        surfaceDim = JamColors.Highlight,
        surfaceContainerLowest = JamColors.Surface,
        surfaceContainerLow = background,
        surfaceContainer = background,
        surfaceContainerHigh = JamColors.Highlight,
        surfaceContainerHighest = JamColors.Highlight,
        outline = JamColors.ControlBorder,
        outlineVariant = JamColors.Border,
        error = JamColors.Error,
        onError = JamColors.Surface,
        errorContainer = JamColors.ErrorBackground,
        onErrorContainer = JamColors.Error,
        inverseSurface = JamColors.Text,
        inverseOnSurface = JamColors.Surface,
        inversePrimary = JamColors.Highlight,
        scrim = JamColors.Text,
    )

/** Fixed identity, independent of wallpaper and system night mode. */
@Composable
fun ClusterJAMClientTheme(content: @Composable () -> Unit) {
    val ink = colorResource(R.color.jam_ink)
    val background = colorResource(R.color.jam_canvas)
    MaterialTheme(
        colorScheme = remember(ink, background) { clusterJamColorScheme(ink, background) },
        typography = Typography,
        shapes = JamShapes,
        content = content,
    )
}
