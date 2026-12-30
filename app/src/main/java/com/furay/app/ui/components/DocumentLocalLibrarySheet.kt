package com.furay.app.ui.components

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furay.app.R
import com.furay.app.data.local.LinkedLocalFolder
import com.furay.app.data.local.LocalBookItem
import com.furay.app.data.local.LocalLibrarySnapshot
import kotlin.math.roundToInt

/**
 * In-reader Apple Books-themed Local Bookshelf modal sheet:
 * lets users import local files, link/refresh/unlink local folders, and open any local document
 * directly without leaving the Document Reader.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DocumentLocalLibrarySheet(
    snapshot: LocalLibrarySnapshot,
    loading: Boolean,
    activeBookKey: String,
    theme: AppleBooksTheme,
    onImportLocalFiles: () -> Unit,
    onLinkLocalFolder: () -> Unit,
    onRefresh: () -> Unit,
    onOpenBook: (LocalBookItem) -> Unit,
    onDeleteImportedBook: (LocalBookItem) -> Unit,
    onUnlinkFolder: (LinkedLocalFolder) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val expandedFolders = remember(snapshot.linkedFolders) {
        mutableStateMapOf<String, Boolean>().apply {
            snapshot.linkedFolders.forEach { putIfAbsent(it.treeUri, true) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = theme.sheetBg,
        contentColor = theme.text,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.doc_local_library_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = theme.text
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onRefresh,
                        enabled = !loading,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.doc_local_refresh),
                            tint = theme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.cd_close),
                            tint = theme.secondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            // Primary Import Local File & Link Local Folder actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = onImportLocalFiles,
                    shape = RoundedCornerShape(14.dp),
                    color = theme.accent.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.45f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 11.dp)
                    ) {
                        Icon(
                            Icons.Default.UploadFile,
                            contentDescription = null,
                            tint = theme.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.doc_import_local_file),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = theme.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    onClick = onLinkLocalFolder,
                    shape = RoundedCornerShape(14.dp),
                    color = theme.surface,
                    border = BorderStroke(0.75.dp, theme.divider),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 11.dp)
                    ) {
                        Icon(
                            Icons.Default.CreateNewFolder,
                            contentDescription = null,
                            tint = theme.text,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.doc_link_local_folder),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = theme.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (loading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = theme.accent, modifier = Modifier.size(28.dp))
                }
            } else if (snapshot.importedBooks.isEmpty() && snapshot.linkedFolders.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = theme.surface,
                    border = BorderStroke(0.75.dp, theme.divider),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp)
                    ) {
                        Icon(
                            Icons.Default.Folder,
                            contentDescription = null,
                            tint = theme.secondary.copy(alpha = 0.5f),
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.doc_local_empty_title),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = theme.text
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.doc_local_empty_desc),
                            fontSize = 12.sp,
                            color = theme.secondary
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (snapshot.importedBooks.isNotEmpty()) {
                        item(key = "header_imported") {
                            Text(
                                text = stringResource(
                                    R.string.doc_local_imported_section,
                                    snapshot.importedBooks.size
                                ),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = theme.secondary,
                                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                            )
                        }
                        items(snapshot.importedBooks, key = { "imp_${it.id}" }) { book ->
                            LocalReaderBookRow(
                                book = book,
                                isActive = book.progressUrlKey == activeBookKey,
                                theme = theme,
                                sizeText = Formatter.formatShortFileSize(context, book.sizeBytes),
                                onClick = { onOpenBook(book) },
                                onDelete = { onDeleteImportedBook(book) }
                            )
                        }
                    }

                    snapshot.linkedFolders.forEach { folder ->
                        val docs = snapshot.folderBooks[folder.treeUri].orEmpty()
                        val expanded = expandedFolders[folder.treeUri] != false
                        item(key = "folder_${folder.treeUri}") {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = theme.surface,
                                border = BorderStroke(0.75.dp, theme.divider),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp)
                                    .clickable { expandedFolders[folder.treeUri] = !expanded }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = if (folder.accessible) theme.accent else Color(0xFFFF6B6B),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = folder.displayName,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = theme.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (folder.accessible) {
                                                stringResource(R.string.doc_local_folder_count, docs.size)
                                            } else {
                                                stringResource(R.string.doc_local_folder_inaccessible)
                                            },
                                            fontSize = 11.sp,
                                            color = if (folder.accessible) theme.secondary else Color(0xFFFF6B6B)
                                        )
                                    }
                                    IconButton(
                                        onClick = { onUnlinkFolder(folder) },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.LinkOff,
                                            contentDescription = stringResource(R.string.doc_unlink_local_folder),
                                            tint = theme.secondary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Icon(
                                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                        tint = theme.secondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        if (expanded) {
                            if (docs.isEmpty()) {
                                item(key = "folder_empty_${folder.treeUri}") {
                                    Text(
                                        text = stringResource(R.string.doc_local_folder_no_docs),
                                        fontSize = 12.sp,
                                        color = theme.secondary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                    )
                                }
                            } else {
                                items(docs, key = { "fld_${it.id}" }) { book ->
                                    LocalReaderBookRow(
                                        book = book,
                                        isActive = book.progressUrlKey == activeBookKey,
                                        theme = theme,
                                        sizeText = Formatter.formatShortFileSize(context, book.sizeBytes),
                                        onClick = { onOpenBook(book) },
                                        onDelete = null
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalReaderBookRow(
    book: LocalBookItem,
    isActive: Boolean,
    theme: AppleBooksTheme,
    sizeText: String,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (isActive) theme.accent.copy(alpha = 0.14f) else theme.surface,
        border = BorderStroke(
            width = if (isActive) 1.25.dp else 0.75.dp,
            color = if (isActive) theme.accent else theme.divider
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(width = 36.dp, height = 44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (book.isPdf) Color(0xFF442228) else theme.accent.copy(alpha = 0.15f))
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = if (book.isPdf) Icons.Default.PictureAsPdf else Icons.Default.Description,
                        contentDescription = null,
                        tint = if (book.isPdf) Color(0xFFFF6B6B) else theme.accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = book.ext.uppercase().take(4),
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (book.isPdf) Color(0xFFFF9A9A) else theme.accent
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = book.title,
                    fontSize = 13.sp,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isActive) theme.accent else theme.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = buildList {
                    if (book.relativePath.isNotBlank()) add(book.relativePath)
                    add(book.ext.uppercase())
                    if (book.sizeBytes > 0L) add(sizeText)
                }.joinToString(" · ")
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = theme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.totalPages > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LinearProgressIndicator(
                            progress = { book.progressFraction },
                            color = theme.accent,
                            trackColor = theme.divider,
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(CircleShape)
                        )
                        Text(
                            text = "${(book.progressFraction * 100f).roundToInt()}%",
                            fontSize = 10.sp,
                            color = theme.accent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = theme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
