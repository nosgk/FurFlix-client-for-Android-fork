package com.furay.app.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.net.Uri
import android.text.Spannable
import android.text.TextUtils
import android.text.method.ArrowKeyMovementMethod
import android.text.style.ClickableSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toColorInt
import androidx.core.text.HtmlCompat
import com.furay.app.data.remote.FaLink
import com.furay.app.data.remote.parseFaLink
import com.furay.app.ui.theme.LinkColor
import coil3.asDrawable
import coil3.request.allowHardware
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min

/**
 * HTML 渲染（原文与译文共用；URLSpan 重写为站内导航）。
 * 链接统一经 [parseFaLink] 判定：FA 的作品/用户（含 gallery/favorites/scraps/
 * journals 等子页）链接走站内路由，其余（外部站、FA 搜索页、媒体直链）走系统
 * 浏览器。此前只认 "/user/"、"/view/" 两个子串且不校验 host——/gallery/ 等
 * 链接全被丢给浏览器，表现为"应用内打不开 FA 链接"。
 *
 * 内联图片（FA 简介/描述里的 iconusername 头像，`<a><img></a>`）经
 * Html.ImageGetter 渲染：仅放行 a.furaffinity.net 域，异步经 Coil 加载
 * （内存/磁盘缓存友好，动图头像保留动画），加载完成整段 spannable 重建。
 * 详情页描述与用户页简介共用此组件。
 */
@Composable
fun HtmlTextView(
    html: String,
    modifier: Modifier = Modifier,
    onAuthorClick: (String) -> Unit = {},
    onNavigateToPost: (String) -> Unit = {},
    maxLines: Int = Int.MAX_VALUE,
    selectable: Boolean = true
) {
    val appContext = LocalContext.current.applicationContext
    val textColor = "#E0E0E0".toColorInt()
    val linkColor = LinkColor.toArgb()

    // 点击回调经 rememberUpdatedState 固定最新值（spannable 在 remember 中构建，
    // ClickableSpan 必须点击时读最新回调而不是构建期快照）
    val currentOnAuthor by rememberUpdatedState(onAuthorClick)
    val currentOnPost by rememberUpdatedState(onNavigateToPost)

    // 内联头像按 html 分代缓存，内容切换或离开组合即释放旧 Drawable，避免长会话累积泄漏
    val inlineImages = remember(html) { HashMap<String, Drawable?>() }
    var imageEpoch by remember(html) { mutableIntStateOf(0) }

    LaunchedEffect(html) {
        if (!html.contains("<img")) return@LaunchedEffect
        val sources = runCatching {
            org.jsoup.Jsoup.parseBodyFragment(html).select("img[src]").map { it.attr("src") }
        }.getOrDefault(emptyList())
        for (src in sources) {
            val url = normalizeInlineImageUrl(src) ?: continue
            if (inlineImages.containsKey(url)) continue
            inlineImages[url] = null
            launch {
                val drawable = loadInlineAvatarDrawable(appContext, url)
                inlineImages[url] = drawable
                imageEpoch++
            }
        }
    }

    val rendered = remember(html, imageEpoch) {
        val imageGetter = android.text.Html.ImageGetter { source ->
            normalizeInlineImageUrl(source)?.let { inlineImages[it] }
        }
        val builder = android.text.SpannableStringBuilder(
            HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_COMPACT, imageGetter, null)
        )
        val spans = builder.getSpans(0, builder.length, android.text.style.URLSpan::class.java)
        for (span in spans) {
            val start = builder.getSpanStart(span)
            val end = builder.getSpanEnd(span)
            val flags = builder.getSpanFlags(span)
            val url = span.url
            builder.removeSpan(span)
            builder.setSpan(object : android.text.style.ClickableSpan() {
                override fun onClick(widget: android.view.View) {
                    when (val link = parseFaLink(url)) {
                        is FaLink.Submission -> if (link.id.isNotEmpty()) currentOnPost(link.id)
                        is FaLink.User -> if (link.username.isNotEmpty()) currentOnAuthor(link.username)
                        // 站内搜索深链需完整筛选状态与 tab 切换，描述内罕见，
                        // 交系统浏览器；非 FA 链接同样外开
                        else -> openExternal(widget.context, url)
                    }
                }
            }, start, end, flags)
        }
        builder
    }

    AndroidView(
        modifier = modifier.fillMaxWidth(),
        factory = { ctx ->
            FullWidthHtmlTextView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setTextColor(textColor)
                setLinkTextColor(linkColor)
                textSize = 15f
                if (selectable) {
                    setTextIsSelectable(true)
                    movementMethod = LinkAndSelectMovementMethod()
                } else {
                    movementMethod = android.text.method.LinkMovementMethod.getInstance()
                }
            }
        },
        update = { textView ->
            if (textView.maxLines != maxLines) {
                textView.maxLines = maxLines
                textView.ellipsize =
                    if (maxLines == Int.MAX_VALUE) null else TextUtils.TruncateAt.END
            }
            if (textView.tag !== rendered) {
                textView.tag = rendered
                textView.text = rendered
                textView.requestLayout()
            }
        },
        onRelease = { textView ->
            textView.text = null
            textView.tag = null
            textView.movementMethod = null
        }
    )
}

