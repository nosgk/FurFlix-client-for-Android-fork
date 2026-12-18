package com.furflix.app.ui.screens

import android.content.Context
import android.graphics.Color as AndroidColor
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.furflix.app.R
import com.furflix.app.data.model.Submission
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.ui.components.SubmissionTypeGroup
import com.furflix.app.ui.components.typeGroupOf
import com.furflix.app.ui.theme.ThemeConfig
import com.furflix.app.ui.theme.WallpaperManagerStore
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val NON_IMAGE_SUBMISSION_TYPES = setOf(
    SubmissionTypeGroup.MUSIC,
    SubmissionTypeGroup.TEXT,
    SubmissionTypeGroup.FLASH,
    SubmissionTypeGroup.VIDEO,
    SubmissionTypeGroup.DOCUMENT
)

private val HUE_SPECTRUM_COLORS = listOf(
    Color(0xFFFF0000),
    Color(0xFFFFFF00),
    Color(0xFF00FF00),
    Color(0xFF00FFFF),
    Color(0xFF0000FF),
    Color(0xFFFF00FF),
    Color(0xFFFF0000)
)

/**
 * Compact HSV + Hex color picker dialog shared by the custom accent and solid-wallpaper controls.
 */
@Composable
internal fun ThemeColorPickerDialog(
    @StringRes titleRes: Int,
    initialArgb: Long,
    swatches: List<Long>,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    val startArgb = ThemeConfig.forceOpaqueArgb(initialArgb)
    val initialHsv = remember(startArgb) {
        FloatArray(3).also { AndroidColor.colorToHSV(startArgb.toInt(), it) }
    }
    var hue by remember { mutableFloatStateOf(initialHsv[0].coerceIn(0f, 360f)) }
    var sat by remember { mutableFloatStateOf(initialHsv[1].coerceIn(0f, 1f)) }
    var value by remember { mutableFloatStateOf(initialHsv[2].coerceIn(0f, 1f)) }
    var hexInput by remember { mutableStateOf(ThemeConfig.formatHexRgb(startArgb)) }
    var hexError by remember { mutableStateOf(false) }

    val currentArgb = ThemeConfig.forceOpaqueArgb(
        AndroidColor.HSVToColor(floatArrayOf(hue, sat, value)).toLong()
    )
    val currentColor = Color(currentArgb)
    val pureHueColor = Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, 1f)))

    fun syncHexFromHsv(h: Float, s: Float, v: Float) {
        val packed = ThemeConfig.forceOpaqueArgb(AndroidColor.HSVToColor(floatArrayOf(h, s, v)).toLong())
        hexInput = ThemeConfig.formatHexRgb(packed)
        hexError = false
    }

    fun applyArgb(argb: Long) {
        val clean = ThemeConfig.forceOpaqueArgb(argb)
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(clean.toInt(), hsv)
        hue = hsv[0].coerceIn(0f, 360f)
        sat = hsv[1].coerceIn(0f, 1f)
        value = hsv[2].coerceIn(0f, 1f)
        hexInput = ThemeConfig.formatHexRgb(clean)
        hexError = false
    }

    Dialog(onDismissRequest = onDismiss) {
        SettingsDialogSurface {
            Column(modifier = Modifier.padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(currentColor)
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                                RoundedCornerShape(12.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Colorize,
                            contentDescription = null,
                            tint = if (currentColor.luminance() > 0.45f) Color.Black else Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(titleRes),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = ThemeConfig.formatHexRgb(currentArgb),
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (swatches.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(swatches) { swatch ->
                            val clean = ThemeConfig.forceOpaqueArgb(swatch)
                            val selected = clean == currentArgb
                            val swatchColor = Color(clean)
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                        },
                                        shape = CircleShape
                                    )
                                    .clickable { applyArgb(clean) },
                                contentAlignment = Alignment.Center
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = if (swatchColor.luminance() > 0.45f) Color.Black else Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }

                ColorChannelSlider(
                    label = stringResource(R.string.theme_color_hue),
                    valueText = "${hue.roundToInt()}°",
                    value = hue,
                    valueRange = 0f..360f,
                    trackBrush = Brush.horizontalGradient(HUE_SPECTRUM_COLORS),
                    thumbColor = pureHueColor,
                    onValueChange = {
                        hue = it
                        syncHexFromHsv(it, sat, value)
                    }
                )
                ColorChannelSlider(
                    label = stringResource(R.string.theme_color_saturation),
                    valueText = "${(sat * 100f).roundToInt()}%",
                    value = sat,
                    valueRange = 0f..1f,
                    trackBrush = Brush.horizontalGradient(
                        listOf(Color(AndroidColor.HSVToColor(floatArrayOf(hue, 0f, value))), pureHueColor)
                    ),
                    thumbColor = currentColor,
                    onValueChange = {
                        sat = it
                        syncHexFromHsv(hue, it, value)
                    }
                )
                ColorChannelSlider(
                    label = stringResource(R.string.theme_color_brightness),
                    valueText = "${(value * 100f).roundToInt()}%",
                    value = value,
                    valueRange = 0f..1f,
                    trackBrush = Brush.horizontalGradient(
                        listOf(Color.Black, Color(AndroidColor.HSVToColor(floatArrayOf(hue, sat, 1f))))
                    ),
                    thumbColor = currentColor,
                    onValueChange = {
                        value = it
                        syncHexFromHsv(hue, sat, it)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { raw ->
                        val filtered = raw.uppercase(java.util.Locale.ROOT).take(9)
                        hexInput = filtered
                        val parsed = ThemeConfig.parseHexRgb(filtered)
                        if (parsed != null) {
                            val hsv = FloatArray(3)
                            AndroidColor.colorToHSV(parsed.toInt(), hsv)
                            hue = hsv[0].coerceIn(0f, 360f)
                            sat = hsv[1].coerceIn(0f, 1f)
                            value = hsv[2].coerceIn(0f, 1f)
                            hexError = false
                        } else {
                            hexError = filtered.removePrefix("#").isNotEmpty()
                        }
                    },
                    singleLine = true,
                    isError = hexError,
                    label = { Text(stringResource(R.string.theme_color_hex_label)) },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(18.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { onConfirm(currentArgb) },
                        enabled = !hexError,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorChannelSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    trackBrush: Brush,
    thumbColor: Color,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(trackBrush)
                    .border(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), CircleShape)
            )
            Slider(
                value = value,
                onValueChange = onValueChange,
                valueRange = valueRange,
                colors = SliderDefaults.colors(
                    thumbColor = thumbColor,
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * Grid dialog letting the user pick a favorited image submission and save it as the app wallpaper.
 */
@Composable
internal fun FavoriteWallpaperPickerDialog(
    repository: FurRepository,
    initialFavorites: List<Submission>,
    onDismiss: () -> Unit,
    onImported: (Submission) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val importFailedMsg = stringResource(R.string.theme_wallpaper_import_failed)
    val loginRequiredMsg = stringResource(R.string.profile_login_required)
    val emptyFavoritesMsg = stringResource(R.string.profile_no_favorites)

    var items by remember { mutableStateOf(filterImageSubmissions(initialFavorites)) }
    var nextCursorUrl by remember { mutableStateOf<String?>(null) }
    var nextPage by remember { mutableIntStateOf(1) }
    var hasNext by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(items.isEmpty()) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var importingId by remember { mutableStateOf<String?>(null) }
    var reloadToken by remember { mutableIntStateOf(0) }

    fun loadPage(page: Int, cursor: String?, append: Boolean) {
        scope.launch {
            val username = repository.getUsername()
            if (username.isBlank()) {
                isLoading = false
                isLoadingMore = false
                errorMessage = loginRequiredMsg
                return@launch
            }
            if (append) isLoadingMore = true else isLoading = true
            errorMessage = null
            try {
                val payload = repository.getUserFavoritesWithPagination(username, page, cursor)
                val images = filterImageSubmissions(payload.submissions)
                items = if (append) {
                    (items + images).distinctBy { it.id }
                } else {
                    images
                }
                nextCursorUrl = payload.nextUrl
                nextPage = page + 1
                hasNext = payload.hasNext && !payload.nextUrl.isNullOrBlank()
                if (items.isEmpty() && !hasNext) {
                    errorMessage = emptyFavoritesMsg
                }
            } catch (err: Exception) {
                val msg = formatFavoriteLoadError(context, err.message)
                if (items.isEmpty()) {
                    errorMessage = msg
                } else {
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            } finally {
                isLoading = false
                isLoadingMore = false
            }
        }
    }

    LaunchedEffect(reloadToken) {
        if (reloadToken == 0 && items.isNotEmpty()) {
            // Seeded from WatchlistViewModel cache; leave hasNext false until the user refreshes
            // or quietly query page 1 cursor metadata so pagination works when scrolling down.
            val username = repository.getUsername()
            if (username.isNotBlank()) {
                val payload = runCatching {
                    repository.getUserFavoritesWithPagination(username, 1, null)
                }.getOrNull()
                if (payload != null) {
                    val fresh = filterImageSubmissions(payload.submissions)
                    if (fresh.isNotEmpty()) items = fresh
                    nextCursorUrl = payload.nextUrl
                    nextPage = 2
                    hasNext = payload.hasNext && !payload.nextUrl.isNullOrBlank()
                }
            }
        } else {
            loadPage(page = 1, cursor = null, append = false)
        }
    }

    Dialog(
        onDismissRequest = { if (importingId == null) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        SettingsDialogSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .heightIn(min = 260.dp, max = 560.dp)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Favorite,
                        contentDescription = null,
                        tint = Color(0xFFFF4D8D),
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.theme_wallpaper_pick_favorite_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { if (!isLoading && importingId == null) reloadToken++ },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.action_retry),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = { if (importingId == null) onDismiss() },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_cancel),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp, max = 460.dp),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        isLoading && items.isEmpty() -> {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                        errorMessage != null && items.isEmpty() -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(24.dp)
                            ) {
                                Text(
                                    text = errorMessage ?: "",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                OutlinedButton(onClick = { reloadToken++ }) {
                                    Text(stringResource(R.string.action_retry))
                                }
                            }
                        }
                        else -> {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(3),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(bottom = 6.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(items, key = { it.id }) { sub ->
                                    val isImportingThis = importingId == sub.id
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        border = if (isImportingThis) {
                                            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                        } else {
                                            BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                        },
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(0.85f)
                                            .clickable(enabled = importingId == null) {
                                                importingId = sub.id
                                                scope.launch {
                                                    val result = WallpaperManagerStore.importFromFavorite(
                                                        context = context,
                                                        repository = repository,
                                                        submission = sub
                                                    )
                                                    importingId = null
                                                    if (result.isSuccess) {
                                                        onImported(sub)
                                                    } else {
                                                        Toast.makeText(
                                                            context,
                                                            importFailedMsg,
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    }
                                                }
                                            }
                                    ) {
                                        Box(modifier = Modifier.fillMaxSize()) {
                                            AsyncImage(
                                                model = ImageRequest.Builder(context)
                                                    .data(sub.thumbnailUrl)
                                                    .crossfade(true)
                                                    .build(),
                                                contentDescription = sub.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            if (isImportingThis) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(Color.Black.copy(alpha = 0.55f)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    CircularProgressIndicator(
                                                        color = MaterialTheme.colorScheme.primary,
                                                        strokeWidth = 2.5.dp,
                                                        modifier = Modifier.size(26.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                if (hasNext) {
                                    item(span = { GridItemSpan(maxLineSpan) }) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isLoadingMore) {
                                                CircularProgressIndicator(
                                                    color = MaterialTheme.colorScheme.primary,
                                                    strokeWidth = 2.dp,
                                                    modifier = Modifier.size(24.dp)
                                                )
                                            } else {
                                                OutlinedButton(
                                                    onClick = { loadPage(nextPage, nextCursorUrl, append = true) },
                                                    shape = RoundedCornerShape(12.dp)
                                                ) {
                                                    Text(stringResource(R.string.theme_wallpaper_load_more))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatFavoriteLoadError(context: Context, detail: String?): String =
    context.getString(R.string.error_generic, detail ?: "")

private fun filterImageSubmissions(list: List<Submission>): List<Submission> =
    list.filter { sub ->
        sub.id.isNotBlank() &&
            sub.thumbnailUrl.isNotBlank() &&
            typeGroupOf(sub) !in NON_IMAGE_SUBMISSION_TYPES
    }
