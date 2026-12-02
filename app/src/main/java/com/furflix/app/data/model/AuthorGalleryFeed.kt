package com.furflix.app.data.model

/**
 * 详情页「作者画廊」共享抓取态（进程内，按用户名隔离）。
 *
 * 为什么需要它：
 *  - 详情页下方条带与从条带点进去的详情页 Pager 必须是同一份有序队列，否则后者只有
 *    单条作品，左右滑动切换"相邻上/下一件"完全失效；
 *  - 条带的"定位当前作品"要求按作者画廊真实分页顺序加载到当前作品所在页；只抓第 1 页
 *    再把 seed 作品拼到末尾，会让当前作品出现在错误的条带位置（甚至根本不在第 1 页）。
 */
data class AuthorGalleryFeed(
    val items: List<Submission> = emptyList(),
    /** 下一次要抓的页码（1 起） */
    val nextPage: Int = 1,
    val hasMore: Boolean = true,
    val loading: Boolean = false,
    /** 已成功定位到的目标作品 id；null = 尚未定位到任何目标 */
    val locatedPostId: String? = null
)

/** 作者画廊 feed 的归一化键：FA 用户名大小写与前导符号不敏感。 */
fun authorGalleryFeedKey(username: String): String =
    username.trim().trimStart('~', '!', '@').lowercase(java.util.Locale.ROOT)
