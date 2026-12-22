package com.furflix.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import com.furflix.app.ui.glass.LiquidGlassDialogSurface
import com.furflix.app.ui.glass.LiquidGlassSlider
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.liquidGlassCard
import com.furflix.app.ui.glass.liquidGlassChip
import com.furflix.app.ui.glass.liquidPressFeedback
import com.furflix.app.ui.glass.performGlassClick
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.furflix.app.R
import com.furflix.app.data.remote.DynamicThumbnail
import com.furflix.app.player.AudioTrack
import com.furflix.app.player.CustomPlaylistStore
import com.furflix.app.player.PlaybackController
import com.furflix.app.player.PlaylistBuilder
import com.furflix.app.player.StoredPlaylistItem
import com.furflix.app.player.WaveformExtractor
import kotlinx.coroutines.launch
import com.furflix.app.ui.theme.DarkBackground
import com.furflix.app.ui.theme.DarkSurfaceVariant
import com.furflix.app.ui.theme.SubtleGray
import java.util.Locale

private fun formatAudioTime(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}

private fun formatKHz(hz: Int): String {
    val k = hz / 1000f
    return if (k % 1f == 0f) k.toInt().toString() else String.format(Locale.US, "%.1f", k)
}

/**
 * Music/音频作品的主媒体区（FA 详情页为 <audio> + Download 直链，无图可渲）。
 *
 * 本站播放器只是全局 [PlaybackController] 的一个遥控面板：播放态、进度、倍速、
 * 单曲循环都读它、改它。因此离开详情页音频继续播（后台服务接管），回到本页
 * 也自动接上当前进度——这是"后台无缝续播 + 全局迷你条"的前提。
 */
