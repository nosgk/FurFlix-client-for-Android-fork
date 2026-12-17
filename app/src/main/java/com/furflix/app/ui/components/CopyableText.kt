package com.furflix.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import com.furflix.app.R

/**
 * Copies [text] to the system clipboard and displays a brief [toastMessage] if provided.
 */
fun copyTextToClipboard(
    context: Context,
    text: String,
    label: String = "furflix_text",
    toastMessage: String? = null
) {
    val clean = text.trim()
    if (clean.isEmpty()) return
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, clean))
    if (!toastMessage.isNullOrEmpty()) {
        Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
    }
}

/**
 * Adds long-press-to-copy (with haptic feedback and confirmation toast) while optionally
 * preserving a regular [onClick] action on clickable cards, chips, or author labels.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.copyOnLongClick(
    text: String,
    label: String = "furflix_text",
    onClick: () -> Unit = {}
): Modifier {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val copiedToast = stringResource(R.string.toast_copied)
    return this.combinedClickable(
        onClick = onClick,
        onLongClick = {
            if (text.isNotBlank()) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                copyTextToClipboard(context, text, label, copiedToast)
            }
        }
    )
}
