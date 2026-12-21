package com.furflix.app.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.furflix.app.translate.data.TranslationCategory
import com.furflix.app.translate.data.TranslationPriority
import com.furflix.app.translate.ui.TranslationEntry
import com.furflix.app.translate.ui.TranslationUiState
import com.furflix.app.translate.ui.rememberTranslationPrefs
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private val ProfileTagTranslateSemaphore = Semaphore(3)

/**
 * Displays the translated meaning beneath a tag on the User Profile screens.
 *
 * - Normalizes underscores to spaces (`red_fox` -> `red fox`) for higher translation quality
 *   and cache reuse with PostDetailScreen;
 * - Respects the user's global translation settings (`prefs.enabled`), throttles concurrent
 *   requests to 3 via [ProfileTagTranslateSemaphore], and skips texts already containing CJK;
 * - Renders nothing if translation is disabled or yields identical text, keeping layout clean.
 */
@Composable
fun ProfileTagTranslationText(
    rawTag: String,
    color: Color,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 11.sp,
    maxLines: Int = 1
) {
    val cleanQuery = remember(rawTag) {
        rawTag.trim().removePrefix("#").replace('_', ' ').trim()
    }
    if (cleanQuery.isEmpty() || containsCjk(cleanQuery)) return

    val prefs = rememberTranslationPrefs()
    val entry = remember(cleanQuery) {
        TranslationEntry(cleanQuery, TranslationCategory.TAG, singleRequest = true)
    }
    DisposableEffect(entry) {
        onDispose { entry.cancel() }
    }

    LaunchedEffect(entry, prefs.enabled) {
        if (!prefs.enabled) {
            entry.cancelAutoIfRunning()
            return@LaunchedEffect
        }
        val st = entry.state.value
        if (st is TranslationUiState.Idle && !st.autoAttempted) {
            delay(120L)
            ProfileTagTranslateSemaphore.withPermit {
                val latest = entry.state.value
                if (latest is TranslationUiState.Idle && !latest.autoAttempted) {
                    entry.translateAndWait(
                        auto = true,
                        priority = TranslationPriority.VIEWPORT_ITEM
                    )
                }
            }
        }
    }

    val uiState by entry.state.collectAsStateWithLifecycle()
    val translated = (uiState as? TranslationUiState.Success)?.translated?.trim()
    if (!translated.isNullOrEmpty() && !translated.equals(cleanQuery, ignoreCase = true)) {
        Text(
            text = translated,
            fontSize = fontSize,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier
        )
    }
}

private fun containsCjk(text: String): Boolean = text.any { ch ->
    val code = ch.code
    (code in 0x4E00..0x9FFF) || (code in 0x3400..0x4DBF) || (code in 0x3040..0x30FF)
}
