package com.furflix.app.data.local

import com.furflix.app.data.remote.ScrapeThrottle
import com.furflix.app.data.remote.withScrapePriority
import com.furflix.app.data.repository.FurRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * 关注/粉丝用户卡片的背景图仓库，“我的-关注列表”与用户页关注/粉丝 tab 共用：
 * 同一用户在任何入口预热过，另一处直接命中。串行限速 + 按用户去重，键统一小写
 * （FA 用户名大小写不敏感，两处列表的原始大小写可能不同）。
 *
 * 背景来源跟随设置（资料页横幅 / 最新作品缩略图）：来源切换即作废整份缓存，
 * 重新可见时按新来源重建。只影响列表卡片——用户主页顶部的横幅不经此处。
 */
class UserBannerStore private constructor(private val repository: FurRepository) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val attempted = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var activeBatchJob: Job? = null

    @Volatile
    private var currentSource: String = FurRepository.WATCHLIST_BANNER_SOURCE_BANNER

    private val _banners = MutableStateFlow<Map<String, String>>(emptyMap())
    val banners: StateFlow<Map<String, String>> = _banners.asStateFlow()

    init {
        scope.launch {
            repository.watchlistBannerSourceFlow.collect { source ->
                if (source != currentSource) {
                    activeBatchJob?.cancel()
                    mutex.withLock {
                        currentSource = source
                        attempted.clear()
                        _banners.value = emptyMap()
                    }
                }
            }
        }
    }

    /** 离开关注/粉丝页或快速滑动时取消未发出的横幅预热排队。 */
    fun cancelPending() {
        activeBatchJob?.cancel()
        activeBatchJob = null
    }

    /** 可见用户卡片的背景预热：上限 16、串行限速、新批次自动覆盖旧批次，取消回滚未完成项。 */
    fun prefetch(usernames: List<String>) {
        val batch = usernames.asSequence()
            .filter { it.isNotBlank() && it.lowercase() !in attempted }
            .distinctBy { it.lowercase() }
            .take(MAX_BATCH)
            .toList()
        if (batch.isEmpty()) return
        activeBatchJob?.cancel()
        activeBatchJob = scope.launch {
            mutex.withLock {
                for (name in batch) {
                    val key = name.lowercase()
                    if (key in attempted) continue
                    com.furflix.app.data.lifecycle.AppLifecycleTracker.suspendUntilForeground()
                    try {
                        val url = resolveBannerUrl(name)
                        attempted.add(key)
                        if (url.isNotEmpty()) {
                            _banners.update { it + (key to url) }
                        }
                    } catch (e: CancellationException) {
                        // 取消时未完成项不标 attempted，滑回来仍可继续拉
                        throw e
                    } catch (_: Exception) {
                        // 单用户横幅获取失败不影响整批
                        attempted.add(key)
                    }
                    delay(200)
                }
            }
        }
    }

    private suspend fun resolveBannerUrl(name: String): String =
        withScrapePriority(ScrapeThrottle.Priority.BACKGROUND) {
        if (currentSource == FurRepository.WATCHLIST_BANNER_SOURCE_LATEST) {
            // 最新作品缩略图；画廊被过滤为空（无作品/屏蔽词）时回落资料页横幅
            val thumb = try {
                repository.getUserGallery(name, 1).firstOrNull()?.thumbnailUrl ?: ""
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 最新作品获取失败时回落资料页横幅
                ""
            }
            if (thumb.isNotEmpty()) thumb
            else try {
                repository.getUserProfile(name).bannerUrl
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 资料页横幅读取失败，返回空串交由 UI 渐变兜底
                ""
            }
        } else {
            try {
                repository.getUserProfile(name).bannerUrl
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 资料页横幅读取失败，返回空串交由 UI 渐变兜底
                ""
            }
        }
    }

    companion object {
        private const val MAX_BATCH = 16

        @Volatile
        private var INSTANCE: UserBannerStore? = null

        fun getInstance(repository: FurRepository): UserBannerStore =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: UserBannerStore(repository).also { INSTANCE = it }
            }
    }
}
