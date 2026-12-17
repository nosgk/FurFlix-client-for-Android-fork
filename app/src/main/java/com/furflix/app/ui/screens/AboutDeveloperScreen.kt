package com.furflix.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.furflix.app.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import com.furflix.app.ui.components.HazeTopAppBar
import com.furflix.app.ui.glass.LiquidGlassScreenHost
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.conditionalHazeSource
import com.furflix.app.ui.glass.liquidGlassCard
import com.furflix.app.ui.glass.liquidGlassChip
import com.furflix.app.ui.theme.DarkSurfaceVariant
import com.furflix.app.ui.theme.SubtleGray
import dev.chrisbanes.haze.HazeState

/**
 * 「关于」页：本 fork（nosgk/FurFlix-client-for-Android-fork）的项目信息页。
 * 2026-11-26 重写——原上游开发者页（Pavel 的社交链接与 Monobank/USDT/BTC
 * 捐赠地址）整体移除；捐赠与社交属上游作者个人事务，与本仓库无关。
 * 仓库已转私有，GitHub 链接仅对有权限的账号可见，作为项目信息入口保留。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutDeveloperScreen(
    onBack: () -> Unit
) {
    val hazeState = remember { HazeState() }
    val context = LocalContext.current
    val glassEnabled = LocalLiquidGlassConfig.current.enabled

    LiquidGlassScreenHost(
        overlay = { pageBackdrop ->
            if (glassEnabled) {
                HazeTopAppBar(
                    title = { Text(stringResource(R.string.about_developer_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                        }
                    },
                    hazeState = hazeState,
                    backdrop = pageBackdrop
                )
            }
        }
    ) {
    Scaffold(
        containerColor = if (glassEnabled) Color.Transparent else MaterialTheme.colorScheme.background,
        topBar = {
            if (!glassEnabled) {
                HazeTopAppBar(
                    title = { Text(stringResource(R.string.about_developer_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                        }
                    },
                    hazeState = hazeState
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .conditionalHazeSource(hazeState, glassEnabled)
                .verticalScroll(rememberScrollState())
                .then(
                    if (glassEnabled) {
                        Modifier.padding(
                            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 68.dp,
                            bottom = padding.calculateBottomPadding()
                        )
                    } else {
                        Modifier.padding(padding)
                    }
                )
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(24.dp))

            // App icon & name
            Box(
                modifier = Modifier
                    .size(100.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Pets,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(50.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            SelectionContainer {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "FurFlix",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.about_fork_role),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.about_fork_bio),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SubtleGray,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(32.dp))

            // Project
            Text(
                text = stringResource(R.string.about_project_section),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))

            InfoCard(
                icon = Icons.Default.Code,
                title = stringResource(R.string.about_repo_title),
                subtitle = "nosgk/FurFlix-client-for-Android-fork",
                buttonText = stringResource(R.string.about_btn_open),
                onClick = {
                    val intent = Intent(
                        Intent.ACTION_VIEW,
                        "https://github.com/nosgk/FurFlix-client-for-Android-fork".toUri()
                    )
                    context.startActivity(intent)
                }
            )

            Spacer(modifier = Modifier.height(12.dp))

            InfoCard(
                icon = Icons.Default.Info,
                title = stringResource(R.string.about_upstream_title),
                subtitle = "FurrychX/FurFlix-client-for-Android",
                buttonText = stringResource(R.string.about_btn_open),
                onClick = {
                    val intent = Intent(
                        Intent.ACTION_VIEW,
                        "https://github.com/FurrychX/FurFlix-client-for-Android".toUri()
                    )
                    context.startActivity(intent)
                }
            )

            Spacer(modifier = Modifier.height(48.dp))
        }
    }
    }
}

@Composable
private fun InfoCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    buttonText: String,
    onClick: () -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (glassEnabled) Modifier.liquidGlassCard(baseCorner = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (glassEnabled) glassStyle.scaledCorner(20.dp) else 16.dp),
        color = if (glassEnabled) Color.Transparent else DarkSurfaceVariant
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (glassEnabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.width(16.dp))
            SelectionContainer(modifier = Modifier.weight(1f)) {
                Column {
                    Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SubtleGray)
                }
            }
            Spacer(modifier = Modifier.width(16.dp))

            Box(
                modifier = Modifier
                    .then(
                        if (glassEnabled) {
                            Modifier.liquidGlassChip(selected = true)
                        } else {
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
                        }
                    )
                    .clickable(onClick = onClick)
            ) {
                Text(
                    text = buttonText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (glassEnabled) Color.White else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
    }
}
