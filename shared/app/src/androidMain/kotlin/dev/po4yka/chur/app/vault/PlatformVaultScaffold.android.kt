package dev.po4yka.chur.app.vault

import android.app.UiModeManager
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeSourceRetention
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import dev.po4yka.chur.app.theme.LocalChurColors
import dev.po4yka.chur.app.theme.WidthClass

/**
 * A renderer owned by the unlocked shell, never by the Activity or a singleton.
 * Sources contain only the shared content. Native video surfaces remain secure
 * and outside the capture; they are never copied to make the material work.
 */
@OptIn(ExperimentalHazeApi::class)
@Composable
internal actual fun PlatformVaultScaffold(
    state: VaultUiState,
    actions: VaultActions,
    navigationBusy: Boolean,
    topBar: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit,
    snackbarHost: @Composable () -> Unit,
    floatingActionButton: @Composable () -> Unit,
    content: @Composable (PaddingValues) -> Unit,
) {
    val colors = LocalChurColors.current
    val direction = LocalLayoutDirection.current
    val highContrast = rememberHighContrastChrome()
    val effectsEnabled = Build.VERSION.SDK_INT >= 31 && !highContrast
    val source = rememberHazeState()
    // Exact source semantics keep this retention policy authoritative even on
    // newer OS versions. The experimental native window-backdrop flag stays off.
    val input = remember(source) {
        HazeInput.Sources(source, retention = HazeSourceRetention.ClearWhenUnavailable)
    }
    val glassStyle = remember(colors.surface) {
        GlassStyle.regular.then {
            backgroundColor(colors.surface)
            tint(colors.surface.copy(alpha = 0.54f))
            shape(RoundedCornerShape(0.dp))
            chromaticAberrationStrength(0f)
        }
    }
    val blurStyle = remember(colors.surface) {
        HazeBlurStyle {
            backgroundColor(colors.surface)
            blurRadius(24.dp)
            colorEffects(listOf(HazeColorEffect.tint(colors.surface.copy(alpha = 0.72f))))
            noiseFactor(0f)
        }
    }
    val material = when {
        !effectsEnabled -> Modifier.background(colors.surface)
        Build.VERSION.SDK_INT >= 33 -> Modifier.hazeGlass(input = input, style = glassStyle)
        else -> Modifier.hazeBlur(input = input, style = blurStyle)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = WidthClass.of(maxWidth.value.toInt()) != WidthClass.COMPACT
        val showRail = wide && state.selectedCount == 0
        val sideInsets = if (wide) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)) else Modifier
        Row(Modifier.fillMaxSize().then(sideInsets)) {
            if (showRail) VaultNavigationRail(state, actions)
            Scaffold(
                containerColor = colors.canvas,
                topBar = { Box(Modifier.fillMaxWidth().then(material)) { topBar() } },
                bottomBar = { if (!showRail) Box(Modifier.fillMaxWidth().then(material)) { bottomBar() } },
                snackbarHost = snackbarHost,
                floatingActionButton = floatingActionButton,
            ) { padding ->
                CompositionLocalProvider(LocalVaultBottomInset provides padding.calculateBottomPadding(), LocalWideVaultLayout provides wide) {
                    // Disposal removes the source layer immediately on route changes.
                    // The entire source/effect graph leaves composition at vault lock.
                    key(state.destination, state.openAlbum?.id, state.libraryScopeTitle) {
                        Box(Modifier.fillMaxSize().then(if (effectsEnabled) Modifier.hazeSource(source) else Modifier)) {
                            content(
                                PaddingValues(
                                    start = padding.calculateStartPadding(direction),
                                    top = padding.calculateTopPadding(),
                                    end = padding.calculateEndPadding(direction),
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultNavigationRail(state: VaultUiState, actions: VaultActions) {
    val colors = LocalChurColors.current
    val itemWidth = 88.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    NavigationRail(containerColor = colors.surface) {
        Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup(), horizontalAlignment = Alignment.CenterHorizontally) {
            VaultDestination.entries.forEach { destination ->
                NavigationRailItem(
                    selected = state.destination == destination && state.openAlbum == null,
                    onClick = { actions.onDestination(destination) },
                    icon = { Icon(glyphFor(destination), contentDescription = null) },
                    label = { Text(destination.label, textAlign = TextAlign.Center) },
                    modifier = Modifier.width(itemWidth),
                    colors = NavigationRailItemDefaults.colors(
                        selectedIconColor = colors.accent, selectedTextColor = colors.ink,
                        indicatorColor = colors.accentSoft, unselectedIconColor = colors.inkMuted,
                        unselectedTextColor = colors.ink,
                    ),
                )
            }
        }
    }
}

/** Public Android contrast preferences; no hidden settings or extra permission. */
@Composable
private fun rememberHighContrastChrome(): Boolean {
    val context = LocalContext.current
    val uiMode = remember(context) { context.getSystemService(UiModeManager::class.java) }
    val accessibility = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    var contrast by remember(uiMode) {
        mutableStateOf(if (Build.VERSION.SDK_INT >= 34) uiMode?.contrast ?: 0f else 0f)
    }
    var highContrastText by remember(accessibility) {
        mutableStateOf(Build.VERSION.SDK_INT >= 36 && accessibility?.isHighContrastTextEnabled == true)
    }
    DisposableEffect(uiMode, accessibility, context) {
        val contrastListener = if (Build.VERSION.SDK_INT >= 34 && uiMode != null) {
            UiModeManager.ContrastChangeListener { contrast = it }.also {
                uiMode.addContrastChangeListener(context.mainExecutor, it)
                contrast = uiMode.contrast
            }
        } else null
        val textListener = if (Build.VERSION.SDK_INT >= 36 && accessibility != null) {
            AccessibilityManager.HighContrastTextStateChangeListener { highContrastText = it }.also {
                accessibility.addHighContrastTextStateChangeListener(context.mainExecutor, it)
                highContrastText = accessibility.isHighContrastTextEnabled
            }
        } else null
        onDispose {
            if (Build.VERSION.SDK_INT >= 34 && contrastListener != null) {
                uiMode?.removeContrastChangeListener(contrastListener)
            }
            if (Build.VERSION.SDK_INT >= 36 && textListener != null) {
                accessibility?.removeHighContrastTextStateChangeListener(textListener)
            }
        }
    }
    return contrast > 0f || highContrastText
}