/**
 * 占满父容器宽度的 TextView：防止在 Compose `AnimatedContent` / `animateContentSize` /
 * `HorizontalPager` 过渡帧中以 `AT_MOST` 极窄宽度缓存单字竖排布局（偶发每行只显示一个字符）。
 */
private class FullWidthHtmlTextView(context: Context) : androidx.appcompat.widget.AppCompatTextView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = View.MeasureSpec.getMode(widthMeasureSpec)
        val size = View.MeasureSpec.getSize(widthMeasureSpec)
        val effectiveWidthSpec = if (mode == View.MeasureSpec.AT_MOST && size > 0) {
            View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
        } else {
            widthMeasureSpec
        }
        super.onMeasure(effectiveWidthSpec, heightMeasureSpec)
    }
}

/**
 * Combines native Android text selection (long-press / drag handles / copy toolbar)
 * with single-tap activation of [ClickableSpan] links.
 */
private class LinkAndSelectMovementMethod : ArrowKeyMovementMethod() {
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L

    override fun onTouchEvent(
        widget: TextView,
        buffer: Spannable,
        event: MotionEvent
    ): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                downTime = event.eventTime
            }
            MotionEvent.ACTION_UP -> {
                val slop = ViewConfiguration.get(widget.context).scaledTouchSlop
                val dx = abs(event.x - downX)
                val dy = abs(event.y - downY)
                val duration = event.eventTime - downTime
                if (!widget.hasSelection() && dx <= slop && dy <= slop && duration < 500L) {
                    val x = (event.x - widget.totalPaddingLeft + widget.scrollX).toInt()
                    val y = (event.y - widget.totalPaddingTop + widget.scrollY).toInt()
                    val layout = widget.layout
                    if (layout != null && y >= 0 && y <= layout.height) {
                        val line = layout.getLineForVertical(y)
                        val off = layout.getOffsetForHorizontal(line, x.toFloat())
                        val links = buffer.getSpans(off, off, ClickableSpan::class.java)
                        if (links.isNotEmpty()) {
                            links[0].onClick(widget)
                            return true
                        }
                    }
                }
            }
        }
        return super.onTouchEvent(widget, buffer, event)
    }
}

/** 内联图片 URL 归一化：仅放行 FA 头像 CDN（a.furaffinity.net），协议相对补 https。 */
private fun normalizeInlineImageUrl(source: String): String? {
    val s = source.trim()
    val url = when {
        s.startsWith("//") -> "https:$s"
        s.startsWith("http://") -> "https://${s.removePrefix("http://")}"
        s.startsWith("https://") -> s
        else -> return null
    }
    return if (url.contains("//a.furaffinity.net/")) url else null
}

/**
 * 异步取头像 Drawable：走全局 Coil（命中内存/磁盘缓存零流量），按 ~28dp 等比
 * 定界（span 内嵌无法自适应 intrinsic），失败返回 null（静默跳过该图）。
 */
private suspend fun loadInlineAvatarDrawable(context: Context, url: String): Drawable? =
    runCatching {
        val appCtx = context.applicationContext
        val request = coil3.request.ImageRequest.Builder(appCtx)
            .data(url)
            .size(128)
            .allowHardware(false)
            .build()
        val image = (ImageLoaderFactory.getInstance(appCtx).execute(request)
            as? coil3.request.SuccessResult)?.image
            ?: return@runCatching null
        val drawable = image.asDrawable(appCtx.resources)
        val density = appCtx.resources.displayMetrics.density
        val target = (28f * density).toInt().coerceAtLeast(24)
        val w = drawable.intrinsicWidth
        val h = drawable.intrinsicHeight
        if (w > 0 && h > 0) {
            val scale = min(target.toFloat() / w, target.toFloat() / h)
            drawable.setBounds(
                0, 0,
                (w * scale).toInt().coerceAtLeast(1),
                (h * scale).toInt().coerceAtLeast(1)
            )
        } else {
            drawable.setBounds(0, 0, target, target)
        }
        drawable
    }.getOrNull()

private fun openExternal(context: android.content.Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        // 无浏览器可接手：静默忽略，比崩溃好
    }
}
