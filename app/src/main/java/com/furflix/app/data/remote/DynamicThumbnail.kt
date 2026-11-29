package com.furflix.app.data.remote

/**
 * Rewrites a FA thumbnail URL to the requested CDN tier. FA embeds the tier
 * in the thumbnail path as {sid}@NNN-{timestamp}.{ext}; tiers are pixel sizes
 * and [TIERS] lists everything the CDN serves.
 *
 * Selection:
 *  - TIER_AUTO (0): smallest tier covering the display box in physical pixels.
 *  - any tier from [TIERS]: forced, regardless of the display box.
 *  - anything else: falls back to auto.
 *
 * URLs whose path doesn't match the tier pattern (avatars, unusual formats)
 * come back untouched, so callers can use the negotiator unconditionally.
 */
class DynamicThumbnail(private val thumbnailUrl: String) {

    fun bestThumbnailUrl(displayWidthPx: Float, displayHeightPx: Float, tier: Int = TIER_AUTO): String {
        val longestSide = maxOf(displayWidthPx, displayHeightPx)
        val target = if (TIERS.contains(tier)) tier else smallestTierCovering(longestSide)
        return thumbnailUrl.replace(SIZE_REGEX) { "${it.groupValues[1]}${target}${it.groupValues[3]}" }
    }

    private fun smallestTierCovering(side: Float): Int =
        SIZES.firstOrNull { it >= side } ?: SIZES.last()

    companion object {
        /** 0 = 自动：按显示尺寸选最小够用档 */
        const val TIER_AUTO = 0

        /** 内部请求头：传递作品 HTML 原始缩略图 URL，供 CDN 降档兜底使用（出网前由拦截器剥离） */
        const val NATIVE_THUMB_HEADER = "X-FurFlix-Native-Thumb"

        /** FA CDN 实际提供的全部档位（像素；320 非标准档易触发 CDN 回源 502，已对齐现网实测），设置里全部开放直选 */
        val TIERS = listOf(200, 300, 400, 600)

        private val SIZES = intArrayOf(200, 300, 400, 600)
        private val FALLBACK_TIERS = intArrayOf(200, 300, 400, 600)
        private val SIZE_REGEX = Regex("(.+@)(\\d+)(-.+)")

        /**
         * 生成同一作品的 FA 缩略图多档回落 URL 列表（去重且保留优先级）：
         * 1. 当前请求档位（剥离 `#...` 重试片段）
         * 2. HTML 原生抓取档位（通常最先被浏览/预热过）
         * 3. @200（实测 Cloudflare 边缘命中率最高）-> @300 -> @400 -> @600
         */
        fun fallbackUrls(requestedUrl: String, nativeUrl: String? = null): List<String> {
            val cleanRequested = requestedUrl.substringBefore('#').trim()
            if (cleanRequested.isEmpty()) return emptyList()
            val cleanNative = nativeUrl?.substringBefore('#')?.trim()?.takeIf { it.isNotEmpty() }

            val ordered = LinkedHashSet<String>(6)
            ordered.add(cleanRequested)
            if (cleanNative != null && cleanNative != cleanRequested) {
                ordered.add(cleanNative)
            }

            val baseForRewrite = when {
                SIZE_REGEX.containsMatchIn(cleanRequested) -> cleanRequested
                cleanNative != null && SIZE_REGEX.containsMatchIn(cleanNative) -> cleanNative
                else -> null
            } ?: return ordered.toList()

            for (tier in FALLBACK_TIERS) {
                val candidate = SIZE_REGEX.replaceFirst(baseForRewrite) { m ->
                    "${m.groupValues[1]}$tier${m.groupValues[3]}"
                }
                ordered.add(candidate)
            }
            return ordered.toList()
        }
    }
}
