package com.furflix.app.data.model

/**
 * 作者画廊的所属列表种类 —— 由作品详情页 minigallery 的链接决定
 * （`Main Gallery` → GALLERY、`Scraps` → SCRAPS、文件夹链接 → FOLDER）。
 */
enum class AuthorGalleryKind { GALLERY, SCRAPS, FOLDER }

/**
 * 作者画廊列表来源：详情页 minigallery 给出的「本作品所在的列表」。
 *
 * [feedKey] 同时用作进程内队列键与详情页路由的 source 值。FA 用户名不含 '~'，
 * 因此 `gallery~user` / `scraps~user` / `folder~user~id` 可安全切分。
 */
data class AuthorGallerySource(
    val kind: AuthorGalleryKind = AuthorGalleryKind.GALLERY,
    val username: String,
    val folderId: String = "",
    /** 文件夹列表的站内链接（含 slug，抓取时直接复用） */
    val folderHref: String = ""
) {
    val feedKey: String
        get() {
            val user = username.trim().trimStart('~', '!', '@').lowercase(java.util.Locale.ROOT)
            return when (kind) {
                AuthorGalleryKind.GALLERY -> "$GALLERY_PREFIX$user"
                AuthorGalleryKind.SCRAPS -> "$SCRAPS_PREFIX$user"
                AuthorGalleryKind.FOLDER -> "$FOLDER_PREFIX$user~$folderId"
            }
        }

    companion object {
        const val GALLERY_PREFIX = "gallery~"
        const val SCRAPS_PREFIX = "scraps~"
        const val FOLDER_PREFIX = "folder~"
    }
}

/**
 * 由详情页 minigallery 解析列表来源：`/scraps/...` → SCRAPS；
 * `/gallery/{user}/folder/{id}/{slug}` → FOLDER；其余回落主画廊。
 */
fun authorGallerySource(username: String, galleryHref: String): AuthorGallerySource {
    val href = galleryHref.trim()
    val user = username.trim().trimStart('~', '!', '@')
    val folderMatch = Regex("""/folder/(\d+)""").find(href)
    return when {
        href.contains("/scraps/", ignoreCase = true) ->
            AuthorGallerySource(AuthorGalleryKind.SCRAPS, user)
        folderMatch != null -> AuthorGallerySource(
            kind = AuthorGalleryKind.FOLDER,
            username = user,
            folderId = folderMatch.groupValues[1],
            folderHref = href
        )
        else -> AuthorGallerySource(AuthorGalleryKind.GALLERY, user)
    }
}

/** 路由 source（`author_<feedKey>`）→ 列表来源；缺失信息时回落主画廊。 */
fun parseAuthorGalleryFeedKey(feedKey: String): AuthorGallerySource? {
    val key = feedKey.trim()
    if (key.isEmpty()) return null
    return when {
        key.startsWith(AuthorGallerySource.SCRAPS_PREFIX) ->
            AuthorGallerySource(
                AuthorGalleryKind.SCRAPS,
                key.removePrefix(AuthorGallerySource.SCRAPS_PREFIX)
            )
        key.startsWith(AuthorGallerySource.FOLDER_PREFIX) -> {
            val rest = key.removePrefix(AuthorGallerySource.FOLDER_PREFIX)
            val user = rest.substringBefore('~')
            val folderId = rest.substringAfter('~', "")
            if (user.isEmpty()) null
            else AuthorGallerySource(
                kind = AuthorGalleryKind.FOLDER,
                username = user,
                folderId = folderId,
                folderHref = "/gallery/$user/folder/$folderId"
            )
        }
        key.startsWith(AuthorGallerySource.GALLERY_PREFIX) ->
            AuthorGallerySource(
                AuthorGalleryKind.GALLERY,
                key.removePrefix(AuthorGallerySource.GALLERY_PREFIX)
            )
        else -> AuthorGallerySource(AuthorGalleryKind.GALLERY, key)
    }
}

/**
 * 详情页「作者画廊」共享抓取态（进程内，按列表来源隔离）。
 *
 * 为什么需要它：
 *  - 详情页下方条带与从条带点进去的详情页 Pager 必须是同一份有序队列，否则后者只有
 *    单条作品，左右滑动切换"相邻上/下一件"完全失效；
 *  - 定位当前作品不再从第 1 页盲扫：用详情页 minigallery 的「N submissions」给出页码
 *    上界，用提交 id 在分页里单调递减的事实二分出目标所在页，再以「目标页 ±1」作为
 *    队列窗口——条带索引与站点真实位置一致，Pager 也天然拿到相邻作品。
 */
data class AuthorGalleryFeed(
    /** 首次加载时使用的列表来源（extend/重新定位复用） */
    val source: AuthorGallerySource? = null,
    val items: List<Submission> = emptyList(),
    /** 窗口结束后的下一页（续抓用，1 起） */
    val nextPage: Int = 1,
    val hasMore: Boolean = true,
    val loading: Boolean = false,
    /** 已成功定位到的目标作品 id；null = 尚未定位到任何目标 */
    val locatedPostId: String? = null,
    /** minigallery 报告的作品总数（页码上界；0 = 未知） */
    val knownTotal: Int = 0
)
