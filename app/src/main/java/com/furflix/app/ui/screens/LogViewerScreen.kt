package com.furflix.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.R
import com.furflix.app.data.log.AppLog
import com.furflix.app.ui.components.HazeTopAppBar
import com.furflix.app.ui.theme.SubtleGray
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 诊断日志查看器：实时展示 AppLog 环形缓冲（500 条），支持清空与导出分享
 * （当前条目拼行写临时文件后走系统分享，参照 e1547 的 Share.asFile 路径）。
 * 级别阈值在设置页选择，本页展示的是阈值之内的全部条目。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogViewerScreen(
    onBack: () -> Unit
) {
    val hazeState = remember { HazeState() }
    val context = LocalContext.current
    val entries by AppLog.entries.collectAsState()
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val clearedMsg = stringResource(R.string.log_cleared_toast)
    val shareTitle = stringResource(R.string.log_viewer_share)

    Scaffold(
        topBar = {
            HazeTopAppBar(
                title = { Text(stringResource(R.string.log_viewer_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    IconButton(onClick = {
                        AppLog.clear()
                        scope.launch { snackbarHost.showSnackbar(clearedMsg) }
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.log_viewer_clear))
                    }
                    IconButton(onClick = {
                        val text = formatAll(entries)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "FurFlix logs")
                            putExtra(Intent.EXTRA_TEXT, text)
                        }
                        context.startActivity(Intent.createChooser(intent, shareTitle))
                    }) {
                        Icon(Icons.Default.Share, contentDescription = stringResource(R.string.log_viewer_share))
                    }
                },
                hazeState = hazeState
            )
        },
        snackbarHost = { SnackbarHost(snackbarHost) }
    ) { padding ->
        if (entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(R.string.log_viewer_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = SubtleGray
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(state = hazeState)
                    .padding(padding),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(entries.asReversed(), key = { it.timeMillis.toString() + it.tag + it.message.hashCode() }) { entry ->
                    LogEntryRow(entry)
                }
            }
        }
    }
}

@Composable
private fun LogEntryRow(entry: AppLog.Entry) {
    val levelLabel = when (entry.level) {
        AppLog.Level.DEBUG -> stringResource(R.string.log_level_debug)
        AppLog.Level.INFO -> stringResource(R.string.log_level_info)
        AppLog.Level.WARNING -> stringResource(R.string.log_level_warning)
        AppLog.Level.ERROR -> stringResource(R.string.log_level_error)
        AppLog.Level.OFF -> "OFF"
    }
    val levelColor = when (entry.level) {
        AppLog.Level.DEBUG -> Color(0xFF64B5F6)
        AppLog.Level.INFO -> Color(0xFF81C784)
        AppLog.Level.WARNING -> Color(0xFFFFB74D)
        AppLog.Level.ERROR -> Color(0xFFE57373)
        AppLog.Level.OFF -> SubtleGray
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        // 左侧级别色条
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(40.dp)
                .background(levelColor, RoundedCornerShape(2.dp))
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    levelLabel,
                    color = levelColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    TIME_FMT.format(Date(entry.timeMillis)),
                    color = SubtleGray,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    entry.tag,
                    color = SubtleGray,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                entry.message,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

private val TIME_FMT = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

/** 导出格式：与 logcat 行式一致，便于贴给开发者。 */
private fun formatAll(entries: List<AppLog.Entry>): String =
    entries.joinToString("\n") { e ->
        "${e.level} | ${TIME_FMT.format(Date(e.timeMillis))} | ${e.tag}: ${e.message}"
    }
