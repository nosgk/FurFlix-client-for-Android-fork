package com.furflix.app.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.furflix.app.R
import com.furflix.app.data.download.DownloadFilenameTemplate
import com.furflix.app.data.download.FilenameToken
import com.furflix.app.ui.glass.LiquidGlassDialogSurface
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import androidx.compose.ui.graphics.Color

private data class TemplateTokenUi(
    val insertText: String,
    @StringRes val hintRes: Int
)

private val TEMPLATE_TOKEN_ITEMS = listOf(
    TemplateTokenUi(FilenameToken.TITLE.token, R.string.token_hint_title),
    TemplateTokenUi(FilenameToken.ID.token, R.string.token_hint_id),
    TemplateTokenUi(FilenameToken.AUTHOR.token, R.string.token_hint_author),
    TemplateTokenUi(FilenameToken.USERNAME.token, R.string.token_hint_username),
    TemplateTokenUi(FilenameToken.DATE.token, R.string.token_hint_date),
    TemplateTokenUi(FilenameToken.RATING.token, R.string.token_hint_rating),
    TemplateTokenUi(FilenameToken.CATEGORY.token, R.string.token_hint_category),
    TemplateTokenUi(FilenameToken.TYPE.token, R.string.token_hint_type),
    TemplateTokenUi("/", R.string.token_hint_slash)
)

private val TEMPLATE_PRESET_LABELS = listOf(
    R.string.template_preset_default to DownloadFilenameTemplate.PRESETS[0],
    R.string.template_preset_author to DownloadFilenameTemplate.PRESETS[1],
    R.string.template_preset_author_date to DownloadFilenameTemplate.PRESETS[2],
    R.string.template_preset_type_author to DownloadFilenameTemplate.PRESETS[3]
)

/**
 * 简洁直观的自定义下载文件名命名模板弹窗：
 * - 顶部输入框支持光标处插入键值；
 * - 实时路径预览（一目了然看到 `/` 分文件夹与自动扩展名效果）；
 * - 带专属中文/英文提示的可点击键值按钮网格，零复杂嵌套开关；
 * - 底部提供 4 个一键常用预设与恢复默认。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadFilenameTemplateDialog(
    initialTemplate: String,
    baseFolder: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val startValue = initialTemplate.trim().ifEmpty { DownloadFilenameTemplate.DEFAULT_TEMPLATE }
    var fieldValue by remember(startValue) {
        mutableStateOf(TextFieldValue(text = startValue, selection = TextRange(startValue.length)))
    }

    fun insertAtCursor(token: String) {
        val text = fieldValue.text
        val start = fieldValue.selection.start.coerceIn(0, text.length)
        val end = fieldValue.selection.end.coerceIn(0, text.length)
        val min = minOf(start, end)
        val max = maxOf(start, end)
        val updated = text.substring(0, min) + token + text.substring(max)
        val newCursor = min + token.length
        fieldValue = TextFieldValue(text = updated, selection = TextRange(newCursor))
    }

    val previewPath = remember(fieldValue.text, baseFolder) {
        DownloadFilenameTemplate.samplePreview(
            template = fieldValue.text,
            baseFolder = baseFolder.ifEmpty { "Pictures/FurFlix" }
        )
    }

    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val dialogContent: @Composable () -> Unit = {
            Column(modifier = Modifier.padding(20.dp)) {
                // 标题区
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                RoundedCornerShape(14.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.DriveFileRenameOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_download_template_dialog_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.settings_download_template_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 模板输入框
                    OutlinedTextField(
                        value = fieldValue,
                        onValueChange = { fieldValue = it },
                        label = { Text(stringResource(R.string.settings_download_template_input_label)) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        trailingIcon = {
                            if (fieldValue.text.isNotEmpty()) {
                                IconButton(
                                    onClick = { fieldValue = TextFieldValue("", TextRange(0)) }
                                ) {
                                    Icon(
                                        Icons.Default.Clear,
                                        contentDescription = stringResource(R.string.cd_clear_search),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    // 实时保存路径预览
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.FolderOpen,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.settings_download_template_preview),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = previewPath,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // 可点击插入键值按钮（每项均带专属含义提示）
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.settings_download_template_tokens_title),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        TEMPLATE_TOKEN_ITEMS.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { item ->
                                    Surface(
                                        onClick = { insertAtCursor(item.insertText) },
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                        border = BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                        ),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                        ) {
                                            Text(
                                                text = item.insertText,
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontFamily = FontFamily.Monospace
                                                ),
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1
                                            )
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = stringResource(item.hintRes),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    // 快捷预设
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.settings_download_template_presets_title),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            TEMPLATE_PRESET_LABELS.forEach { (labelRes, presetValue) ->
                                val selected = fieldValue.text.trim() == presetValue
                                Surface(
                                    onClick = {
                                        fieldValue = TextFieldValue(
                                            text = presetValue,
                                            selection = TextRange(presetValue.length)
                                        )
                                    },
                                    shape = RoundedCornerShape(20.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                                        }
                                    )
                                ) {
                                    Text(
                                        text = stringResource(labelRes),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            val def = DownloadFilenameTemplate.DEFAULT_TEMPLATE
                            fieldValue = TextFieldValue(def, TextRange(def.length))
                        }
                    ) {
                        Text(stringResource(R.string.settings_download_template_reset))
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) {
                        Text(
                            stringResource(R.string.action_cancel),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Button(
                        onClick = {
                            val toSave = fieldValue.text.trim()
                                .ifEmpty { DownloadFilenameTemplate.DEFAULT_TEMPLATE }
                            onSave(toSave)
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        }
        if (glassEnabled) {
            LiquidGlassDialogSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .heightIn(max = 680.dp)
            ) {
                dialogContent()
            }
        } else {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .heightIn(max = 680.dp)
            ) {
                dialogContent()
            }
        }
    }
}
