package com.furflix.app.ui.screens

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Balance
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.LensBlur
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import com.furflix.app.R
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.ui.components.HazeTopAppBar
import com.furflix.app.ui.components.copyTextToClipboard
import com.furflix.app.ui.glass.LiquidGlassScreenHost
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.conditionalHazeSource
import com.furflix.app.ui.glass.liquidGlassCard
import com.furflix.app.ui.theme.AppIcon
import com.furflix.app.ui.theme.appCardSurfaceColor
import com.furflix.app.ui.theme.appScreenContainerColor
import dev.chrisbanes.haze.HazeState

private const val REPO_SLUG = "nosgk/FurFlix-client-for-Android-fork"
private const val REPO_URL = "https://github.com/$REPO_SLUG"
private const val REPO_ISSUES_URL = "$REPO_URL/issues"
private const val REPO_RELEASES_URL = "$REPO_URL/releases"
private const val UPSTREAM_URL = "https://github.com/FurrychX/FurFlix-client-for-Android"
private const val LIQUID_GLASS_URL = "https://github.com/Kyant0/AndroidLiquidGlass"
private const val HAZE_URL = "https://github.com/chrisbanes/haze"

private data class OpenSourceDependency(
    val name: String,
    val author: String,
    val license: String,
    val url: String
)

private val OPEN_SOURCE_DEPENDENCIES = listOf(
    OpenSourceDependency(
        name = "FurFlix (Upstream)",
        author = "FurrychX (Pavel)",
        license = "Open Source",
        url = UPSTREAM_URL
    ),
    OpenSourceDependency(
        name = "Jetpack Compose & Material 3",
        author = "The Android Open Source Project",
        license = "Apache-2.0",
        url = "https://developer.android.com/jetpack/compose"
    ),
    OpenSourceDependency(
        name = "AndroidX (Navigation, Media3, Room, DataStore)",
        author = "The Android Open Source Project",
        license = "Apache-2.0",
        url = "https://developer.android.com/jetpack/androidx"
    ),
    OpenSourceDependency(
        name = "Kotlin Coroutines & Serialization",
        author = "JetBrains",
        license = "Apache-2.0",
        url = "https://github.com/Kotlin/kotlinx.coroutines"
    ),
    OpenSourceDependency(
        name = "Coil 3",
        author = "Coil Contributors",
        license = "Apache-2.0",
        url = "https://github.com/coil-kt/coil"
    ),
    OpenSourceDependency(
        name = "OkHttp 5",
        author = "Square, Inc.",
        license = "Apache-2.0",
        url = "https://github.com/square/okhttp"
    ),
    OpenSourceDependency(
        name = "jsoup",
        author = "Jonathan Hedley",
        license = "MIT",
        url = "https://jsoup.org/"
    ),
    OpenSourceDependency(
        name = "Haze",
        author = "Chris Banes",
        license = "Apache-2.0",
        url = HAZE_URL
    ),
    OpenSourceDependency(
        name = "AndroidLiquidGlass",
        author = "Kyant0",
        license = "Apache-2.0",
        url = LIQUID_GLASS_URL
    ),
    OpenSourceDependency(
        name = "PdfBox-Android",
        author = "Tom Roush / Apache PDFBox",
        license = "Apache-2.0",
        url = "https://github.com/TomRoush/PdfBox-Android"
    )
)

/** Clean 24x24 GitHub mark vector matching the grouped About list style. */
private val GitHubMarkIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "GitHubMark",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(12f, 2f)
            curveTo(6.48f, 2f, 2f, 6.58f, 2f, 12.26f)
            curveTo(2f, 16.79f, 4.87f, 20.63f, 8.84f, 21.99f)
            curveTo(9.34f, 22.08f, 9.52f, 21.77f, 9.52f, 21.5f)
            curveTo(9.52f, 21.26f, 9.51f, 20.62f, 9.51f, 19.77f)
            curveTo(6.73f, 20.39f, 6.14f, 18.4f, 6.14f, 18.4f)
            curveTo(5.68f, 17.22f, 5.03f, 16.9f, 5.03f, 16.9f)
            curveTo(4.12f, 16.27f, 5.1f, 16.28f, 5.1f, 16.28f)
            curveTo(6.1f, 16.35f, 6.63f, 17.34f, 6.63f, 17.34f)
            curveTo(7.52f, 18.9f, 8.97f, 18.45f, 9.54f, 18.19f)
            curveTo(9.63f, 17.53f, 9.89f, 17.08f, 10.18f, 16.82f)
            curveTo(7.96f, 16.56f, 5.62f, 15.69f, 5.62f, 11.77f)
            curveTo(5.62f, 10.65f, 6.01f, 9.74f, 6.65f, 9.02f)
            curveTo(6.55f, 8.76f, 6.2f, 7.72f, 6.75f, 6.31f)
            curveTo(6.75f, 6.31f, 7.59f, 6.03f, 9.5f, 7.36f)
            curveTo(10.3f, 7.13f, 11.15f, 7.02f, 12f, 7.02f)
            curveTo(12.85f, 7.02f, 13.7f, 7.13f, 14.5f, 7.36f)
            curveTo(16.41f, 6.03f, 17.25f, 6.31f, 17.25f, 6.31f)
            curveTo(17.8f, 7.72f, 17.45f, 8.76f, 17.35f, 9.02f)
            curveTo(17.99f, 9.74f, 18.38f, 10.65f, 18.38f, 11.77f)
            curveTo(18.38f, 15.7f, 16.04f, 16.56f, 13.81f, 16.81f)
            curveTo(14.17f, 17.13f, 14.5f, 17.76f, 14.5f, 18.73f)
            curveTo(14.5f, 20.11f, 14.49f, 21.22f, 14.49f, 21.5f)
            curveTo(14.49f, 21.77f, 14.67f, 22.09f, 15.18f, 21.99f)
            curveTo(19.14f, 20.63f, 22f, 16.79f, 22f, 12.26f)
            curveTo(22f, 6.58f, 17.52f, 2f, 12f, 2f)
            close()
        }
    }.build()
}