@Composable
fun AudioHeroContent(
    track: AudioTrack,
    queue: List<AudioTrack>,
    coverUrl: String?,
    modifier: Modifier = Modifier,
    onScrubbingChanged: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val state by PlaybackController.state.collectAsState()
    val untitledLabel = stringResource(R.string.player_untitled)

    // 本曲是否就是播放器当前曲：优先按 postId 匹配（避免空直链与已解析直链误判）
    val isCurrent = state.track?.let { current ->
        (track.postId.isNotEmpty() && current.postId == track.postId) ||
            (track.postId.isEmpty() && track.url.isNotEmpty() && current.url == track.url)
    } == true
    // 封面候选：列表缩略图优先，但**音频直链不能当图渲染**（列表对音频作品的
    // thumbnailUrl 兜底值可能就是音频直链，交给 Coil 必然解码失败 → 封面空白）
    val displayCover = listOfNotNull(coverUrl, track.coverUrl)
        .firstOrNull { it.isNotEmpty() && it != track.url }

    var speedMenuOpen by remember { mutableStateOf(false) }
    // 拖动中的本地回显值，避免被轮询进度顶回（按 postId 隔离，横滑切页不串态）
    var draggingValue by remember(track.postId) { mutableStateOf<Float?>(null) }
    // 刚 seek 完的本地回显：进度轮询有延迟，不顶住的话松手后会先弹回旧位置再跳过去
    // （用户看到的就是"快速拖动时进度条卡住不动"）。状态追上目标后交还。
    var seekOverrideMs by remember(track.postId) { mutableStateOf<Long?>(null) }
    LaunchedEffect(track.postId, state.positionMs, isCurrent) {
        if (!isCurrent) {
            seekOverrideMs = null
            return@LaunchedEffect
        }
        val target = seekOverrideMs
        if (target != null && kotlin.math.abs(state.positionMs - target) < 1500L) seekOverrideMs = null
    }

    // 波形：仅在当前曲目就绪后解一次（结果落盘缓存，同一作品不再重复解码）。
    // 解码失败/机型不支持就保持 null，界面自动退回普通进度条。
    var peaks by remember(track.url) { mutableStateOf<FloatArray?>(null) }
    LaunchedEffect(track.url, isCurrent, state.isReady) {
        if (peaks != null || !isCurrent || !state.isReady || track.url.isEmpty()) return@LaunchedEffect
        peaks = WaveformExtractor.peaks(context, track.url)
    }

    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (glassEnabled) {
                    Modifier
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .liquidGlassCard(baseCorner = 26.dp)
                        .padding(horizontal = 20.dp, vertical = 24.dp)
                } else {
                    Modifier
                        .background(DarkBackground)
                        .padding(horizontal = 24.dp, vertical = 28.dp)
                }
            )
    ) {
        // 音频类作品的站点缩略图原始分辨率普遍偏低（多为 200/300px），详情页按屏宽
        // 比例放大铺满会明显发虚。这里把封面固定为较小尺寸，并按显示像素向 CDN
        // 协商更高档位（DynamicThumbnail），从源头减少放大损耗。
        val coverSize = 180.dp
        val coverPx = with(LocalDensity.current) { coverSize.toPx() }
        val coverModel = displayCover
            ?.takeIf { it.isNotEmpty() }
            ?.let { DynamicThumbnail(it).bestThumbnailUrl(coverPx, coverPx) }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(coverSize)
                .clip(RoundedCornerShape(24.dp))
                .background(if (glassEnabled) Color(0xFF141822).copy(alpha = 0.55f) else DarkSurfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f), RoundedCornerShape(24.dp))
        ) {
            // 占位图标画在底层：无封面或封面加载失败时自然露出，而不是留一个空框
            Icon(
                Icons.Default.MusicNote,
                contentDescription = null,
                tint = SubtleGray,
                modifier = Modifier.size(64.dp)
            )
            if (coverModel != null) {
                AsyncImage(
                    model = coverModel,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // 封面排查用：logcat -s AudioHero 能看到实际使用的封面地址与候选来源
        LaunchedEffect(coverModel) {
            android.util.Log.i(
                "AudioHero",
                "cover=$coverModel list=$coverUrl track=${track.coverUrl} url=${track.url}"
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        androidx.compose.foundation.text.selection.SelectionContainer {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = track.title.ifEmpty { untitledLabel },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                if (track.artist.isNotEmpty()) {
                    Text(
                        text = track.artist,
                        fontSize = 12.sp,
                        color = SubtleGray,
                        maxLines = 1,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ── 传输控制：上一首 / 播放暂停 / 下一首 ─────────────────────────
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            IconButton(
                onClick = { PlaybackController.previous() },
                enabled = isCurrent && state.hasPrevious
            ) {
                Icon(
                    Icons.Default.SkipPrevious,
                    contentDescription = stringResource(R.string.player_previous),
                    tint = if (isCurrent && state.hasPrevious) Color.White else SubtleGray.copy(alpha = 0.4f)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            FilledIconButton(
                onClick = {
                    when {
                        !isCurrent -> PlaybackController.play(context, track, queue)
                        state.failed -> PlaybackController.retry(context)
                        else -> PlaybackController.togglePlayPause()
                    }
                },
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color(0xFF0A0A0A)
                ),
                modifier = Modifier.size(72.dp)
            ) {
                when {
                    !isCurrent -> Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(36.dp))
                    state.failed -> Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(36.dp))
                    state.isBuffering -> CircularProgressIndicator(
                        modifier = Modifier.size(30.dp),
                        color = Color(0xFF0A0A0A),
                        strokeWidth = 3.dp
                    )
                    state.isPlaying -> Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(36.dp))
                    else -> Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(36.dp))
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            IconButton(
                onClick = { PlaybackController.next() },
                enabled = isCurrent && state.hasNext
            ) {
                Icon(
                    Icons.Default.SkipNext,
                    contentDescription = stringResource(R.string.player_next),
                    tint = if (isCurrent && state.hasNext) Color.White else SubtleGray.copy(alpha = 0.4f)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // ── 进度 ────────────────────────────────────────────────────────
        val durationMs = if (isCurrent) state.durationMs else 0L
        val positionMs = seekOverrideMs ?: if (isCurrent) state.positionMs else 0L
        val sliderValue = draggingValue ?: if (durationMs > 0L) (positionMs.toFloat() / durationMs) else 0f
        // 波形画在进度条上方：拖动仍走 Slider；外层在 Initial 阶段通知父级 HorizontalPager 暂停横滑，
        // 彻底杜绝拖动音频进度条时误触详情页左右切换手势。
        val scrubGuardModifier = Modifier
            .fillMaxWidth()
            .pointerInput(track.postId) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val anyPressed = event.changes.any { it.pressed }
                        onScrubbingChanged(anyPressed)
                    }
                }
            }
        Column(modifier = scrubGuardModifier) {
            peaks?.let { data ->
                WaveformBar(
                    peaks = data,
                    progress = sliderValue.coerceIn(0f, 1f),
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            if (glassEnabled) {
                LiquidGlassSlider(
                    value = sliderValue.coerceIn(0f, 1f),
                    onValueChange = {
                        onScrubbingChanged(true)
                        draggingValue = it
                    },
                    onValueChangeFinished = {
                        if (isCurrent && durationMs > 0L) {
                            val target = ((draggingValue ?: 0f) * durationMs).toLong()
                            PlaybackController.seekTo(target)
                            seekOverrideMs = target
                        }
                        draggingValue = null
                        onScrubbingChanged(false)
                    },
                    enabled = isCurrent && durationMs > 0L && !state.failed,
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                )
            } else {
                Slider(
                    value = sliderValue.coerceIn(0f, 1f),
                    onValueChange = {
                        onScrubbingChanged(true)
                        draggingValue = it
                    },
                    onValueChangeFinished = {
                        if (isCurrent && durationMs > 0L) {
                            val target = ((draggingValue ?: 0f) * durationMs).toLong()
                            PlaybackController.seekTo(target)
                            seekOverrideMs = target
                        }
                        draggingValue = null
                        onScrubbingChanged(false)
                    },
                    enabled = isCurrent && durationMs > 0L && !state.failed,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = DarkSurfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = formatAudioTime(
                    if (draggingValue != null) ((draggingValue ?: 0f) * durationMs).toLong() else positionMs
                ),
                fontSize = 12.sp,
                color = SubtleGray
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = formatAudioTime(durationMs), fontSize = 12.sp, color = SubtleGray)
        }

        Spacer(modifier = Modifier.height(6.dp))

        // ── 单曲循环 / 倍速（变速不变调）────────────────────────────────
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            PlayerChip(
                icon = Icons.Default.RepeatOne,
                label = stringResource(R.string.player_repeat_one),
                active = isCurrent && state.repeatOne,
                enabled = isCurrent,
                onClick = { PlaybackController.setRepeatOne(!state.repeatOne) }
            )

            Spacer(modifier = Modifier.width(10.dp))

            Box {
                PlayerChip(
                    icon = null,
                    label = stringResource(R.string.player_speed_value, formatSpeed(state.speed)),
                    active = state.speed != 1f,
                    enabled = true,
                    onClick = { speedMenuOpen = true }
                )
                DropdownMenu(
                    expanded = speedMenuOpen,
                    onDismissRequest = { speedMenuOpen = false },
                    containerColor = if (glassEnabled) Color(0xEE141924) else MaterialTheme.colorScheme.surface,
                    border = if (glassEnabled) BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)) else null
                ) {
                    PlaybackController.SPEED_PRESETS.forEach { preset ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(R.string.player_speed_value, formatSpeed(preset)),
                                    fontWeight = if (preset == state.speed) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            onClick = {
                                PlaybackController.setSpeed(preset)
                                speedMenuOpen = false
                            }
                        )
                    }
                }
            }
        }

        // ── 播放列表：聚合该画师全部音乐 / 加入自定义列表 ──────────────────
        // 文案一律用 stringResource 在组合上下文取好：context.getString 是
        // error 级 lint（LocalContextGetResourceValueCall），且不随配置变化刷新
        val noMusicLabel = stringResource(R.string.playlist_no_music)
        val addedLabel = stringResource(R.string.playlist_added)
        val scope = rememberCoroutineScope()
        var scanning by remember { mutableStateOf(false) }
        var showListPicker by remember { mutableStateOf(false) }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            TextButton(
                enabled = !scanning && track.artistUsername.isNotEmpty(),
                onClick = {
                    scanning = true
                    scope.launch {
                        val list = PlaylistBuilder.artistMusic(context, track.artistUsername)
                        if (list.items.isEmpty()) {
                            Toast.makeText(context, noMusicLabel, Toast.LENGTH_SHORT).show()
                        } else {
                            val matchIdx = list.items.indexOfFirst { it.postId == track.postId }
                            val updatedItems = if (matchIdx >= 0 && track.url.isNotEmpty()) {
                                list.items.toMutableList().also { items ->
                                    val existing = items[matchIdx]
                                    items[matchIdx] = existing.copy(url = track.url)
                                }
                            } else {
                                list.items
                            }
                            PlaybackController.playPlaylist(
                                context,
                                list.copy(items = updatedItems),
                                matchIdx.coerceAtLeast(0)
                            )
                        }
                        scanning = false
                    }
                }
            ) {
                Text(
                    text = stringResource(
                        if (scanning) R.string.playlist_scanning else R.string.playlist_play_artist
                    ),
                    fontSize = 12.sp
                )
            }
            TextButton(onClick = { showListPicker = true }) {
                Text(text = stringResource(R.string.playlist_add_to), fontSize = 12.sp)
            }
        }

        if (showListPicker) {
            PlaylistPickerDialog(
                onDismiss = { showListPicker = false },
                onPick = { listId, _ ->
                    val store = CustomPlaylistStore.getInstance(context)
                    scope.launch {
                        store.addItem(
                            listId,
                            StoredPlaylistItem(
                                postId = track.postId,
                                title = track.title,
                                artist = track.artist,
                                coverUrl = track.coverUrl,
                                url = track.url,
                                artistUsername = track.artistUsername
                            )
                        )
                    }
                    Toast.makeText(context, addedLabel, Toast.LENGTH_SHORT).show()
                    showListPicker = false
                }
            )
        }

        // ── 流元数据：编解码器 / 采样率 / 比特率 / 声道 ───────────────────
        if (isCurrent && !state.stream.isEmpty) {
            Spacer(modifier = Modifier.height(14.dp))
            // 文案先无条件取好：stringResource 不放进 ?.let / buildList 这类非组合 lambda，
            // 免踩"@Composable 调用不在组合上下文"的编译错误
            val sampleRate = state.stream.sampleRateHz
            val bitrate = state.stream.bitrateBps
            val channels = state.stream.channelCount
            val sampleRateLabel = if (sampleRate != null) {
                stringResource(R.string.player_stream_sample_rate_value, formatKHz(sampleRate))
            } else null
            val bitrateLabel = if (bitrate != null) {
                stringResource(R.string.player_stream_bitrate_value, bitrate / 1000)
            } else null
            val channelLabel = when {
                channels == null -> null
                channels <= 1 -> stringResource(R.string.player_stream_channel_mono)
                channels == 2 -> stringResource(R.string.player_stream_channel_stereo)
                else -> stringResource(R.string.player_stream_channel_count, channels)
            }
            val parts = listOfNotNull(
                state.stream.codec,
                sampleRateLabel,
                bitrateLabel,
                channelLabel
            )
            if (parts.isNotEmpty()) {
                Text(
                    text = parts.joinToString(" · "),
                    fontSize = 11.sp,
                    color = SubtleGray,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        if (isCurrent && state.failed) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.player_error),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** 0.5 → "0.5"，1.0 → "1"，1.25 → "1.25"：去掉无意义的尾随零。 */
private fun formatSpeed(speed: Float): String {
    val rounded = (speed * 100f).toInt() / 100f
    return if (rounded % 1f == 0f) rounded.toInt().toString() else rounded.toString()
}

/** 播放器上的胶囊按钮（循环/倍速）：激活态用主色描边。 */
@Composable
private fun PlayerChip(
    icon: ImageVector?,
    label: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val view = LocalView.current
    val tint = when {
        !enabled -> SubtleGray.copy(alpha = 0.4f)
        active -> MaterialTheme.colorScheme.primary
        else -> if (glassEnabled) Color.White.copy(alpha = 0.85f) else SubtleGray
    }
    if (glassEnabled) {
        val interactionSource = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .liquidPressFeedback(interactionSource, pressedScale = 0.94f)
                .liquidGlassChip(selected = active, shape = CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    onClick = {
                        performGlassClick(view)
                        onClick()
                    }
                )
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(text = label, fontSize = 12.sp, color = tint, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
        return
    }
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .border(
                width = 1.dp,
                color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else DarkSurfaceVariant,
                shape = RoundedCornerShape(20.dp)
            )
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(text = label, fontSize = 12.sp, color = tint)
    }
}

/**
 * 波形条：已播放部分用主色，其余用灰；中点上下对称画柱。
 * 只做展示——拖动进度仍由上面的 Slider 承担，避免再写一套手势。
 */
@Composable
private fun WaveformBar(
    peaks: FloatArray,
    progress: Float,
    modifier: Modifier = Modifier
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val idleColor = SubtleGray.copy(alpha = 0.45f)
    Canvas(modifier = modifier.fillMaxWidth().height(44.dp)) {
        val count = peaks.size
        if (count == 0 || size.width <= 0f) return@Canvas
        val slot = size.width / count
        val barWidth = (slot * 0.62f).coerceAtLeast(1f)
        val mid = size.height / 2f
        val playedUntil = progress * count
        for (i in 0 until count) {
            val h = (peaks[i] * size.height * 0.92f).coerceAtLeast(1.5f)
            drawRect(
                color = if (i <= playedUntil) activeColor else idleColor,
                topLeft = Offset(i * slot + (slot - barWidth) / 2f, mid - h / 2f),
                size = Size(barWidth, h)
            )
        }
    }
}

/**
 * "加入播放列表"选择器：列出全部自定义列表（含内置收藏），也可当场新建。
 * 列表名是用户数据；内置列表按 id 显示本地化名。
 */
@Composable
private fun PlaylistPickerDialog(
    onDismiss: () -> Unit,
    onPick: (listId: String, listName: String) -> Unit
) {
    val context = LocalContext.current
    val store = remember { CustomPlaylistStore.getInstance(context) }
    val playlists by store.playlists.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val builtInLabel = stringResource(R.string.playlist_builtin_favorites)
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    var creating by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

    if (glassEnabled) {
        Dialog(onDismissRequest = onDismiss) {
            LiquidGlassDialogSurface(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = stringResource(R.string.playlist_add_to),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    if (creating) {
                        OutlinedTextField(
                            value = newName,
                            onValueChange = { newName = it },
                            label = { Text(stringResource(R.string.playlist_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            playlists.forEach { list ->
                                val name = if (list.isBuiltIn) builtInLabel else list.name
                                Text(
                                    text = stringResource(R.string.playlist_track_count, list.items.size)
                                        .let { "$name  ·  $it" },
                                    fontSize = 14.sp,
                                    color = Color.White,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onPick(list.id, name) }
                                        .padding(horizontal = 8.dp, vertical = 12.dp)
                                )
                            }
                            TextButton(onClick = { creating = true }) {
                                Text(stringResource(R.string.playlist_create))
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        if (creating) {
                            TextButton(onClick = { creating = false }) {
                                Text(stringResource(R.string.playlist_action_cancel), color = Color.White.copy(alpha = 0.72f))
                            }
                            TextButton(
                                enabled = newName.isNotBlank(),
                                onClick = {
                                    val name = newName.trim()
                                    scope.launch { onPick(store.create(name), name) }
                                }
                            ) {
                                Text(stringResource(R.string.playlist_action_save), fontWeight = FontWeight.Bold)
                            }
                        } else {
                            TextButton(onClick = onDismiss) {
                                Text(stringResource(R.string.playlist_action_cancel), color = Color.White.copy(alpha = 0.72f))
                            }
                        }
                    }
                }
            }
        }
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.playlist_add_to)) },
        text = {
            if (creating) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(stringResource(R.string.playlist_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    playlists.forEach { list ->
                        val name = if (list.isBuiltIn) builtInLabel else list.name
                        Text(
                            text = stringResource(R.string.playlist_track_count, list.items.size)
                                .let { "$name  ·  $it" },
                            fontSize = 14.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(list.id, name) }
                                .padding(vertical = 12.dp)
                        )
                    }
                    TextButton(onClick = { creating = true }) {
                        Text(stringResource(R.string.playlist_create))
                    }
                }
            }
        },
        confirmButton = {
            if (creating) {
                TextButton(
                    enabled = newName.isNotBlank(),
                    onClick = {
                        val name = newName.trim()
                        scope.launch { onPick(store.create(name), name) }
                    }
                ) {
                    Text(stringResource(R.string.playlist_action_save))
                }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.playlist_action_cancel)) }
            }
        },
        dismissButton = if (creating) {
            { TextButton(onClick = { creating = false }) { Text(stringResource(R.string.playlist_action_cancel)) } }
        } else {
            null
        }
    )
}
