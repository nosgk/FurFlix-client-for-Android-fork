package com.furflix.app.player

import com.furflix.app.data.model.Submission

/**
 * 播放队列里的一条音频作品。
 *
 * 刻意与 [Submission] 解耦：播放器只需要驱动 UI 与通知栏的最小字段集（标题/作者/
 * 封面/直链/作品号），详情页负责把 Submission 映射成它。这样迷你条与后台服务
 * 都不必依赖抓取层的完整模型。
 */
data class AudioTrack(
    val postId: String,
    val title: String,
    val artist: String,
    val coverUrl: String?,
    val url: String,
    /** 画师用户名（/user/ slug）：聚合"该画师全部音乐"要用它，展示名不能用。 */
    val artistUsername: String = ""
)

/** 音频类作品的扩展名集合（与详情页判定同源，避免两处漂移）。 */
val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "ogg", "wav", "flac", "aac", "mid", "midi")

/** FA 把音频作品标成 Music/Podcast 类，或按扩展名判定。 */
fun Submission.isAudioWork(): Boolean =
    fileExt.lowercase() in AUDIO_EXTENSIONS ||
        fileType.equals("Music", ignoreCase = true) ||
        fileType.equals("Podcast", ignoreCase = true)

/**
 * Submission → 播放条目。音频直链在 [Submission.fileUrl]；部分列表条目只带了
 * [Submission.fullImageUrl]（详情页对音频作品的兜底直链也放在这里），故按序回退。
 */
fun Submission.toAudioTrack(): AudioTrack = AudioTrack(
    postId = id,
    title = title.ifEmpty { fileName.ifEmpty { id } },
    artist = author,
    // 详情页给的 thumbnailUrl 对音频作品常是原件直链（不能当图渲染）→ 过滤掉后
    // 用"作品号 + 直链时间戳"推导缩略图地址兜底，保证任何入口都有封面
    coverUrl = audioCoverUrl(this)
        ?: com.furflix.app.data.remote.faDerivedThumbnailUrl(id, fileUrl.ifEmpty { fullImageUrl }),
    url = fileUrl.ifEmpty { fullImageUrl },
    artistUsername = authorUsername
)

/**
 * 音频作品的封面候选。
 *
 * 关键坑：列表/详情页给音频作品的 `thumbnailUrl` 有时就是**音频直链本身**
 * （与文档类同源的兜底行为，见详情页 docCoverUrl 的注释）。把它当图片交给
 * Coil 必然解码失败，表现就是"封面不显示"。故排除掉与直链相同的候选。
 */
fun audioCoverUrl(sub: Submission): String? {
    val direct = setOf(sub.fileUrl, sub.fullImageUrl).filter { it.isNotEmpty() }
    return sub.thumbnailUrl.takeIf { it.isNotEmpty() && it !in direct }
}

/**
 * 判断两条音频是否指向同一作品：优先按非空 [postId] 匹配（避免列表项未解析直链 `url == ""`
 * 与详情页已解析直链不一致导致误判），仅在双方都缺少 [postId] 时回退比较直链。
 */
internal fun isSameAudioTrack(
    firstPostId: String,
    firstUrl: String?,
    secondPostId: String,
    secondUrl: String?
): Boolean {
    if (firstPostId.isNotEmpty() && secondPostId.isNotEmpty()) {
        return firstPostId == secondPostId
    }
    val u1 = firstUrl?.takeIf { it.isNotEmpty() } ?: return false
    val u2 = secondUrl?.takeIf { it.isNotEmpty() } ?: return false
    return u1 == u2
}

/** 将已解析的详情页 [track] 元数据合并回列表条目（优先保留非空直链与更完整字段）。 */
internal fun mergeResolvedTrack(existing: PlaylistItem, track: AudioTrack): PlaylistItem =
    existing.copy(
        postId = track.postId.ifEmpty { existing.postId },
        title = track.title.ifEmpty { existing.title },
        artist = track.artist.ifEmpty { existing.artist },
        coverUrl = track.coverUrl?.takeIf { it.isNotEmpty() } ?: existing.coverUrl,
        url = track.url.ifEmpty { existing.url.orEmpty() }.takeIf { it.isNotEmpty() },
        artistUsername = track.artistUsername.ifEmpty { existing.artistUsername }
    )

/**
 * 根据目标曲目 [track] 与上下文队列 [tracks] 构造最终队列及起始索引：
 * - 按非空 `postId` 去重并保持原顺序；
 * - 命中已有条目时用详情页 [track] 覆盖补齐空直链，并返回其真实索引；
 * - 若 [track] 不在列表中（例如仅通过详情页扩展名识别为音频），将其插在队首并返回 `0`，
 *   绝不回退到列表第 0 首其它曲目。
 */
internal fun resolvePlaybackQueue(
    track: AudioTrack,
    tracks: List<AudioTrack>
): Pair<List<PlaylistItem>, Int> {
    val trackItem = PlaylistItem(
        postId = track.postId,
        title = track.title,
        artist = track.artist,
        coverUrl = track.coverUrl,
        url = track.url.takeIf { it.isNotEmpty() },
        artistUsername = track.artistUsername
    )
    if (tracks.isEmpty()) return listOf(trackItem) to 0

    val seenIds = HashSet<String>(tracks.size)
    val items = ArrayList<PlaylistItem>(tracks.size + 1)
    for (entry in tracks) {
        if (entry.postId.isNotEmpty() && !seenIds.add(entry.postId)) continue
        items.add(
            PlaylistItem(
                postId = entry.postId,
                title = entry.title,
                artist = entry.artist,
                coverUrl = entry.coverUrl,
                url = entry.url.takeIf { it.isNotEmpty() },
                artistUsername = entry.artistUsername
            )
        )
    }

    val matchIndex = items.indexOfFirst {
        isSameAudioTrack(it.postId, it.url, track.postId, track.url)
    }
    return if (matchIndex >= 0) {
        items[matchIndex] = mergeResolvedTrack(items[matchIndex], track)
        items to matchIndex
    } else {
        items.add(0, trackItem)
        items to 0
    }
}
