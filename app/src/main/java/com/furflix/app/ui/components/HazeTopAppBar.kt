package com.furflix.app.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.furflix.app.ui.glass.LiquidGlassTopBar
import com.furflix.app.ui.glass.LocalGlassBackdrop
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.backdrop.Backdrop
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.blur.hazeBlur

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HazeTopAppBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState,
    backdrop: Backdrop? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {}
) {
    if (LocalLiquidGlassConfig.current.enabled) {
        LiquidGlassTopBar(
            title = title,
            modifier = modifier,
            backdrop = backdrop ?: LocalGlassBackdrop.current,
            navigationIcon = navigationIcon,
            actions = actions
        )
        return
    }

    TopAppBar(
        title = title,
        navigationIcon = navigationIcon,
        actions = actions,
        modifier = modifier.hazeBlur(
            input = HazeInput.Sources(hazeState),
            style = DefaultHazeStyle
        ),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent
        )
    )
}