/** Clean 24x24 Git branch/fork icon matching the reference About list style. */
private val GitForkIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "GitFork",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        // Vertical trunk + curved branch
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(6f, 8.5f)
            lineTo(6f, 15.5f)
            moveTo(18f, 8.5f)
            curveTo(18f, 12.2f, 15.2f, 13.5f, 11f, 13.5f)
            lineTo(6f, 13.5f)
        }
        // Top-left node
        path(stroke = SolidColor(Color.White), strokeLineWidth = 2f) {
            moveTo(6f, 3.5f)
            arcTo(2.5f, 2.5f, 0f, true, true, 5.99f, 3.5f)
            close()
        }
        // Top-right node
        path(stroke = SolidColor(Color.White), strokeLineWidth = 2f) {
            moveTo(18f, 3.5f)
            arcTo(2.5f, 2.5f, 0f, true, true, 17.99f, 3.5f)
            close()
        }
        // Bottom-left node
        path(stroke = SolidColor(Color.White), strokeLineWidth = 2f) {
            moveTo(6f, 15.5f)
            arcTo(2.5f, 2.5f, 0f, true, true, 5.99f, 15.5f)
            close()
        }
    }.build()
}

/**
 * 「关于」页：本 fork（nosgk/FurFlix-client-for-Android-fork）的项目与开源信息页。
 * 布局结构采用居中应用徽标 + 可复制版本胶囊 + 分组列表卡片（项目信息 / 致谢与开源许可证）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutDeveloperScreen(
    onBack: () -> Unit
) {
    val hazeState = remember { HazeState() }
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val repository = remember { FurRepository.getInstance(context) }
    val appIcon by repository.appIconFlow.collectAsState(initial = AppIcon.DARK)
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val copiedToast = stringResource(R.string.toast_copied)

    val (versionName, versionCode) = remember(context) { readAppVersion(context) }
    val versionPillText = remember(versionName, versionCode) { "$versionName+$versionCode" }
    val diagnosticVersion = remember(versionName, versionCode) {
        "FurFlix $versionName+$versionCode (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})"
    }

    var showLicensesDialog by remember { mutableStateOf(false) }

    LiquidGlassScreenHost(
        overlay = { pageBackdrop ->
            if (glassEnabled) {
                HazeTopAppBar(
                    title = {
                        Text(
                            stringResource(R.string.about_developer_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back)
                            )
                        }
                    },
                    hazeState = hazeState,
                    backdrop = pageBackdrop
                )
            }
        }
    ) {
        Scaffold(
            containerColor = appScreenContainerColor(),
            topBar = {
                if (!glassEnabled) {
                    HazeTopAppBar(
                        title = {
                            Text(
                                stringResource(R.string.about_developer_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.action_back)
                                )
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
                Spacer(modifier = Modifier.height(22.dp))

                // Centered App Emblem
                Image(
                    painter = painterResource(id = appIcon.previewRes),
                    contentDescription = "FurFlix",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(76.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            RoundedCornerShape(22.dp)
                        )
                )

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = "FurFlix",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Copyable Version Pill
                Surface(
                    shape = CircleShape,
                    color = if (glassEnabled) {
                        Color.White.copy(alpha = 0.08f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
                    },
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            copyTextToClipboard(
                                context = context,
                                text = diagnosticVersion,
                                label = "furflix_version",
                                toastMessage = copiedToast
                            )
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = versionPillText,
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = stringResource(R.string.cd_copy),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(28.dp))

                // ── Card 1: Version, GitHub, Issues, Upstream ───────────────────
                AboutGroupedCard {
                    AboutListItem(
                        icon = Icons.Default.Error,
                        title = stringResource(R.string.about_version_title),
                        subtitle = stringResource(
                            R.string.about_version_detail,
                            versionName,
                            versionCode,
                            Build.VERSION.RELEASE,
                            Build.VERSION.SDK_INT
                        ),
                        onClick = { openExternalUrl(context, REPO_RELEASES_URL) },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            copyTextToClipboard(context, diagnosticVersion, "furflix_version", copiedToast)
                        }
                    )
                    AboutCardDivider()
                    AboutListItem(
                        icon = GitHubMarkIcon,
                        title = "GitHub",
                        subtitle = REPO_SLUG,
                        onClick = { openExternalUrl(context, REPO_URL) },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            copyTextToClipboard(context, REPO_URL, "furflix_github", copiedToast)
                        }
                    )
                    AboutCardDivider()
                    AboutListItem(
                        icon = Icons.Default.BugReport,
                        title = stringResource(R.string.about_issues_title),
                        subtitle = "$REPO_SLUG/issues",
                        onClick = { openExternalUrl(context, REPO_ISSUES_URL) },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            copyTextToClipboard(context, REPO_ISSUES_URL, "furflix_issues", copiedToast)
                        }
                    )
                    AboutCardDivider()
                    AboutListItem(
                        icon = GitForkIcon,
                        title = stringResource(R.string.about_upstream_title),
                        subtitle = stringResource(R.string.about_upstream_desc),
                        onClick = { openExternalUrl(context, UPSTREAM_URL) },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            copyTextToClipboard(context, UPSTREAM_URL, "furflix_upstream", copiedToast)
                        }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // ── Card 2: Acknowledgements & Open Source Licenses ─────────────
                AboutGroupedCard {
                    AboutListItem(
                        icon = Icons.Outlined.FavoriteBorder,
                        title = stringResource(R.string.about_acknowledgements_title),
                        subtitle = stringResource(R.string.about_acknowledgements_desc),
                        onClick = null
                    )
                    AboutCardDivider()
                    AboutListItem(
                        icon = Icons.Default.LensBlur,
                        title = "AndroidLiquidGlass",
                        subtitle = stringResource(R.string.about_credit_liquid_glass_desc),
                        onClick = { openExternalUrl(context, LIQUID_GLASS_URL) },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            copyTextToClipboard(context, LIQUID_GLASS_URL, "android_liquid_glass", copiedToast)
                        }
                    )
                    AboutCardDivider()
                    AboutListItem(
                        icon = Icons.AutoMirrored.Filled.MenuBook,
                        title = "Haze",
                        subtitle = stringResource(R.string.about_credit_haze_desc),
                        onClick = { openExternalUrl(context, HAZE_URL) },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            copyTextToClipboard(context, HAZE_URL, "haze", copiedToast)
                        }
                    )
                    AboutCardDivider()
                    AboutListItem(
                        icon = Icons.Default.Balance,
                        title = stringResource(R.string.about_licenses_title),
                        subtitle = null,
                        onClick = { showLicensesDialog = true }
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = stringResource(R.string.about_disclaimer),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )

                Spacer(modifier = Modifier.height(36.dp))
            }
        }
    }

    if (showLicensesDialog) {
        OpenSourceLicensesDialog(
            onDismiss = { showLicensesDialog = false },
            onOpenUrl = { url -> openExternalUrl(context, url) }
        )
    }
}

@Composable
private fun AboutGroupedCard(content: @Composable ColumnScope.() -> Unit) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val shape = RoundedCornerShape(if (glassEnabled) glassStyle.scaledCorner(18.dp) else 16.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (glassEnabled) Modifier.liquidGlassCard(baseCorner = 18.dp) else Modifier),
        shape = shape,
        color = if (glassEnabled) {
            Color.Transparent
        } else {
            appCardSurfaceColor(MaterialTheme.colorScheme.surfaceContainer)
        },
        border = if (glassEnabled) {
            null
        } else {
            BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f))
        }
    ) {
        Column(content = content)
    }
}

@Composable
private fun AboutCardDivider() {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AboutListItem(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)? = null
) {
    val interactionModifier = when {
        onClick != null && onLongClick != null -> Modifier.combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick
        )
        onClick != null -> Modifier.clickable(onClick = onClick)
        else -> Modifier
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(interactionModifier)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(20.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun OpenSourceLicensesDialog(
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        SettingsDialogSurface(
            modifier = Modifier.heightIn(max = 520.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Balance,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.about_licenses_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                ) {
                    itemsIndexed(OPEN_SOURCE_DEPENDENCIES) { index, dep ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onOpenUrl(dep.url) }
                                .padding(horizontal = 6.dp, vertical = 10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = dep.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = dep.license,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = dep.author,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (index < OPEN_SOURCE_DEPENDENCIES.lastIndex) {
                            AboutCardDivider()
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_ok))
                    }
                }
            }
        }
    }
}

private fun readAppVersion(context: Context): Pair<String, Long> = runCatching {
    val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
    val name = pkg.versionName?.takeIf { it.isNotBlank() } ?: "1.1"
    val code = PackageInfoCompat.getLongVersionCode(pkg)
    name to code
}.getOrDefault("1.1" to 2L)

private fun openExternalUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    }
}
