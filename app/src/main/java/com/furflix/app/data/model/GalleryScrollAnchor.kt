package com.furflix.app.data.model

/**
 * 画廊时间线浏览位置锚点：同时记录条目 ID（[anchorId]）、列表下标（[index]）与
 * 首个可见条目的像素偏移（[offsetPx]）。向后兼容旧版仅存整数下标（如 `"24"`）。
 */
data class GalleryScrollAnchor(
    val index: Int,
    val offsetPx: Int = 0,
    val anchorId: String? = null
) {
    fun encode(): String {
        val safeIdx = index.coerceAtLeast(0)
        val safeOffset = offsetPx.coerceAtLeast(0)
        val cleanId = anchorId?.takeIf { it.isNotBlank() }?.replace(":", "") ?: ""
        return "$safeIdx:$safeOffset:$cleanId"
    }

    companion object {
        fun decode(raw: String?): GalleryScrollAnchor? {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty()) return null
            if (!s.contains(':')) {
                val idx = s.toIntOrNull() ?: return null
                return GalleryScrollAnchor(index = idx.coerceAtLeast(0))
            }
            val parts = s.split(':', limit = 3)
            val idx = parts.getOrNull(0)?.toIntOrNull()?.coerceAtLeast(0) ?: return null
            val offset = parts.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val id = parts.getOrNull(2)?.takeIf { it.isNotBlank() }
            return GalleryScrollAnchor(index = idx, offsetPx = offset, anchorId = id)
        }

        /**
         * 结合当前列表条目 ID 与头部偏移 [indexOffset] 计算还原目标 `(index, offsetPx)`：
         * 优先按 [anchorId] 精确定位（新作品插入顶部时仍锚回离开前看的那件），
         * 找不到则回落下标记数并钳制到有效范围。
         */
        fun resolveTarget(
            anchor: GalleryScrollAnchor,
            submissionIds: List<String>,
            indexOffset: Int,
            totalCount: Int
        ): Pair<Int, Int>? {
            if (totalCount <= 0) return null
            val maxIdx = (totalCount - 1).coerceAtLeast(0)
            val idMatchIdx = anchor.anchorId?.let { id ->
                val pos = submissionIds.indexOf(id)
                if (pos >= 0) (pos + indexOffset).coerceIn(0, maxIdx) else null
            }
            if (idMatchIdx != null) {
                return idMatchIdx to if (idMatchIdx == anchor.index) anchor.offsetPx.coerceAtLeast(0) else 0
            }
            val clampedIdx = anchor.index.coerceIn(0, maxIdx)
            val keepOffset = if (clampedIdx == anchor.index) anchor.offsetPx.coerceAtLeast(0) else 0
            return clampedIdx to keepOffset
        }
    }
}
