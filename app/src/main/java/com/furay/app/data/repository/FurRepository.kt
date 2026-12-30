package com.furay.app.data.repository

import android.content.Context
import android.annotation.SuppressLint
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.furay.app.data.model.Submission
import com.furay.app.data.remote.DynamicThumbnail
import com.furay.app.data.remote.FurAffinityScraper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import com.furay.app.data.local.TagsDatabase

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "furay_prefs")

@SuppressLint("StaticFieldLeak")
class FurRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }
    private val userNotesSerializer = MapSerializer(String.serializer(), String.serializer())
    private val prefsSyncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val singleFlightScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightRequests = SingleFlight(singleFlightScope)

    private val _viewModeState = MutableStateFlow(com.furay.app.data.model.GalleryViewMode.GRID)
    /** 热流版画廊视图模式：冷启动预热后首帧即准确值，避免详情页返回时首帧落回默认 GRID 重建状态 */
    val viewModeState: StateFlow<com.furay.app.data.model.GalleryViewMode> = _viewModeState.asStateFlow()

    private val _downloadsViewModeState = MutableStateFlow(com.furay.app.data.model.GalleryViewMode.GRID)
    val downloadsViewModeState: StateFlow<com.furay.app.data.model.GalleryViewMode> = _downloadsViewModeState.asStateFlow()

    private val _searchViewModeState = MutableStateFlow(com.furay.app.data.model.SearchResultView.MASONRY)
    val searchViewModeState: StateFlow<com.furay.app.data.model.SearchResultView> = _searchViewModeState.asStateFlow()

    private val _galleryStyleConfigState = MutableStateFlow(com.furay.app.data.model.GalleryStyleConfig())
    val galleryStyleConfigState: StateFlow<com.furay.app.data.model.GalleryStyleConfig> = _galleryStyleConfigState.asStateFlow()

    private val _gridColumnsState = MutableStateFlow(2)
    val gridColumnsState: StateFlow<Int> = _gridColumnsState.asStateFlow()

    private val _cardTitlesState = MutableStateFlow(true)
    val cardTitlesState: StateFlow<Boolean> = _cardTitlesState.asStateFlow()

    private val _hideBottomBarLabelsState = MutableStateFlow(false)
    val hideBottomBarLabelsState: StateFlow<Boolean> = _hideBottomBarLabelsState.asStateFlow()

    private val _autoAppendNextPageState = MutableStateFlow(false)
    val autoAppendNextPageState: StateFlow<Boolean> = _autoAppendNextPageState.asStateFlow()

    private val _rememberTimelinePositionState = MutableStateFlow(true)
    val rememberTimelinePositionState: StateFlow<Boolean> = _rememberTimelinePositionState.asStateFlow()

    private val _scrollPositionsState = MutableStateFlow<Map<String, String>>(emptyMap())
    val scrollPositionsState: StateFlow<Map<String, String>> = _scrollPositionsState.asStateFlow()

    private val _scrollPositionsLoaded = MutableStateFlow(false)
    val scrollPositionsLoaded: StateFlow<Boolean> = _scrollPositionsLoaded.asStateFlow()

    private val _liquidGlassConfigState = MutableStateFlow(com.furay.app.ui.glass.LiquidGlassConfig())
    /** 热流版 iOS 26 液态玻璃主题配置：启动预热后首帧即生效，切换/自定义无闪回 */
    val liquidGlassConfigState: StateFlow<com.furay.app.ui.glass.LiquidGlassConfig> =
        _liquidGlassConfigState.asStateFlow()

    private val _themeConfigState = MutableStateFlow(com.furay.app.ui.theme.ThemeConfig())
    /** 热流版主题扩展配置（背景壁纸 / Monet / 强调色 / 调色板风格 / 色彩规范）。 */
    val themeConfigState: StateFlow<com.furay.app.ui.theme.ThemeConfig> =
        _themeConfigState.asStateFlow()

    private val _predictiveBackEnabledState = MutableStateFlow(true)
    /** 预测性返回手势开关（默认开启）。 */
    val predictiveBackEnabledState: StateFlow<Boolean> =
        _predictiveBackEnabledState.asStateFlow()

    private val _personalizedRecommendationsState = MutableStateFlow(true)
    /** 热流版个性化推荐「猜你喜欢」总开关：默认开启，启动预热后首帧即准确值。 */
    val personalizedRecommendationsState: StateFlow<Boolean> =
        _personalizedRecommendationsState.asStateFlow()

    @Volatile
    private var startupWarmed = false
    private var lastScrollPositionsRaw: String? = null
    private var lastLiquidGlassConfigRaw: String? = null
    @Volatile
    private var lastThemeConfigRaw: String? = null
    @Volatile
    private var lastGalleryStyleRaw: String? = null
    private var hasCachedScrollRaw = false
    private var hasCachedGlassRaw = false
    @Volatile
    private var hasCachedThemeRaw = false
    @Volatile
    private var hasCachedGalleryStyleRaw = false

    /**
     * Application 启动时单次同步预热热流偏好、缓存配额与日志级别，
     * 并在后台持续同步后续写入，确保任何页面重建首帧不回闪默认态。
     */
    fun warmStartupStateSync(): Preferences {
        val prefs = runBlocking { context.dataStore.data.first() }
        applyPrefsSnapshot(prefs)
        if (!startupWarmed) {
            startupWarmed = true
            prefsSyncScope.launch {
                context.dataStore.data.collect { latest -> applyPrefsSnapshot(latest) }
            }
        }
        return prefs
    }

    private fun applyPrefsSnapshot(prefs: Preferences) {
        val storedView = prefs[VIEW_MODE_KEY]
        _viewModeState.value = when {
            storedView != null -> com.furay.app.data.model.GalleryViewMode.fromId(storedView)
            prefs[IS_GRID_KEY] == false -> com.furay.app.data.model.GalleryViewMode.LIST
            else -> com.furay.app.data.model.GalleryViewMode.GRID
        }
        val storedDlView = prefs[DOWNLOADS_VIEW_MODE_KEY]
        _downloadsViewModeState.value = when {
            storedDlView != null -> com.furay.app.data.model.GalleryViewMode.fromId(storedDlView)
            prefs[IS_GRID_KEY] == false -> com.furay.app.data.model.GalleryViewMode.LIST
            else -> com.furay.app.data.model.GalleryViewMode.GRID
        }
        _searchViewModeState.value = com.furay.app.data.model.SearchResultView.fromId(prefs[SEARCH_VIEW_MODE_KEY])
        _gridColumnsState.value = prefs[GRID_COLUMNS_KEY] ?: 2
        _cardTitlesState.value = prefs[CARD_TITLES_KEY] ?: true
        _hideBottomBarLabelsState.value = prefs[HIDE_BOTTOM_BAR_LABELS_KEY] ?: false
        _autoAppendNextPageState.value = prefs[AUTO_APPEND_NEXT_PAGE_KEY] ?: false
        _rememberTimelinePositionState.value = prefs[REMEMBER_TIMELINE_KEY] ?: true
        val scrollRaw = prefs[SCROLL_POSITIONS_KEY]
        if (!hasCachedScrollRaw || scrollRaw != lastScrollPositionsRaw) {
            hasCachedScrollRaw = true
            lastScrollPositionsRaw = scrollRaw
            _scrollPositionsState.value = decodeUserNotes(scrollRaw)
        }
        _scrollPositionsLoaded.value = true
        val glassRaw = prefs[LIQUID_GLASS_CONFIG_KEY]
        if (!hasCachedGlassRaw || glassRaw != lastLiquidGlassConfigRaw) {
            hasCachedGlassRaw = true
            lastLiquidGlassConfigRaw = glassRaw
            _liquidGlassConfigState.value = com.furay.app.ui.glass.LiquidGlassConfig.decodeJson(glassRaw)
        }
        val themeRaw = prefs[THEME_CONFIG_KEY]
        if (!hasCachedThemeRaw || themeRaw != lastThemeConfigRaw) {
            hasCachedThemeRaw = true
            lastThemeConfigRaw = themeRaw
            _themeConfigState.value = com.furay.app.ui.theme.ThemeConfig.decodeJson(themeRaw)
        }
        val galleryStyleRaw = prefs[GALLERY_STYLE_CONFIG_KEY]
        if (!hasCachedGalleryStyleRaw || galleryStyleRaw != lastGalleryStyleRaw) {
            hasCachedGalleryStyleRaw = true
            lastGalleryStyleRaw = galleryStyleRaw
            _galleryStyleConfigState.value = com.furay.app.data.model.GalleryStyleConfig.decodeJson(galleryStyleRaw)
        }
        _predictiveBackEnabledState.value = prefs[PREDICTIVE_BACK_KEY] ?: true
        _personalizedRecommendationsState.value = prefs[PERSONALIZED_RECOMMENDATIONS_KEY] ?: true
    }

    companion object {
        private val COOKIES_KEY = stringPreferencesKey("fa_cookies")
        private val USERNAME_KEY = stringPreferencesKey("fa_username")

        /** 详情页布局取值（detailLayoutFlow） */
        const val DETAIL_LAYOUT_AUTO = "auto"
        const val DETAIL_LAYOUT_SINGLE = "single"
        const val DETAIL_LAYOUT_DUAL = "dual"

        /** 双栏比例默认值：左栏主图占比 65%（历史默认 60，应用户"腾出更多主图空间"调整） */
        const val DETAIL_SPLIT_DEFAULT = 65
        const val DETAIL_SPLIT_MIN = 50
        const val DETAIL_SPLIT_MAX = 75

        /**
         * 下载方式取值（downloadMethodFlow）：
         * copy = 复制详情页正式载入的展示文件（缓存命中零网络，与所看即所得一致）；
         * original = 下载原图（d.furaffinity.net 原件，展示文件是它的站点压缩/转码版）。
         */
        const val DOWNLOAD_METHOD_COPY = "copy"
        const val DOWNLOAD_METHOD_ORIGINAL = "original"

        /** 详情页画质档位（detailImageQualityFlow）：AUTO 跟随布局约束；其余为最长边像素上限；ORIGINAL 不限。 */
        const val DETAIL_QUALITY_AUTO = 0
        const val DETAIL_QUALITY_ORIGINAL = -1
        val DETAIL_QUALITY_TIERS = listOf(1080, 1440, 2160)

        /** 图片磁盘缓存配额：默认跟随可用空间百分比（-1）；档位 512MB~8GB */
        const val IMAGE_CACHE_LIMIT_DEFAULT = -1L
        val IMAGE_CACHE_LIMIT_CHOICES = listOf(
            512L * 1024 * 1024,
            1024L * 1024 * 1024,
            2L * 1024 * 1024 * 1024,
            4L * 1024 * 1024 * 1024,
            8L * 1024 * 1024 * 1024
        )

        /** 关注卡片背景来源取值（watchlistBannerSourceFlow） */
        const val WATCHLIST_BANNER_SOURCE_BANNER = "banner"
        const val WATCHLIST_BANNER_SOURCE_LATEST = "latest_thumb"

        /** 关注卡片背景模糊半径上限（dp） */
        const val WATCHLIST_BANNER_BLUR_MAX = 20f

        /**
         * 图像重采样插值档位（imageInterpolationFlow）：
         * AUTO = 跟随系统默认；其余三档为真实重采样算法（双线性/双三次/兰索斯），
         * 在图像查看器里对可见区域做 CPU 卷积重采样（android.graphics 只给得出
         * 双线性，双三次与兰索斯必须自算），档位越高越锐利、越慢。
         */
        const val IMAGE_INTERPOLATION_AUTO = 0
        const val IMAGE_INTERPOLATION_BILINEAR = 1
        const val IMAGE_INTERPOLATION_BICUBIC = 2
        const val IMAGE_INTERPOLATION_LANCZOS = 3

        /** 下载作品的打开方式（downloadOpenTargetFlow）：系统相册 / 软件内详情页。 */
        const val DOWNLOAD_OPEN_SYSTEM = "system"
        const val DOWNLOAD_OPEN_INAPP = "inapp"

    private val RECENT_SEARCHES_KEY = stringPreferencesKey("recent_searches")
    private val IS_GRID_KEY = booleanPreferencesKey("is_grid")
    private val VIEW_MODE_KEY = stringPreferencesKey("view_mode")
    private val GALLERY_STYLE_CONFIG_KEY = stringPreferencesKey("gallery_style_config_v1")
    private val WATCHLIST_SORT_MODE_KEY = stringPreferencesKey("watchlist_sort_mode")
    private val DOWNLOADS_VIEW_MODE_KEY = stringPreferencesKey("downloads_view_mode")
    private val GRID_COLUMNS_KEY = intPreferencesKey("grid_columns")
    private val THUMBNAIL_QUALITY_KEY = intPreferencesKey("thumbnail_quality")
    private val DETAIL_LAYOUT_KEY = stringPreferencesKey("detail_layout")
    private val DETAIL_SPLIT_KEY = intPreferencesKey("detail_split_percent")
    private val WATCHLIST_BANNER_SOURCE_KEY = stringPreferencesKey("watchlist_banner_source")
    private val WATCHLIST_BANNER_BLUR_KEY = floatPreferencesKey("watchlist_banner_blur_dp")
    private val USER_NOTES_KEY = stringPreferencesKey("user_notes")
    private val SCROLL_POSITIONS_KEY = stringPreferencesKey("gallery_scroll_positions")
    private val REMEMBER_TIMELINE_KEY = booleanPreferencesKey("remember_timeline_position")
    private val TEXT_SCALE_KEY = floatPreferencesKey("text_scale")
    private val HIDE_BARS_KEY = booleanPreferencesKey("hide_bars_on_scroll")
    private val HIDE_BOTTOM_BAR_LABELS_KEY = booleanPreferencesKey("hide_bottom_bar_labels")
    private val AUTO_APPEND_NEXT_PAGE_KEY = booleanPreferencesKey("auto_append_next_page")
    private val CLIPBOARD_LINK_KEY = booleanPreferencesKey("clipboard_link_enabled")
    private val FAVORITE_DOWNLOAD_ALL_KEY = booleanPreferencesKey("favorite_download_all_enabled")
    private val PERSONALIZED_RECOMMENDATIONS_KEY = booleanPreferencesKey("personalized_recommendations")
    private val LOG_LEVEL_KEY = stringPreferencesKey("log_level_name")
    private val LIQUID_GLASS_CONFIG_KEY = stringPreferencesKey("liquid_glass_config_v1")
    private val THEME_CONFIG_KEY = stringPreferencesKey("theme_config_v1")
    private val PREDICTIVE_BACK_KEY = booleanPreferencesKey("predictive_back_enabled")
    private val CARD_TITLES_KEY = booleanPreferencesKey("card_titles")
        private val DEFAULT_TAB_KEY = androidx.datastore.preferences.core.intPreferencesKey("default_tab")
    private val DEFAULT_TAB_V2_KEY = androidx.datastore.preferences.core.intPreferencesKey("default_tab_v2")
        private val THEME_ID_KEY = androidx.datastore.preferences.core.intPreferencesKey("theme_id")
        private val APP_ICON_KEY = stringPreferencesKey("app_icon")
        private val MUTED_WORDS_KEY = stringPreferencesKey("muted_words")
        private val BLOCKED_ARTISTS_KEY = stringPreferencesKey("blocked_artists")
        private val NSFW_ENABLED_KEY = booleanPreferencesKey("nsfw_enabled")
    private val DOWNLOAD_FOLDER_KEY = stringPreferencesKey("download_folder")
    private val DOWNLOAD_METHOD_KEY = stringPreferencesKey("download_method")
    private val DOWNLOAD_FILENAME_TEMPLATE_KEY = stringPreferencesKey("download_filename_template")
    private val DOWNLOAD_WRITE_METADATA_KEY = booleanPreferencesKey("download_write_metadata")
    private val DETAIL_IMAGE_QUALITY_KEY = intPreferencesKey("detail_image_quality")
    private val IMAGE_INTERPOLATION_KEY = intPreferencesKey("image_interpolation")
    private val IMAGE_FIDELITY_KEY = booleanPreferencesKey("image_fidelity")
    private val IMAGE_FIDELITY_THUMBS_KEY = booleanPreferencesKey("image_fidelity_thumbnails")
    private val DOWNLOAD_OPEN_TARGET_KEY = stringPreferencesKey("download_open_target")
    private val LAST_SEARCH_FILTERS_KEY = stringPreferencesKey("last_search_filters")
    private val LAST_BROWSE_FILTERS_KEY = stringPreferencesKey("last_browse_filters")
    private val QUICK_PRESETS_KEY = stringPreferencesKey("quick_presets")
    private val SEARCH_PRESETS_KEY = stringPreferencesKey("search_presets_v2")
    private val SEARCH_VIEW_MODE_KEY = stringPreferencesKey("search_view_mode")
    private val SITE_BANNER_URL_KEY = stringPreferencesKey("site_banner_url")
    private val SITE_BANNER_DATE_KEY = stringPreferencesKey("site_banner_date")
    private val IMAGE_CACHE_LIMIT_KEY = longPreferencesKey("image_cache_limit_bytes")
    private val PRELOAD_PAGE_COUNT_KEY = intPreferencesKey("gallery_preload_page_count")
    private val GALLERY_PAGER_COLLAPSED_KEY = booleanPreferencesKey("gallery_pager_collapsed")
    private val GALLERY_PAGER_OFFSET_X_KEY = floatPreferencesKey("gallery_pager_offset_x_dp")
    private val GALLERY_PAGER_OFFSET_Y_KEY = floatPreferencesKey("gallery_pager_offset_y_dp")
    private val SPLASH_BANNER_REFRESH_KEY = booleanPreferencesKey("splash_banner_refresh")
    private val SPLASH_BANNER_LANDSCAPE_TOP_KEY = booleanPreferencesKey("splash_banner_landscape_top")
    private val SPLASH_BANNER_PORTRAIT_RIGHT_KEY = booleanPreferencesKey("splash_banner_portrait_right")

        /**
         * 规范化下载目录偏好：Android MediaStore 公共下载目录标准名为 `Download`（单数），
         * 旧版设置曾写入 `Downloads/...`（复数）会在 Android 10+ 触发 Scoped Storage 异常。
         */
        fun normalizeDownloadFolder(raw: String): String {
            val trimmed = raw.trim().replace('\\', '/').trim('/')
            return when {
                trimmed.equals("Downloads", ignoreCase = true) -> android.os.Environment.DIRECTORY_DOWNLOADS
                trimmed.startsWith("Downloads/", ignoreCase = true) ->
                    "${android.os.Environment.DIRECTORY_DOWNLOADS}/${trimmed.substringAfter('/')}"
                else -> trimmed
            }
        }

        @Volatile
        private var INSTANCE: FurRepository? = null

        fun getInstance(context: Context): FurRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: FurRepository(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    suspend fun saveCookiesFromWebView(cookies: String, username: String = "") {
        context.dataStore.edit { prefs ->
            prefs[COOKIES_KEY] = cookies
            if (username.isNotEmpty()) {
                prefs[USERNAME_KEY] = username
            }
        }
        if (username.isNotEmpty()) {
            FurAffinityScraper.setUsername(username)
        }
    }

    suspend fun loadSavedCookies(): Boolean {
        val prefs = context.dataStore.data.first()
        val cookies = prefs[COOKIES_KEY] ?: ""
        if (cookies.isNotEmpty()) {
            FurAffinityScraper.setCookiesFromWebView(cookies)
            val savedUsername = prefs[USERNAME_KEY] ?: ""
            // Guard against a previously-corrupted cached username (e.g. "Logged in",
            // which was a scraping bug that grabbed menu text instead of the real name).
            val isValidUsername = savedUsername.isNotEmpty() &&
                    !savedUsername.contains(" ") &&
                    savedUsername.length < 40
            if (isValidUsername) {
                FurAffinityScraper.setUsername(savedUsername)
            } else {
                if (savedUsername.isNotEmpty()) {
                    // Drop the bad cached value so it doesn't keep overriding a fresh,
                    // correctly-parsed username on future logins.
                    context.dataStore.edit { it.remove(USERNAME_KEY) }
                }
                // Re-derive the real username from the site right away instead of leaving
                // it blank until some other screen happens to call verifyLoginAndGetUsername().
                val freshUsername = FurAffinityScraper.verifyLoginAndGetUsername()
                if (!freshUsername.isNullOrEmpty()) {
                    context.dataStore.edit { it[USERNAME_KEY] = freshUsername }
                }
            }
            return true
        }
        return false
    }

    suspend fun logout() {
        context.dataStore.edit { prefs ->
            prefs.remove(COOKIES_KEY)
            prefs.remove(USERNAME_KEY)
        }
        FurAffinityScraper.clearSession()
        com.furay.app.data.local.KnownFavoritesStore.getInstance(context).clear()
    }

    fun isLoggedIn(): Boolean = FurAffinityScraper.isLoggedIn()



    suspend fun getUserProfile(username: String) = FurAffinityScraper.getUserProfile(username)

    suspend fun toggleWatch(watchUrl: String) = FurAffinityScraper.toggleWatch(watchUrl)

    suspend fun searchTags(prefix: String, limit: Int = 10): List<String> {
        if (prefix.isBlank()) return emptyList()
        val db = TagsDatabase.getInstance(context)
        return try {
            db.searchTags(prefix, limit)
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun toggleFavorite(favUrl: String) =
        FurAffinityScraper.toggleFavorite(favUrl)

    suspend fun getWatchlistBy(username: String, page: Int) = FurAffinityScraper.getWatchlistBy(username, page)

    suspend fun getWatchlistTo(username: String, page: Int) = FurAffinityScraper.getWatchlistTo(username, page)

    fun getUsername(): String = FurAffinityScraper.getUsername()

    private suspend fun filterSubmissions(submissions: List<Submission>): List<Submission> {
        val prefs = context.dataStore.data.first()
        val mutedWordsRaw = prefs[MUTED_WORDS_KEY] ?: ""
        val nsfwEnabled = prefs[NSFW_ENABLED_KEY] ?: true

        val mutedWords = parseMutedWords(mutedWordsRaw)

        return submissions.filter { sub ->
            val titleLower = sub.title.lowercase(java.util.Locale.ROOT)
            val rating = sub.rating

            val isMutedWord = mutedWords.any { titleLower.contains(it) }
            val isNsfwBlocked = !nsfwEnabled && (rating == "Adult" || rating == "Mature")

            !isMutedWord && !isNsfwBlocked
        }
    }

    private fun parseMutedWords(raw: String): List<String> =
        if (raw.isNotEmpty()) {
            raw.split("|||")
                .map { it.trim().lowercase(java.util.Locale.ROOT) }
                .filter { it.isNotEmpty() }
        } else {
            emptyList()
        }

    suspend fun getBrowse(page: Int = 1, filters: com.furay.app.data.model.SearchFilters = com.furay.app.data.model.SearchFilters()): List<Submission> {
        return filterSubmissions(FurAffinityScraper.getBrowsePage(page, filters))
    }

    suspend fun getBrowseWithPagination(
        page: Int = 1,
        filters: com.furay.app.data.model.SearchFilters = com.furay.app.data.model.SearchFilters(),
        cardStatsSnapshot: Map<String, com.furay.app.data.model.CardStats> = emptyMap()
    ): com.furay.app.data.model.GalleryPagePayload {
        val full = filters.toBrowseFilters(nsfwEnabled = true)
        val raw = FurAffinityScraper.getBrowsePageWithPagination(page, full)
        val baseFiltered = filterSubmissions(raw.submissions)
        // 当 genders 非空时抓取层已走 `/search/` 由服务端执行全量过滤与排序；
        // 走原生 `/browse/` 时在本地补齐内容类型、时间范围与排序过滤（分级已由服务端完成）。
        val effective = if (full.genders.isNotEmpty()) {
            baseFiltered
        } else {
            com.furay.app.data.model.BrowseFilterEngine.applyLocalListingFilters(
                submissions = baseFiltered,
                filters = full,
                cardStats = cardStatsSnapshot,
                applyRating = false,
                applyContentTypes = true,
                applyTimeRange = true,
                applySort = true
            )
        }
        return raw.copy(submissions = effective)
    }

    /** 推荐页单页回包：携带实际命中的时间范围与是否降级回默认浏览。 */
    data class RecommendedBrowsePage(
        val payload: com.furay.app.data.model.GalleryPagePayload,
        val usedFallbackBrowse: Boolean,
        val effectiveRange: String,
        val recallQuery: String
    )

    /** 一次本地推荐会话或画像页共用的完整只读上下文快照。 */
    data class RecommendationContext(
        val storeState: com.furay.app.data.model.RecommendationStoreState,
        val allSeeds: List<com.furay.app.data.model.RecommendationSeed>,
        val profile: com.furay.app.data.model.LocalTagProfile,
        val recallPlan: com.furay.app.data.model.RecallQueryPlan,
        val mutedWords: List<String>,
        val blockedArtists: List<String>,
        val seedsById: Map<String, com.furay.app.data.model.RecommendationSeed>
    )

    /** 汇总全部本地行为信号（零额外网络请求），供 [com.furay.app.data.model.LocalRecommendationEngine] 构建画像。 */
    suspend fun collectRecommendationSeeds(
        nsfwEnabled: Boolean,
        preloadedStored: List<com.furay.app.data.model.RecommendationSeed>? = null
    ): List<com.furay.app.data.model.RecommendationSeed> {
        val seeds = ArrayList<com.furay.app.data.model.RecommendationSeed>()
        val seenStoreIds = HashSet<String>()

        val stored = preloadedStored ?: try {
            com.furay.app.data.local.RecommendationSignalStore.getInstance(context).snapshot()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            com.furay.app.data.log.AppLog.debug("Recommendation", "signal store read skipped: ${e.javaClass.simpleName}")
            emptyList()
        }
        for (item in stored) {
            seeds.add(item)
            item.submissionId?.takeIf { it.isNotEmpty() }?.let { seenStoreIds.add(it) }
        }

        // 兼容升级老用户：从专用数据库中的本地到访/收藏统计快照补充（绝不纳入未到访的列表预热条目）
        try {
            val statsMap = com.furay.app.data.local.CardStatsCache.getInstance(context).snapshot()
            for ((id, stats) in statsMap.entries.reversed()) {
                if (id in seenStoreIds) continue
                val source = when {
                    stats.favorited -> com.furay.app.data.model.RecommendationSignalSource.FAVORITED
                    stats.visited -> com.furay.app.data.model.RecommendationSignalSource.HISTORY
                    else -> null
                } ?: continue
                seeds.add(
                    com.furay.app.data.model.RecommendationSeed(
                        source = source,
                        artist = stats.authorUsername.ifBlank { stats.author },
                        artistDisplay = stats.author.ifBlank { stats.authorUsername },
                        title = stats.title,
                        submissionId = id,
                        interactedAtMs = stats.fetchedAt.takeIf { it > 0L },
                        engaged = stats.favorited,
                        fileType = com.furay.app.data.model.LocalRecommendationEngine.normalizeFileType(
                            stats.fileType, stats.fileExt
                        ),
                        rating = stats.rating
                    )
                )
                seenStoreIds.add(id)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            com.furay.app.data.log.AppLog.debug("Recommendation", "card stats read skipped: ${e.javaClass.simpleName}")
        }

        // 最近缓存的「最新（关注动态）」列表补充已关注画师信号
        try {
            val latest = com.furay.app.data.local.ListCacheStore.getInstance(context)
                .loadSnapshot(com.furay.app.data.local.ListCacheStore.KEY_LATEST, nsfwEnabled)
            if (latest != null) {
                for (sub in latest.items.take(40)) {
                    if (sub.id in seenStoreIds) continue
                    seeds.add(
                        com.furay.app.data.model.RecommendationSeed(
                            source = com.furay.app.data.model.RecommendationSignalSource.WATCHED,
                            artist = sub.authorUsername.ifBlank { sub.author },
                            artistDisplay = sub.author.ifBlank { sub.authorUsername },
                            title = sub.title,
                            submissionId = sub.id.takeIf { it.isNotBlank() },
                            fileType = com.furay.app.data.model.LocalRecommendationEngine.normalizeFileType(
                                sub.fileType, sub.fileExt, sub.category
                            ),
                            rating = sub.rating
                        )
                    )
                    if (sub.id.isNotBlank()) seenStoreIds.add(sub.id)
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            com.furay.app.data.log.AppLog.debug("Recommendation", "latest cache read skipped: ${e.javaClass.simpleName}")
        }

        // 最近访问的画师主页（低权重历史信号；无硬上限，旧访问自然时间衰减）
        try {
            val visitedUsers = com.furay.app.data.local.UserVisitCache.getInstance(context).flow.first()
            for (user in visitedUsers) {
                seeds.add(
                    com.furay.app.data.model.RecommendationSeed(
                        source = com.furay.app.data.model.RecommendationSignalSource.HISTORY,
                        artist = user.username,
                        interactedAtMs = user.visitedAt.takeIf { it > 0L }
                    )
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            com.furay.app.data.log.AppLog.debug("Recommendation", "user visit read skipped: ${e.javaClass.simpleName}")
        }

        // 最近搜索词（剥离 URL、纯 ID、@用户直达与排除符）
        try {
            val searches = loadRecentSearches()
            for (query in searches.take(15)) {
                val tokens = com.furay.app.data.model.LocalRecommendationEngine.extractSearchTokens(query)
                if (tokens.isEmpty()) continue
                seeds.add(
                    com.furay.app.data.model.RecommendationSeed(
                        source = com.furay.app.data.model.RecommendationSignalSource.SEARCH,
                        tags = tokens
                    )
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            com.furay.app.data.log.AppLog.debug("Recommendation", "recent search read skipped: ${e.javaClass.simpleName}")
        }

        return seeds
    }

    suspend fun loadDenylist(): Pair<List<String>, List<String>> {
        val prefs = context.dataStore.data.first()
        val muted = (prefs[MUTED_WORDS_KEY] ?: "")
            .split("|||")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val blocked = (prefs[BLOCKED_ARTISTS_KEY] ?: "")
            .split("|||")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return muted to blocked
    }

    suspend fun buildRecommendationContext(
        nsfwEnabled: Boolean,
        sessionSalt: Int = 0
    ): RecommendationContext = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val storeState = try {
            com.furay.app.data.local.RecommendationSignalStore.getInstance(context).snapshotState()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            com.furay.app.data.log.AppLog.debug("Recommendation", "store state read skipped: ${e.javaClass.simpleName}")
            com.furay.app.data.model.RecommendationStoreState()
        }
        val allSeeds = collectRecommendationSeeds(nsfwEnabled, preloadedStored = storeState.seeds)
        val (mutedWords, blockedArtists) = loadDenylist()
        val exploration = com.furay.app.data.model.ExplorationLevel.fromKey(storeState.explorationLevel)
        val profile = com.furay.app.data.model.LocalRecommendationEngine.buildProfile(
            seeds = allSeeds,
            mutedWords = mutedWords,
            blockedArtists = blockedArtists,
            impressions = storeState.impressions,
            suppressedTags = storeState.suppressedTags,
            suppressedArtists = storeState.suppressedArtists,
            ignoredBounceTags = storeState.ignoredBounceTags,
            ignoredBounceArtists = storeState.ignoredBounceArtists,
            customTags = storeState.customTags
        )
        val recallPlan = com.furay.app.data.model.LocalRecommendationEngine.buildRecallQuery(
            profile = profile,
            mutedWords = mutedWords,
            blockedArtists = blockedArtists,
            suppressedTags = storeState.suppressedTags,
            suppressedArtists = storeState.suppressedArtists,
            sessionSalt = sessionSalt,
            explorationLevel = exploration
        )
        val seedsById = HashMap<String, com.furay.app.data.model.RecommendationSeed>(allSeeds.size)
        for (seed in allSeeds) {
            val id = seed.submissionId?.takeIf { it.isNotEmpty() } ?: continue
            if (id !in seedsById) seedsById[id] = seed
        }
        RecommendationContext(
            storeState = storeState,
            allSeeds = allSeeds,
            profile = profile,
            recallPlan = recallPlan,
            mutedWords = mutedWords,
            blockedArtists = blockedArtists,
            seedsById = seedsById
        )
    }

    suspend fun getRecommendationProfileInsight(
        nsfwEnabled: Boolean,
        sessionSalt: Int = 0
    ): com.furay.app.data.model.RecommendationProfileInsight = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val ctx = buildRecommendationContext(nsfwEnabled, sessionSalt)
        com.furay.app.data.model.RecommendationInsights.build(
            storeState = ctx.storeState,
            allSeeds = ctx.allSeeds,
            profile = ctx.profile,
            recallPlan = ctx.recallPlan,
            mutedWordCount = ctx.mutedWords.size,
            blockedArtistCount = ctx.blockedArtists.size,
            maxStoreCapacity = com.furay.app.data.local.RecommendationSignalStore.MAX_RECORDS,
            dbSizeBytes = com.furay.app.data.local.db.StorageBudgetManager.historyDbBytes(context)
        )
    }

    /**
     * 纯本地「猜你喜欢」多路召回与重排：
     * - 冷启动或无可用召回词时回退标准 `/browse/`；
     * - 主通道走 FA 原生 `/search/` extended OR 语法（支持 `sessionSalt` 轮换），第 1 页无结果时放宽至全时段，再空回退 `/browse/`；
     * - 第 1 页命中时最多追加 1 次副通道（近期热趣 / 偏好画师 / `/browse/` 探索池），失败静默忽略绝不拖垮主列表；
     * - 在设备端完成正负向量精排、秒退/曝光疲劳惩罚、黑名单过滤、滑动窗口打散与探索交错插入。
     */
    suspend fun getRecommendedBrowseWithPagination(
        page: Int = 1,
        filters: com.furay.app.data.model.SearchFilters = com.furay.app.data.model.SearchFilters(),
        profile: com.furay.app.data.model.LocalTagProfile,
        preferredRange: String? = null,
        forceFallbackBrowse: Boolean = false,
        extraDetails: Map<String, Submission> = emptyMap(),
        cardStatsSnapshot: Map<String, com.furay.app.data.model.CardStats> = emptyMap(),
        storedSeedsById: Map<String, com.furay.app.data.model.RecommendationSeed> = emptyMap(),
        storeState: com.furay.app.data.model.RecommendationStoreState = com.furay.app.data.model.RecommendationStoreState(),
        sessionSalt: Int = 0,
        excludeIds: Set<String> = emptySet(),
        remotePageOverride: Int? = null,
        selectedTypes: Set<com.furay.app.data.model.RecommendationTypeFilter> = emptySet(),
        dateRange: com.furay.app.data.model.RecommendationDateRange = com.furay.app.data.model.RecommendationDateRange.ALL
    ): RecommendedBrowsePage {
        val (mutedWords, blockedArtists) = loadDenylist()
        val effectivePage = (remotePageOverride ?: page).coerceAtLeast(1)
        val exploration = com.furay.app.data.model.ExplorationLevel.fromKey(storeState.explorationLevel)
        val normalizedDateRange = dateRange.normalized()
        val baseWithLegacyTypes = if (selectedTypes.isNotEmpty()) {
            com.furay.app.data.model.RecommendationTypeFilter.applyToSearchFilters(
                base = filters,
                selected = selectedTypes
            )
        } else {
            filters
        }
        val typedBaseFilters = (
            if (normalizedDateRange.isActive) {
                normalizedDateRange.applyToSearchFilters(baseWithLegacyTypes)
            } else {
                baseWithLegacyTypes
            }
            ).toBrowseFilters(nsfwEnabled = true)
        val hasExplicitDateRange = typedBaseFilters.range != "all"
        val isAllTypesSelected = typedBaseFilters.allContentTypesSelected
        val hasExplicitSort = typedBaseFilters.orderBy != "date" || typedBaseFilters.orderDirection != "desc"

        if (profile.isColdStart || forceFallbackBrowse) {
            // 实测 FA `/search/?q=*` 恒返 0 条结果；冷启动/回退一律走标准浏览链路（含性别时自动转 `/search/`，
            // 其余维度由 `/browse/` + 本地精准内容/时间/排序过滤承接，绝不返回假空页）。
            val fallback = getBrowseWithPagination(effectivePage, typedBaseFilters, cardStatsSnapshot)
            val freshFallback = if (excludeIds.isEmpty()) {
                fallback.submissions
            } else {
                fallback.submissions.filterNot { it.id in excludeIds }.ifEmpty { fallback.submissions }
            }
            return RecommendedBrowsePage(
                payload = fallback.copy(page = page.coerceAtLeast(1), submissions = freshFallback),
                usedFallbackBrowse = isAllTypesSelected && !hasExplicitDateRange && !typedBaseFilters.hasBrowseMetadataFilters,
                effectiveRange = if (hasExplicitDateRange) typedBaseFilters.range else (preferredRange ?: "all"),
                recallQuery = ""
            )
        }

        val plan = com.furay.app.data.model.LocalRecommendationEngine.buildRecallQuery(
            profile = profile,
            mutedWords = mutedWords,
            blockedArtists = blockedArtists,
            defaultRange = if (hasExplicitDateRange) typedBaseFilters.range else (preferredRange ?: "all"),
            suppressedTags = storeState.suppressedTags,
            suppressedArtists = storeState.suppressedArtists,
            sessionSalt = sessionSalt,
            explorationLevel = exploration
        )
        if (plan.query.isBlank()) {
            val fallback = getBrowseWithPagination(effectivePage, typedBaseFilters, cardStatsSnapshot)
            val freshFallback = if (excludeIds.isEmpty()) {
                fallback.submissions
            } else {
                fallback.submissions.filterNot { it.id in excludeIds }.ifEmpty { fallback.submissions }
            }
            return RecommendedBrowsePage(
                payload = fallback.copy(page = page.coerceAtLeast(1), submissions = freshFallback),
                usedFallbackBrowse = !hasExplicitDateRange && !typedBaseFilters.hasBrowseMetadataFilters,
                effectiveRange = if (hasExplicitDateRange) typedBaseFilters.range else "all",
                recallQuery = ""
            )
        }

        var activeRange = if (hasExplicitDateRange) typedBaseFilters.range else (preferredRange ?: plan.range.ifBlank { "all" })
        var usedFallback = false
        // 用户未显式指定排序时，下拉刷新柔和轮换排序轴以覆盖全时段；若用户显式选择了排序，严格遵循用户选择
        val recallOrderBy = if (hasExplicitSort) {
            typedBaseFilters.orderBy
        } else {
            when {
                sessionSalt > 0 && sessionSalt % 3 == 1 -> "date"
                sessionSalt > 0 && sessionSalt % 3 == 2 -> "relevancy"
                else -> "popularity"
            }
        }
        val recallOrderDirection = if (hasExplicitSort) typedBaseFilters.orderDirection else "desc"
        val recallFilters = typedBaseFilters.copy(
            orderBy = recallOrderBy,
            orderDirection = recallOrderDirection,
            range = activeRange,
            rangeFrom = if (hasExplicitDateRange) typedBaseFilters.rangeFrom else "",
            rangeTo = if (hasExplicitDateRange) typedBaseFilters.rangeTo else "",
            mode = plan.mode,
            keywords = emptyList(),
            genders = typedBaseFilters.genders
        ).normalized()
        val effectiveRecallQuery = com.furay.app.data.model.BrowseFilterEngine.wrapRecallQueryForGenders(
            plan.query,
            typedBaseFilters.genders
        )

        var raw = FurAffinityScraper.searchWithPagination(effectiveRecallQuery, effectivePage, recallFilters)
        if (raw.submissions.isEmpty() && effectivePage > 1) {
            if (hasExplicitDateRange) {
                raw = FurAffinityScraper.searchWithPagination(
                    effectiveRecallQuery,
                    1,
                    recallFilters.copy(orderBy = if (hasExplicitSort) recallOrderBy else "date")
                )
            } else {
                activeRange = "all"
                raw = FurAffinityScraper.searchWithPagination(
                    effectiveRecallQuery,
                    1,
                    recallFilters.copy(
                        range = "all",
                        rangeFrom = "",
                        rangeTo = "",
                        orderBy = if (hasExplicitSort) recallOrderBy else "date"
                    )
                )
            }
        }
        if (page == 1 && raw.submissions.isEmpty() && !hasExplicitDateRange && recallFilters.range != "all") {
            activeRange = "all"
            raw = FurAffinityScraper.searchWithPagination(
                effectiveRecallQuery,
                1,
                recallFilters.copy(range = "all", rangeFrom = "", rangeTo = "")
            )
        }
        if (page == 1 && raw.submissions.isEmpty()) {
            usedFallback = true
            raw = getBrowseWithPagination(effectivePage, typedBaseFilters, cardStatsSnapshot)
        }

        val filteredAll = filterSubmissions(raw.submissions)
        val filtered = if (excludeIds.isEmpty()) {
            filteredAll
        } else {
            filteredAll.filterNot { it.id in excludeIds }
        }
        val metadataProvider: (Submission) -> com.furay.app.data.model.CandidateMetadata? = { sub ->
            val detail = extraDetails[sub.id]
            val stats = cardStatsSnapshot[sub.id]
            val seed = storedSeedsById[sub.id]
            if (detail == null && stats == null && seed == null) {
                null
            } else {
                com.furay.app.data.model.CandidateMetadata(
                    tags = detail?.tags?.takeIf { it.isNotEmpty() } ?: seed?.tags.orEmpty(),
                    species = detail?.species?.ifBlank { seed?.species.orEmpty() } ?: seed?.species.orEmpty(),
                    theme = detail?.theme?.ifBlank { seed?.theme.orEmpty() } ?: seed?.theme.orEmpty(),
                    category = detail?.category?.ifBlank { seed?.category.orEmpty() } ?: seed?.category.orEmpty(),
                    favorites = maxOf(detail?.favorites ?: 0, stats?.favorites ?: 0),
                    fileType = detail?.fileType?.ifBlank { seed?.fileType.orEmpty() } ?: seed?.fileType.orEmpty()
                )
            }
        }

        fun rank(pool: List<Submission>, excludeSeen: Boolean): List<Submission> =
            com.furay.app.data.model.LocalRecommendationEngine.rankCandidates(
                candidates = pool,
                profile = profile,
                mutedWords = mutedWords,
                blockedArtists = blockedArtists,
                excludeSeen = excludeSeen,
                metadataProvider = metadataProvider,
                suppressedTags = storeState.suppressedTags,
                suppressedArtists = storeState.suppressedArtists,
                explorationLevel = exploration,
                sessionSalt = sessionSalt
            )

        var ranked = rank(filtered, excludeSeen = true)
        if (ranked.isEmpty() && filtered.isNotEmpty()) {
            ranked = rank(filtered, excludeSeen = false)
        }

        // 第 1 页命中（或刷新排重后不足整页）时追加 1 路副通道/跨类型多样化探索池（遵循用户显式日期范围）
        val needSupplement = page == 1 && !usedFallback && (ranked.size < 36 || (ranked.size >= 4 && (plan.explorationRatio > 0.0 || isAllTypesSelected)))
        if (needSupplement) {
            val secPage = ((sessionSalt / 2) % 4) + 1
            val supplementBaseFilters = if (hasExplicitDateRange) {
                recallFilters
            } else {
                recallFilters.copy(range = "all", rangeFrom = "", rangeTo = "")
            }
            val secondaryRaw = try {
                val secQueryWrapped = com.furay.app.data.model.BrowseFilterEngine.wrapRecallQueryForGenders(
                    plan.secondaryQuery.ifBlank { plan.query },
                    typedBaseFilters.genders
                )
                when {
                    isAllTypesSelected && sessionSalt % 2 == 0 -> {
                        // Cross-type slice (Story / Poetry / Music / Flash / Photo / Video) matching user's tastes
                        val nonArtFilters = supplementBaseFilters.copy(
                            typeArt = false,
                            typeStory = true,
                            typePoetry = true,
                            typeMusic = true,
                            typeFlash = true,
                            typePhoto = true,
                            typeVideo = true
                        ).normalized()
                        FurAffinityScraper.searchWithPagination(
                            secQueryWrapped,
                            secPage,
                            nonArtFilters
                        ).submissions
                    }
                    plan.secondaryQuery.isNotBlank() -> {
                        FurAffinityScraper.searchWithPagination(
                            com.furay.app.data.model.BrowseFilterEngine.wrapRecallQueryForGenders(
                                plan.secondaryQuery,
                                typedBaseFilters.genders
                            ),
                            secPage,
                            supplementBaseFilters
                        ).submissions
                    }
                    else -> {
                        FurAffinityScraper.searchWithPagination(
                            effectiveRecallQuery,
                            secPage + 1,
                            supplementBaseFilters.copy(orderBy = if (hasExplicitSort) recallOrderBy else "relevancy")
                        ).submissions
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                com.furay.app.data.log.AppLog.debug("Recommendation", "secondary channel skipped: ${e.javaClass.simpleName}")
                emptyList()
            }
            if (secondaryRaw.isNotEmpty()) {
                val secFiltered = filterSubmissions(secondaryRaw).let { list ->
                    if (excludeIds.isEmpty()) list else list.filterNot { it.id in excludeIds }
                }
                val explorationPool = rank(secFiltered, excludeSeen = true).ifEmpty {
                    rank(secFiltered, excludeSeen = false)
                }
                val mixRatio = when {
                    ranked.size < 36 -> 0.5
                    isAllTypesSelected -> maxOf(plan.explorationRatio, 0.25)
                    else -> plan.explorationRatio
                }
                ranked = if (ranked.size < 4) {
                    (ranked + explorationPool).distinctBy { it.id }
                } else {
                    com.furay.app.data.model.LocalRecommendationEngine.interleaveExploration(
                        primary = ranked,
                        explorationPool = explorationPool,
                        ratio = mixRatio
                    )
                }
            }
        }
        // Final fallback if strict excludeIds emptied the whole page
        if (ranked.isEmpty() && filteredAll.isNotEmpty()) {
            ranked = rank(filteredAll, excludeSeen = false)
        }
        // 当用户显式选择了按发布时间升序（最早在前）时，保持时间升序呈现，避免精排打乱顺序
        if (hasExplicitSort && typedBaseFilters.orderBy == "date" && typedBaseFilters.orderDirection == "asc") {
            ranked = ranked.sortedBy { it.id.toLongOrNull() ?: Long.MAX_VALUE }
        }

        return RecommendedBrowsePage(
            payload = raw.copy(page = page.coerceAtLeast(1), submissions = ranked),
            usedFallbackBrowse = usedFallback,
            effectiveRange = activeRange,
            recallQuery = plan.query
        )
    }

    suspend fun getLatest(page: Int = 1): List<Submission> {
        return filterSubmissions(FurAffinityScraper.getLatestPage(page))
    }

    suspend fun getLatestWithPagination(
        page: Int = 1,
        cursorUrl: String? = null,
        filters: com.furay.app.data.model.SearchFilters = com.furay.app.data.model.SearchFilters(),
        cardStatsSnapshot: Map<String, com.furay.app.data.model.CardStats> = emptyMap()
    ): com.furay.app.data.model.GalleryPagePayload {
        val norm = filters.toBrowseFilters(nsfwEnabled = true)
        val raw = FurAffinityScraper.getLatestPageWithPagination(page, cursorUrl, perPage = norm.perpage)
        val baseFiltered = filterSubmissions(raw.submissions)
        val effective = com.furay.app.data.model.BrowseFilterEngine.applyLocalListingFilters(
            submissions = baseFiltered,
            filters = norm,
            cardStats = cardStatsSnapshot,
            applyRating = true,
            applyContentTypes = true,
            applyTimeRange = true,
            applySort = true
        )
        return raw.copy(submissions = effective)
    }



    suspend fun getSubmission(id: String, loadStoryText: Boolean = true): Submission? {
        val base = inFlightRequests.run("submission:$id") {
            FurAffinityScraper.getSubmissionDetails(id, loadStoryText = false)
        } ?: return null
        if (loadStoryText && base.fileExt == "txt" && base.storyText.isBlank() && base.fileUrl.isNotEmpty()) {
            val text = inFlightRequests.run("submission_story:$id") {
                FurAffinityScraper.fetchText(base.fileUrl)
            }
            return base.copy(storyText = text)
        }
        return base
    }

    /** 拉取作品文件原件（PDF 等），走会话 cookie 与 PC UA；超限返回 null。 */
    suspend fun fetchSubmissionFile(url: String, maxBytes: Int = 40_000_000): ByteArray? =
        FurAffinityScraper.fetchBinary(url, maxBytes)

    suspend fun getWatchlist(page: Int = 1): List<Submission> {
        return filterSubmissions(FurAffinityScraper.getWatchlistPage(page))
    }

    suspend fun search(query: String, page: Int, filters: com.furay.app.data.model.SearchFilters = com.furay.app.data.model.SearchFilters()): com.furay.app.data.model.SearchResult {
        val raw = FurAffinityScraper.search(query, page, filters)
        return com.furay.app.data.model.SearchResult(
            submissions = filterSubmissions(raw.submissions),
            stats = raw.stats
        )
    }

    suspend fun searchWithPagination(
        query: String,
        page: Int,
        filters: com.furay.app.data.model.SearchFilters = com.furay.app.data.model.SearchFilters()
    ): com.furay.app.data.model.GalleryPagePayload {
        val raw = FurAffinityScraper.searchWithPagination(query, page, filters)
        return raw.copy(submissions = filterSubmissions(raw.submissions))
    }

    /** 清空指定用户页的分页缓存（下拉刷新时调用）。 */
    fun clearUserPagination(username: String) = FurAffinityScraper.clearUserPagination(username)

    suspend fun getUserGalleryFolder(
        username: String,
        folder: com.furay.app.data.model.GalleryFolder,
        page: Int
    ): List<Submission> {
        val nsfwEnabled = nsfwEnabledFlow.first()
        return filterSubmissions(
            FurAffinityScraper.getUserGalleryFolder(username, folder, page, nsfwEnabled)
        )
    }

    suspend fun getUserGalleryFolderWithPagination(
        username: String,
        folder: com.furay.app.data.model.GalleryFolder,
        page: Int
    ): com.furay.app.data.model.GalleryPagePayload {
        val nsfwEnabled = nsfwEnabledFlow.first()
        val raw = FurAffinityScraper.getUserGalleryFolderWithPagination(username, folder, page, nsfwEnabled)
        return raw.copy(submissions = filterSubmissions(raw.submissions))
    }

    suspend fun getUserGallery(username: String, page: Int): List<Submission> {
        return getUserGalleryWithPagination(username, page).submissions
    }

    suspend fun getUserGalleryWithPagination(
        username: String,
        page: Int
    ): com.furay.app.data.model.GalleryPagePayload {
        val nsfwEnabled = nsfwEnabledFlow.first()
        return inFlightRequests.run("user_gallery:${username.lowercase()}:$page:nsfw=$nsfwEnabled") {
            val raw = FurAffinityScraper.getUserGalleryWithPagination(username, page, nsfwEnabled)
            raw.copy(submissions = filterSubmissions(raw.submissions))
        }
    }

    /** 用户 Scraps（草稿箱）：与主画廊同一套 NSFW + 屏蔽词过滤。 */
    suspend fun getUserScraps(username: String, page: Int): List<Submission> {
        val nsfwEnabled = nsfwEnabledFlow.first()
        return filterSubmissions(FurAffinityScraper.getUserScraps(username, page, nsfwEnabled))
    }

    suspend fun getUserScrapsWithPagination(
        username: String,
        page: Int
    ): com.furay.app.data.model.GalleryPagePayload {
        val nsfwEnabled = nsfwEnabledFlow.first()
        val raw = FurAffinityScraper.getUserScrapsWithPagination(username, page, nsfwEnabled)
        return raw.copy(submissions = filterSubmissions(raw.submissions))
    }

    suspend fun getUserFavorites(username: String, page: Int): List<Submission> {
        val nsfwEnabled = nsfwEnabledFlow.first()
        return filterSubmissions(FurAffinityScraper.getUserFavorites(username, page, nsfwEnabled))
    }

    suspend fun getUserFavoritesWithPagination(
        username: String,
        page: Int,
        cursorUrl: String? = null
    ): com.furay.app.data.model.GalleryPagePayload {
        val nsfwEnabled = nsfwEnabledFlow.first()
        val raw = FurAffinityScraper.getUserFavoritesWithPagination(username, page, cursorUrl, nsfwEnabled)
        val currentUser = getUsername()
        if (currentUser.isNotBlank() && username.equals(currentUser, ignoreCase = true) && raw.submissions.isNotEmpty()) {
            com.furay.app.data.local.KnownFavoritesStore.getInstance(context)
                .markAll(raw.submissions.map { it.id }, markSynced = page <= 1)
        }
        return raw.copy(submissions = filterSubmissions(raw.submissions))
    }

    /** 用户画廊文件夹（画廊页侧栏解析；与 getUserGallery 共用 NSFW 会话指纹实现缓存/单飞复用）。 */
    suspend fun getUserGalleryFolders(username: String): List<com.furay.app.data.model.GalleryFolder> {
        val nsfwEnabled = context.dataStore.data.first()[NSFW_ENABLED_KEY] ?: true
        return FurAffinityScraper.getUserGalleryFolders(username, forceNsfw = nsfwEnabled)
    }

    /** 用户日志列表：与作品列表同一套 NSFW + 屏蔽词过滤（rating 判定）。 */
    suspend fun getUserJournals(username: String, page: Int): List<com.furay.app.data.model.Journal> {
        val prefs = context.dataStore.data.first()
        val mutedWordsRaw = prefs[MUTED_WORDS_KEY] ?: ""
        val nsfwEnabled = prefs[NSFW_ENABLED_KEY] ?: true
        val mutedWords = parseMutedWords(mutedWordsRaw)
        return FurAffinityScraper.getUserJournals(username, page).filter { journal ->
            val titleLower = journal.title.lowercase(java.util.Locale.ROOT)
            !mutedWords.any { titleLower.contains(it) } &&
                (nsfwEnabled || (journal.rating != "Adult" && journal.rating != "Mature"))
        }
    }

    suspend fun getJournal(journalId: String): com.furay.app.data.model.Journal? =
        FurAffinityScraper.getJournalDetails(journalId)

    suspend fun saveRecentSearches(searches: List<String>) {
        context.dataStore.edit { prefs ->
            prefs[RECENT_SEARCHES_KEY] = searches.joinToString("|||")
        }
    }

    val recentSearchesFlow: kotlinx.coroutines.flow.Flow<List<String>> = context.dataStore.data.map { prefs ->
        val raw = prefs[RECENT_SEARCHES_KEY] ?: ""
        if (raw.isNotEmpty()) raw.split("|||").filter { it.isNotEmpty() } else emptyList()
    }.distinctUntilChanged()

    suspend fun addRecentSearch(query: String) {
        val current = loadRecentSearches().toMutableList()
        val trimmedQuery = query.trim()
        if (trimmedQuery.isNotEmpty()) {
            current.remove(trimmedQuery)
            current.add(0, trimmedQuery)
            saveRecentSearches(current.take(20))
        }
    }

    // --- Appearance Preferences ---
    val defaultTabFlow: kotlinx.coroutines.flow.Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[DEFAULT_TAB_V2_KEY]?.coerceIn(0, 2) ?: when (prefs[DEFAULT_TAB_KEY] ?: 0) {
            2 -> 1
            3 -> 2
            else -> 0
        }
    }.distinctUntilChanged()

    suspend fun saveDefaultTab(tab: Int) {
        val clamped = tab.coerceIn(0, 2)
        context.dataStore.edit { prefs ->
            prefs[DEFAULT_TAB_V2_KEY] = clamped
            prefs[DEFAULT_TAB_KEY] = clamped
        }
    }


    val themeFlow: kotlinx.coroutines.flow.Flow<com.furay.app.ui.theme.ThemePreference> = context.dataStore.data.map { prefs ->
        com.furay.app.ui.theme.ThemePreference.fromId(prefs[THEME_ID_KEY] ?: 0)
    }.distinctUntilChanged()

    val liquidGlassConfigFlow: kotlinx.coroutines.flow.Flow<com.furay.app.ui.glass.LiquidGlassConfig> =
        context.dataStore.data.map { prefs ->
            com.furay.app.ui.glass.LiquidGlassConfig.decodeJson(prefs[LIQUID_GLASS_CONFIG_KEY])
        }.distinctUntilChanged()

    suspend fun saveLiquidGlassConfig(config: com.furay.app.ui.glass.LiquidGlassConfig) {
        val normalized = config.normalized()
        _liquidGlassConfigState.value = normalized
        context.dataStore.edit { prefs ->
            prefs[LIQUID_GLASS_CONFIG_KEY] = normalized.encodeJson()
        }
    }

    /** 仅更新内存热流用于拖动滑块实时预览，不触发 DataStore 落盘。 */
    fun previewThemeConfig(config: com.furay.app.ui.theme.ThemeConfig) {
        _themeConfigState.value = config.normalized()
    }

    suspend fun saveThemeConfig(config: com.furay.app.ui.theme.ThemeConfig) {
        val normalized = config.normalized()
        _themeConfigState.value = normalized
        val encoded = normalized.encodeJson()
        hasCachedThemeRaw = true
        lastThemeConfigRaw = encoded
        context.dataStore.edit { prefs ->
            prefs[THEME_CONFIG_KEY] = encoded
        }
    }

    suspend fun savePredictiveBackEnabled(enabled: Boolean) {
        _predictiveBackEnabledState.value = enabled
        context.dataStore.edit { prefs ->
            prefs[PREDICTIVE_BACK_KEY] = enabled
        }
    }

    /**
     * Gallery view mode with legacy-key migration: until the new key is first
     * written, falls back to `is_grid` (true → GRID, false → LIST; MASONRY had
     * no legacy value). The old key is never deleted, so a downgrade keeps
     * working.
     */
    val viewModeFlow: kotlinx.coroutines.flow.Flow<com.furay.app.data.model.GalleryViewMode> =
        context.dataStore.data.map { prefs ->
            val stored = prefs[VIEW_MODE_KEY]
            if (stored != null) {
                com.furay.app.data.model.GalleryViewMode.fromId(stored)
            } else if (prefs[IS_GRID_KEY] == false) {
                com.furay.app.data.model.GalleryViewMode.LIST
            } else {
                com.furay.app.data.model.GalleryViewMode.GRID
            }
        }.distinctUntilChanged()

    suspend fun saveViewMode(mode: com.furay.app.data.model.GalleryViewMode) {
        _viewModeState.value = mode
        context.dataStore.edit { prefs ->
            prefs[VIEW_MODE_KEY] = mode.name
        }
    }

    /**
     * 下载页视图模式（与画廊共用 GalleryViewMode 三态）。旧键迁移：本键未写过时
     * 回落 is_grid（true → GRID，false → LIST）；下载页自此不再写 is_grid，
     * 画廊的旧键迁移语义不受下载页切换影响。
     */
    val downloadsViewModeFlow: kotlinx.coroutines.flow.Flow<com.furay.app.data.model.GalleryViewMode> =
        context.dataStore.data.map { prefs ->
            val stored = prefs[DOWNLOADS_VIEW_MODE_KEY]
            if (stored != null) {
                com.furay.app.data.model.GalleryViewMode.fromId(stored)
            } else if (prefs[IS_GRID_KEY] == false) {
                com.furay.app.data.model.GalleryViewMode.LIST
            } else {
                com.furay.app.data.model.GalleryViewMode.GRID
            }
        }.distinctUntilChanged()

    suspend fun saveDownloadsViewMode(mode: com.furay.app.data.model.GalleryViewMode) {
        _downloadsViewModeState.value = mode
        context.dataStore.edit { prefs ->
            prefs[DOWNLOADS_VIEW_MODE_KEY] = mode.name
        }
    }

    /**
     * 画廊网格列数：0 = 按屏宽自适应（GridCells.Adaptive），2..5 = 固定列数。
     * 默认 2，与历史上写死的 Fixed(2) 保持一致。
     */
    val gridColumnsFlow: kotlinx.coroutines.flow.Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[GRID_COLUMNS_KEY] ?: 2
    }.distinctUntilChanged()

    suspend fun saveGridColumns(count: Int) {
        _gridColumnsState.value = count
        context.dataStore.edit { prefs ->
            prefs[GRID_COLUMNS_KEY] = count
        }
    }

    /**
     * 画廊缩略图标题显示开关（顶栏 'T' 图标）：全局生效——首页各画廊列表与
     * “我的”页收藏/历史栏目共用同一份，切换一处处处同步。
     */
    val cardTitlesFlow: kotlinx.coroutines.flow.Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[CARD_TITLES_KEY] ?: true
    }.distinctUntilChanged()

    suspend fun saveCardTitles(show: Boolean) {
        _cardTitlesState.value = show
        context.dataStore.edit { prefs ->
            prefs[CARD_TITLES_KEY] = show
        }
    }

    /** 画廊浏览风格配置（经典 / Twitter，支持全局或按页面多选）。 */
    val galleryStyleConfigFlow: kotlinx.coroutines.flow.Flow<com.furay.app.data.model.GalleryStyleConfig> =
        context.dataStore.data.map { prefs ->
            com.furay.app.data.model.GalleryStyleConfig.decodeJson(prefs[GALLERY_STYLE_CONFIG_KEY])
        }.distinctUntilChanged()

    suspend fun saveGalleryStyleConfig(config: com.furay.app.data.model.GalleryStyleConfig) {
        val clean = config.normalized()
        val encoded = clean.encodeJson()
        hasCachedGalleryStyleRaw = true
        lastGalleryStyleRaw = encoded
        _galleryStyleConfigState.value = clean
        context.dataStore.edit { prefs ->
            prefs[GALLERY_STYLE_CONFIG_KEY] = encoded
        }
    }

    /** 关注列表排序方式："default" / "recently_viewed"。 */
    val watchlistSortModeFlow: kotlinx.coroutines.flow.Flow<String> = context.dataStore.data.map { prefs ->
        prefs[WATCHLIST_SORT_MODE_KEY] ?: "default"
    }.distinctUntilChanged()

    suspend fun saveWatchlistSortMode(mode: String) {
        val normalized = if (mode == "recently_viewed") "recently_viewed" else "default"
        context.dataStore.edit { prefs ->
            prefs[WATCHLIST_SORT_MODE_KEY] = normalized
        }
    }

    /** 文字缩放倍率：1.0 = 跟随系统（默认），其余档位乘在系统 fontScale 之上。 */
    val textScaleFlow: kotlinx.coroutines.flow.Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[TEXT_SCALE_KEY] ?: 1f
    }.distinctUntilChanged()

    suspend fun saveTextScale(scale: Float) {
        context.dataStore.edit { prefs ->
            prefs[TEXT_SCALE_KEY] = scale
        }
    }

    /** 滚动时自动隐藏顶/底栏（默认开）。 */
    val hideBarsOnScrollFlow: kotlinx.coroutines.flow.Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[HIDE_BARS_KEY] ?: true
    }.distinctUntilChanged()

    suspend fun saveHideBarsOnScroll(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[HIDE_BARS_KEY] = enabled
        }
    }

    /** 隐藏悬浮底栏的文字说明，仅保留图标（默认关）。 */
    val hideBottomBarLabelsFlow: kotlinx.coroutines.flow.Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[HIDE_BOTTOM_BAR_LABELS_KEY] ?: false
    }.distinctUntilChanged()

    suspend fun saveHideBottomBarLabels(enabled: Boolean) {
        _hideBottomBarLabelsState.value = enabled
        context.dataStore.edit { prefs ->
            prefs[HIDE_BOTTOM_BAR_LABELS_KEY] = enabled
        }
    }

    /** 画廊翻至页面底部时自动无缝衔接下一页（默认关）。 */
    val autoAppendNextPageFlow: kotlinx.coroutines.flow.Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[AUTO_APPEND_NEXT_PAGE_KEY] ?: false
    }.distinctUntilChanged()

    suspend fun saveAutoAppendNextPage(enabled: Boolean) {
        _autoAppendNextPageState.value = enabled
        context.dataStore.edit { prefs ->
            prefs[AUTO_APPEND_NEXT_PAGE_KEY] = enabled
        }
    }

    /**
     * 画廊最后浏览位置：galleryKey → 首个可见条目的下标。
     * 与用户备注共用同一套 Map<String,String> JSON 编解码（同一个序列化器）。
     */
    val scrollPositionsFlow: kotlinx.coroutines.flow.Flow<Map<String, String>> =
        context.dataStore.data.map { prefs -> decodeUserNotes(prefs[SCROLL_POSITIONS_KEY]) }.distinctUntilChanged()

    suspend fun saveScrollPosition(galleryKey: String, index: Int) {
        saveScrollAnchor(galleryKey, com.furay.app.data.model.GalleryScrollAnchor(index = index.coerceAtLeast(0)))
    }

    suspend fun saveScrollAnchor(galleryKey: String, anchor: com.furay.app.data.model.GalleryScrollAnchor) {
        val encoded = anchor.encode()
        _scrollPositionsState.value = _scrollPositionsState.value + (galleryKey to encoded)
        context.dataStore.edit { prefs ->
            val current = decodeUserNotes(prefs[SCROLL_POSITIONS_KEY]).toMutableMap()
            current[galleryKey] = encoded
            prefs[SCROLL_POSITIONS_KEY] = json.encodeToString(userNotesSerializer, current)
        }
    }

    suspend fun clearScrollPositions() {
        _scrollPositionsState.value = emptyMap()
        context.dataStore.edit { prefs -> prefs[SCROLL_POSITIONS_KEY] = "" }
    }

    /** 记住最后浏览的时间线位置（默认开）。关闭后不再写入/恢复各画廊位置。 */
    val rememberTimelinePositionFlow: kotlinx.coroutines.flow.Flow<Boolean> =
        context.dataStore.data.map { prefs -> prefs[REMEMBER_TIMELINE_KEY] ?: true }.distinctUntilChanged()

    suspend fun saveRememberTimelinePosition(enabled: Boolean) {
        _rememberTimelinePositionState.value = enabled
        context.dataStore.edit { prefs -> prefs[REMEMBER_TIMELINE_KEY] = enabled }
    }

    /** 剪贴板链接识别（回前台检测 FA 链接并询问跳转；默认开）。 */
    val clipboardLinkEnabledFlow: kotlinx.coroutines.flow.Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[CLIPBOARD_LINK_KEY] ?: true
    }.distinctUntilChanged()

    suspend fun saveClipboardLinkEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[CLIPBOARD_LINK_KEY] = enabled
        }
    }

    /**
     * 「收藏下载全都要」（默认关）：开启后任何收藏动作（单件/批量）自动触发
     * 该作品的下载，收藏与下载一步到位；取消收藏不回滚下载（文件是本地资产）。
     */
    val favoriteDownloadAllFlow: kotlinx.coroutines.flow.Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[FAVORITE_DOWNLOAD_ALL_KEY] ?: false
    }.distinctUntilChanged()

    suspend fun saveFavoriteDownloadAll(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[FAVORITE_DOWNLOAD_ALL_KEY] = enabled
        }
    }

    /** 个性化推荐「猜你喜欢」总开关（默认开）：纯本地在设备端计算，不上传任何偏好数据。 */
    val personalizedRecommendationsFlow: kotlinx.coroutines.flow.Flow<Boolean> =
        context.dataStore.data.map { prefs ->
            prefs[PERSONALIZED_RECOMMENDATIONS_KEY] ?: true
        }.distinctUntilChanged()

    suspend fun savePersonalizedRecommendations(enabled: Boolean) {
        _personalizedRecommendationsState.value = enabled
        context.dataStore.edit { prefs ->
            prefs[PERSONALIZED_RECOMMENDATIONS_KEY] = enabled
        }
    }

    /** 日志记录级别（AppLog.Level 名字；默认 INFO）。设置页五档选择持久化。 */
    val logLevelFlow: kotlinx.coroutines.flow.Flow<String> = context.dataStore.data.map { prefs ->
        prefs[LOG_LEVEL_KEY] ?: "INFO"
    }.distinctUntilChanged()

    suspend fun saveLogLevel(name: String) {
        context.dataStore.edit { prefs ->
            prefs[LOG_LEVEL_KEY] = name
        }
    }

    /**
     * 缩略图档位（DynamicThumbnail.TIER_AUTO = 自动；其余 = 强制像素档位）。
     * 旧值迁移：早期 1=省流量/2=高清 两档映射到 300/600，语义等价。
     */
    val thumbnailQualityFlow: kotlinx.coroutines.flow.Flow<Int> = context.dataStore.data.map { prefs ->
        when (val stored = prefs[THUMBNAIL_QUALITY_KEY]) {
            null -> DynamicThumbnail.TIER_AUTO
            1 -> 300
            2 -> 600
            320 -> 300
            else -> stored
        }
    }.distinctUntilChanged()

    suspend fun saveThumbnailQuality(quality: Int) {
        context.dataStore.edit { prefs ->
            prefs[THUMBNAIL_QUALITY_KEY] = quality
        }
    }

    /**
     * 详情页布局：auto = 屏宽 ≥600dp（平板/横屏）自动左图右文双栏；
     * single / dual 强制指定。
     */
    val detailLayoutFlow: kotlinx.coroutines.flow.Flow<String> = context.dataStore.data.map { prefs ->
        prefs[DETAIL_LAYOUT_KEY] ?: DETAIL_LAYOUT_AUTO
    }.distinctUntilChanged()

    suspend fun saveDetailLayout(layout: String) {
        context.dataStore.edit { prefs ->
            prefs[DETAIL_LAYOUT_KEY] =
                if (layout == DETAIL_LAYOUT_SINGLE || layout == DETAIL_LAYOUT_DUAL) layout else DETAIL_LAYOUT_AUTO
        }
    }

    /**
     * 双栏比例：左栏主图宽度占比（%），设置里滑杆自由调节（吸附 5% 步进），
     * 右栏信息 = 100 − 该值。
     */
    val detailSplitFlow: kotlinx.coroutines.flow.Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[DETAIL_SPLIT_KEY] ?: DETAIL_SPLIT_DEFAULT
    }.distinctUntilChanged()

    suspend fun saveDetailSplit(percent: Int) {
        context.dataStore.edit { prefs ->
            prefs[DETAIL_SPLIT_KEY] = percent.coerceIn(DETAIL_SPLIT_MIN, DETAIL_SPLIT_MAX)
        }
    }

    /**
     * 关注/粉丝用户卡片的背景图来源：banner = 资料页横幅（原行为）；
     * latest_thumb = 该用户最新作品的缩略图（分辨率仍走缩略图档位协商）。
     * 只影响列表卡片，用户主页顶部的横幅不受牵连。
     */
    val watchlistBannerSourceFlow: kotlinx.coroutines.flow.Flow<String> = context.dataStore.data.map { prefs ->
        prefs[WATCHLIST_BANNER_SOURCE_KEY] ?: WATCHLIST_BANNER_SOURCE_BANNER
    }.distinctUntilChanged()

    suspend fun saveWatchlistBannerSource(source: String) {
        context.dataStore.edit { prefs ->
            prefs[WATCHLIST_BANNER_SOURCE_KEY] =
                if (source == WATCHLIST_BANNER_SOURCE_LATEST) source else WATCHLIST_BANNER_SOURCE_BANNER
        }
    }

    /** 关注卡片背景的高斯模糊半径（dp，0 = 清晰不模糊）。 */
    val watchlistBannerBlurFlow: kotlinx.coroutines.flow.Flow<Float> = context.dataStore.data.map { prefs ->
        prefs[WATCHLIST_BANNER_BLUR_KEY] ?: 0f
    }.distinctUntilChanged()

    suspend fun saveWatchlistBannerBlur(dp: Float) {
        context.dataStore.edit { prefs ->
            prefs[WATCHLIST_BANNER_BLUR_KEY] = dp.coerceIn(0f, WATCHLIST_BANNER_BLUR_MAX)
        }
    }

    /**
     * 用户本地备注：username(小写) → 备注。纯本地数据，不与站点交互；
     * 存空串 = 清除。坏 JSON 视为无备注重来。
     */
    val userNotesFlow: kotlinx.coroutines.flow.Flow<Map<String, String>> = context.dataStore.data.map { prefs ->
        decodeUserNotes(prefs[USER_NOTES_KEY])
    }.distinctUntilChanged()

    suspend fun saveUserNote(username: String, note: String) {
        context.dataStore.edit { prefs ->
            val current = decodeUserNotes(prefs[USER_NOTES_KEY]).toMutableMap()
            if (note.isBlank()) current.remove(username.lowercase()) else current[username.lowercase()] = note
            prefs[USER_NOTES_KEY] =
                if (current.isEmpty()) "" else json.encodeToString(userNotesSerializer, current)
        }
    }

    private fun decodeUserNotes(raw: String?): Map<String, String> {
        if (raw.isNullOrEmpty()) return emptyMap()
        return runCatching { json.decodeFromString(userNotesSerializer, raw) }.getOrDefault(emptyMap())
    }

    val appIconFlow: kotlinx.coroutines.flow.Flow<com.furay.app.ui.theme.AppIcon> = context.dataStore.data.map { prefs ->
        com.furay.app.ui.theme.AppIcon.fromId(prefs[APP_ICON_KEY] ?: "dark")
    }.distinctUntilChanged()

    suspend fun saveAppIcon(icon: com.furay.app.ui.theme.AppIcon) {
        context.dataStore.edit { prefs -> prefs[APP_ICON_KEY] = icon.id }
    }

    suspend fun saveTheme(themeId: Int) {
        context.dataStore.edit { prefs -> prefs[THEME_ID_KEY] = themeId }
    }

    suspend fun loadRecentSearches(): List<String> {
        val prefs = context.dataStore.data.first()
        val raw = prefs[RECENT_SEARCHES_KEY] ?: ""
        return if (raw.isNotEmpty()) raw.split("|||").filter { it.isNotEmpty() } else emptyList()
    }

    // --- Content Filters ---

    val mutedWordsFlow: kotlinx.coroutines.flow.Flow<List<String>> = context.dataStore.data.map { prefs ->
        val raw = prefs[MUTED_WORDS_KEY] ?: ""
        if (raw.isNotEmpty()) raw.split("|||") else emptyList()
    }.distinctUntilChanged()

    val blockedArtistsFlow: kotlinx.coroutines.flow.Flow<List<String>> = context.dataStore.data.map { prefs ->
        val raw = prefs[BLOCKED_ARTISTS_KEY] ?: ""
        if (raw.isNotEmpty()) raw.split("|||") else emptyList()
    }.distinctUntilChanged()

    suspend fun saveMutedWords(words: List<String>) {
        context.dataStore.edit { prefs -> prefs[MUTED_WORDS_KEY] = words.joinToString("|||") }
    }

    val nsfwEnabledFlow: kotlinx.coroutines.flow.Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[NSFW_ENABLED_KEY] ?: true
    }.distinctUntilChanged()

    suspend fun saveNsfwEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[NSFW_ENABLED_KEY] = enabled }
    }

    val downloadFolderFlow: kotlinx.coroutines.flow.Flow<String> = context.dataStore.data.map { prefs ->
        normalizeDownloadFolder(prefs[DOWNLOAD_FOLDER_KEY] ?: "")
    }.distinctUntilChanged()

    suspend fun saveDownloadFolder(uriString: String) {
        context.dataStore.edit { prefs ->
            prefs[DOWNLOAD_FOLDER_KEY] = normalizeDownloadFolder(uriString)
        }
    }

    /**
     * 自定义下载文件名命名模板（支持 `/` 分级子文件夹与 `{title}`/`{id}`/`{author}` 等占位符）。
     * 默认 `{title}_{id}`，与旧版命名完全兼容。
     */
    val downloadFilenameTemplateFlow: kotlinx.coroutines.flow.Flow<String> = context.dataStore.data.map { prefs ->
        prefs[DOWNLOAD_FILENAME_TEMPLATE_KEY]
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: com.furay.app.data.download.DownloadFilenameTemplate.DEFAULT_TEMPLATE
    }.distinctUntilChanged()

    suspend fun saveDownloadFilenameTemplate(template: String) {
        val cleaned = template.trim()
            .ifEmpty { com.furay.app.data.download.DownloadFilenameTemplate.DEFAULT_TEMPLATE }
        context.dataStore.edit { prefs ->
            prefs[DOWNLOAD_FILENAME_TEMPLATE_KEY] = cleaned
        }
    }

    /**
     * 下载媒体时是否写入元数据（作者 `作者昵称@用户名`、上传日期、作品简介）；默认开启。
     * 音频作品的封面嵌入不受该开关关闭影响（始终自动尝试写入）。
     */
    val downloadWriteMetadataFlow: kotlinx.coroutines.flow.Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[DOWNLOAD_WRITE_METADATA_KEY] ?: true
    }.distinctUntilChanged()

    suspend fun saveDownloadWriteMetadata(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[DOWNLOAD_WRITE_METADATA_KEY] = enabled
        }
    }

    /**
     * 下载方式：copy（默认）= 复制详情页正式载入的文件，所看即所得；
     * original = 下载原图原件（文件更大的原始上传，不受站点展示转码影响）。
     */
    val downloadMethodFlow: kotlinx.coroutines.flow.Flow<String> = context.dataStore.data.map { prefs ->
        prefs[DOWNLOAD_METHOD_KEY] ?: DOWNLOAD_METHOD_COPY
    }.distinctUntilChanged()

    suspend fun saveDownloadMethod(method: String) {
        context.dataStore.edit { prefs ->
            prefs[DOWNLOAD_METHOD_KEY] =
                if (method == DOWNLOAD_METHOD_ORIGINAL) DOWNLOAD_METHOD_ORIGINAL else DOWNLOAD_METHOD_COPY
        }
    }

    /** 详情页画质档位（最长边像素上限；AUTO 跟随显示，ORIGINAL 不限解码尺寸）。 */
    val detailImageQualityFlow: kotlinx.coroutines.flow.Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[DETAIL_IMAGE_QUALITY_KEY] ?: DETAIL_QUALITY_AUTO
    }.distinctUntilChanged()

    suspend fun saveDetailImageQuality(tier: Int) {
        context.dataStore.edit { prefs ->
            prefs[DETAIL_IMAGE_QUALITY_KEY] = when (tier) {
                DETAIL_QUALITY_ORIGINAL -> DETAIL_QUALITY_ORIGINAL
                in DETAIL_QUALITY_TIERS -> tier
                else -> DETAIL_QUALITY_AUTO
            }
        }
    }

    /**
     * 图像重采样插值算法（imageInterpolationFlow）：位图放大/缩小重采样时用的
     * 采样质量档位，映射到 Compose [androidx.compose.ui.graphics.FilterQuality]。
     * 只影响绘制期采样，不额外拉取字节；档位越高放大观感越平滑、GPU 成本越高。
     */
    val imageInterpolationFlow: kotlinx.coroutines.flow.Flow<Int> = context.dataStore.data.map { prefs ->
        val stored = prefs[IMAGE_INTERPOLATION_KEY] ?: IMAGE_INTERPOLATION_AUTO
        if (stored in IMAGE_INTERPOLATION_AUTO..IMAGE_INTERPOLATION_LANCZOS) stored else IMAGE_INTERPOLATION_AUTO
    }.distinctUntilChanged()

    suspend fun saveImageInterpolation(mode: Int) {
        context.dataStore.edit { prefs ->
            prefs[IMAGE_INTERPOLATION_KEY] = mode.coerceIn(IMAGE_INTERPOLATION_AUTO, IMAGE_INTERPOLATION_LANCZOS)
        }
    }

    /**
     * 高保真解码（imageFidelityFlow）：默认关。开启后静态图解码强制 ARGB_8888
     * （禁用 HARDWARE/RGB_565 等有损或不可读回的配置），并按视图物理像素精确
     * 采样（EXACT 精度）——消除降采样带来的细节损失与色带。代价是内存占用上升，
     * 缩略图密集的网格场景建议保持关闭。
     */
    val imageFidelityFlow: kotlinx.coroutines.flow.Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[IMAGE_FIDELITY_KEY] ?: false
    }.distinctUntilChanged()

    suspend fun saveImageFidelity(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[IMAGE_FIDELITY_KEY] = enabled
        }
    }

    /**
     * 高保真解码是否同样应用到缩略图网格（默认关）。只在高保真总开关打开时
     * 有意义：画廊一屏几十张卡片都按 ARGB_8888 + 精确采样解码，内存占用会明显
     * 上升，所以默认只让详情页/查看器吃保真，缩略图按需开启。
     */
    val imageFidelityThumbnailsFlow: kotlinx.coroutines.flow.Flow<Boolean> =
        context.dataStore.data.map { prefs ->
            prefs[IMAGE_FIDELITY_THUMBS_KEY] ?: false
        }.distinctUntilChanged()

    suspend fun saveImageFidelityThumbnails(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[IMAGE_FIDELITY_THUMBS_KEY] = enabled
        }
    }

    /**
     * 下载作品的打开方式（downloadOpenTargetFlow）：默认 system（交给系统相册，
     * 与历史行为一致）；inapp 时点卡片走详情页——那里有完整的无损图像引擎与
     * 缩放查看器，代价是要联网重新解析作品（本地文件不会被使用）。
     */
    val downloadOpenTargetFlow: kotlinx.coroutines.flow.Flow<String> =
        context.dataStore.data.map { prefs ->
            when (prefs[DOWNLOAD_OPEN_TARGET_KEY]) {
                DOWNLOAD_OPEN_INAPP -> DOWNLOAD_OPEN_INAPP
                else -> DOWNLOAD_OPEN_SYSTEM
            }
        }.distinctUntilChanged()

    suspend fun saveDownloadOpenTarget(target: String) {
        context.dataStore.edit { prefs ->
            prefs[DOWNLOAD_OPEN_TARGET_KEY] =
                if (target == DOWNLOAD_OPEN_INAPP) DOWNLOAD_OPEN_INAPP else DOWNLOAD_OPEN_SYSTEM
        }
    }

    // --- Last search filters (JSON in a single key; unknown fields are
    // ignored so adding filter fields never bricks old stored values) ---

    private val filterJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    suspend fun saveSearchFilters(filters: com.furay.app.data.model.SearchFilters) {
        context.dataStore.edit { prefs ->
            // 落盘前收敛：保证磁盘里存的永远是站点合法入参
            prefs[LAST_SEARCH_FILTERS_KEY] = filterJson.encodeToString(
                com.furay.app.data.model.SearchFilters.serializer(),
                filters.normalized()
            )
        }
    }

    suspend fun saveBrowseFilters(filters: com.furay.app.data.model.SearchFilters) {
        context.dataStore.edit { prefs ->
            prefs[LAST_BROWSE_FILTERS_KEY] = filterJson.encodeToString(
                com.furay.app.data.model.SearchFilters.serializer(),
                filters.toBrowseFilters(nsfwEnabled = true)
            )
        }
    }

    /**
     * 完整检索预设（名称 + 查询词 + 筛选快照，JSON 单键，上限由调用方控制）。
     * 新键缺失时回读旧版 quick_presets 纯查询词列表并映射为预设（首次保存后
     * 即走新键，旧键保留不写）。
     */
    val searchPresetsFlow: kotlinx.coroutines.flow.Flow<List<com.furay.app.data.model.SearchPreset>> =
        context.dataStore.data.map { prefs ->
            val raw = prefs[SEARCH_PRESETS_KEY]
            if (raw != null) {
                try {
                    filterJson.decodeFromString(
                        kotlinx.serialization.builtins.ListSerializer(com.furay.app.data.model.SearchPreset.serializer()),
                        raw
                    )
                } catch (_: Exception) {
                    emptyList()
                }
            } else {
                (prefs[QUICK_PRESETS_KEY] ?: "")
                    .split("|||").filter { it.isNotEmpty() }
                    .map { com.furay.app.data.model.SearchPreset(name = it, query = it) }
            }
        }.distinctUntilChanged()

    suspend fun saveSearchPresets(presets: List<com.furay.app.data.model.SearchPreset>) {
        context.dataStore.edit { prefs ->
            prefs[SEARCH_PRESETS_KEY] =
                filterJson.encodeToString(
                    kotlinx.serialization.builtins.ListSerializer(com.furay.app.data.model.SearchPreset.serializer()),
                    presets
                )
        }
    }

    /** 搜索结果视图偏好（紧凑/瀑布流/大图/列表，独立于全局画廊视图）。 */
    val searchViewModeFlow: kotlinx.coroutines.flow.Flow<com.furay.app.data.model.SearchResultView> =
        context.dataStore.data.map { prefs ->
            com.furay.app.data.model.SearchResultView.fromId(prefs[SEARCH_VIEW_MODE_KEY])
        }.distinctUntilChanged()

    suspend fun saveSearchViewMode(mode: com.furay.app.data.model.SearchResultView) {
        _searchViewModeState.value = mode
        context.dataStore.edit { prefs -> prefs[SEARCH_VIEW_MODE_KEY] = mode.id }
    }

    // --- 图片磁盘缓存配额（设置→存储管理；Coil LRU 在配额内自动末尾淘汰） ---

    val imageCacheLimitFlow: kotlinx.coroutines.flow.Flow<Long> = context.dataStore.data.map { prefs ->
        prefs[IMAGE_CACHE_LIMIT_KEY] ?: IMAGE_CACHE_LIMIT_DEFAULT
    }.distinctUntilChanged()

    suspend fun saveImageCacheLimit(bytes: Long) {
        val valid = bytes == IMAGE_CACHE_LIMIT_DEFAULT || bytes in IMAGE_CACHE_LIMIT_CHOICES
        context.dataStore.edit { prefs ->
            prefs[IMAGE_CACHE_LIMIT_KEY] = if (valid) bytes else IMAGE_CACHE_LIMIT_DEFAULT
        }
    }

    // --- 画廊预加载页数与浮窗折叠偏好（跨重启持久化） ---

    val preloadPageCountFlow: kotlinx.coroutines.flow.Flow<Int> = context.dataStore.data.map { prefs ->
        com.furay.app.data.model.GalleryPaginationLogic.clampPreloadPageCount(
            prefs[PRELOAD_PAGE_COUNT_KEY] ?: com.furay.app.data.model.GalleryPaginationLogic.DEFAULT_PRELOAD_PAGES
        )
    }.distinctUntilChanged()

    suspend fun savePreloadPageCount(count: Int) {
        val clamped = com.furay.app.data.model.GalleryPaginationLogic.clampPreloadPageCount(count)
        context.dataStore.edit { prefs -> prefs[PRELOAD_PAGE_COUNT_KEY] = clamped }
    }

    val galleryPagerCollapsedFlow: kotlinx.coroutines.flow.Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[GALLERY_PAGER_COLLAPSED_KEY] ?: true
    }.distinctUntilChanged()

    suspend fun saveGalleryPagerCollapsed(collapsed: Boolean) {
        context.dataStore.edit { prefs -> prefs[GALLERY_PAGER_COLLAPSED_KEY] = collapsed }
    }

    val galleryPagerOffsetFlow: kotlinx.coroutines.flow.Flow<Pair<Float, Float>> = context.dataStore.data.map { prefs ->
        val x = prefs[GALLERY_PAGER_OFFSET_X_KEY] ?: -12f
        val y = prefs[GALLERY_PAGER_OFFSET_Y_KEY] ?: 172f
        x to y
    }.distinctUntilChanged()

    suspend fun saveGalleryPagerOffset(xDp: Float, yDp: Float) {
        context.dataStore.edit { prefs ->
            prefs[GALLERY_PAGER_OFFSET_X_KEY] = xDp
            prefs[GALLERY_PAGER_OFFSET_Y_KEY] = yDp
        }
    }

    // --- 站点今日横幅（启动页展示；URL 当日有效，隔日重取） ---

    suspend fun loadSiteBanner(): String? {
        val prefs = context.dataStore.data.first()
        val url = prefs[SITE_BANNER_URL_KEY] ?: return null
        val date = prefs[SITE_BANNER_DATE_KEY] ?: return null
        return if (date == todayStamp()) url else null
    }

    suspend fun saveSiteBanner(url: String) {
        context.dataStore.edit { prefs ->
            prefs[SITE_BANNER_URL_KEY] = url
            prefs[SITE_BANNER_DATE_KEY] = todayStamp()
        }
    }

    /** 当日缓存未命中时抓首页解析 site-banner；失败返回 null（静默降级）。 */
    suspend fun refreshSiteBanner(): String? {
        val url = FurAffinityScraper.fetchSiteBannerUrl() ?: return null
        saveSiteBanner(url)
        return url
    }

    /** 无视当日时效返回最近一次缓存的横幅 URL（关闭联网刷新时的离线展示）。 */
    suspend fun loadSiteBannerCached(): String? =
        context.dataStore.data.first()[SITE_BANNER_URL_KEY]?.takeIf { it.isNotBlank() }

    // --- 启动页横幅展示策略（外观设置；横幅本身完整显示不裁切） ---

    /** 启动页是否联网刷新今日横幅；关闭则仅用本地缓存（可为隔日旧图），零流量 */
    val splashBannerRefreshFlow: kotlinx.coroutines.flow.Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[SPLASH_BANNER_REFRESH_KEY] ?: true
    }.distinctUntilChanged()

    /** 横屏时横幅位置：true = 顶部 / false = 底部 */
    val splashBannerLandscapeTopFlow: kotlinx.coroutines.flow.Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[SPLASH_BANNER_LANDSCAPE_TOP_KEY] ?: true
    }.distinctUntilChanged()

    /** 竖屏时横幅旋转 90° 贴边：true = 右缘 / false = 左缘 */
    val splashBannerPortraitRightFlow: kotlinx.coroutines.flow.Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[SPLASH_BANNER_PORTRAIT_RIGHT_KEY] ?: false
    }.distinctUntilChanged()

    suspend fun saveSplashBannerRefresh(v: Boolean) {
        context.dataStore.edit { prefs -> prefs[SPLASH_BANNER_REFRESH_KEY] = v }
    }

    suspend fun saveSplashBannerLandscapeTop(v: Boolean) {
        context.dataStore.edit { prefs -> prefs[SPLASH_BANNER_LANDSCAPE_TOP_KEY] = v }
    }

    suspend fun saveSplashBannerPortraitRight(v: Boolean) {
        context.dataStore.edit { prefs -> prefs[SPLASH_BANNER_PORTRAIT_RIGHT_KEY] = v }
    }

    private fun todayStamp(): String =
        java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)

    suspend fun loadLastSearchFilters(): com.furay.app.data.model.SearchFilters? {
        val prefs = context.dataStore.data.first()
        val raw = prefs[LAST_SEARCH_FILTERS_KEY] ?: return null
        return try {
            // 读回时同样收敛：旧版本可能存过已废弃的枚举/id（键结构未知字段本就
            // 被 ignoreUnknownKeys 丢掉，但枚举值是合法 JSON，必须逐字段校验）
            filterJson.decodeFromString(com.furay.app.data.model.SearchFilters.serializer(), raw)
                .normalized()
        } catch (_: Exception) {
            null
        }
    }

    suspend fun loadLastBrowseFilters(): com.furay.app.data.model.SearchFilters? {
        val prefs = context.dataStore.data.first()
        val raw = prefs[LAST_BROWSE_FILTERS_KEY] ?: return null
        return try {
            filterJson.decodeFromString(com.furay.app.data.model.SearchFilters.serializer(), raw)
                .toBrowseFilters(nsfwEnabled = true)
        } catch (_: Exception) {
            null
        }
    }

    // --- JSON 设置备份导出 / 导入（不含 Cookie、账号、缓存与浏览历史） ---

    suspend fun exportSettingsBackupParts(): com.furay.app.data.model.SettingsBackup {
        val prefs = context.dataStore.data.first()
        val storedView = prefs[VIEW_MODE_KEY]
        val viewMode = when {
            storedView != null -> com.furay.app.data.model.GalleryViewMode.fromId(storedView)
            prefs[IS_GRID_KEY] == false -> com.furay.app.data.model.GalleryViewMode.LIST
            else -> com.furay.app.data.model.GalleryViewMode.GRID
        }
        val storedDlView = prefs[DOWNLOADS_VIEW_MODE_KEY]
        val downloadsViewMode = when {
            storedDlView != null -> com.furay.app.data.model.GalleryViewMode.fromId(storedDlView)
            prefs[IS_GRID_KEY] == false -> com.furay.app.data.model.GalleryViewMode.LIST
            else -> com.furay.app.data.model.GalleryViewMode.GRID
        }
        val thumbQuality = when (val stored = prefs[THUMBNAIL_QUALITY_KEY]) {
            null -> DynamicThumbnail.TIER_AUTO
            1 -> 300
            2 -> 600
            320 -> 300
            else -> stored
        }
        val mutedWords = (prefs[MUTED_WORDS_KEY] ?: "")
            .split("|||")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val blockedArtists = (prefs[BLOCKED_ARTISTS_KEY] ?: "")
            .split("|||")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val presets = prefs[SEARCH_PRESETS_KEY]?.let { raw ->
            try {
                filterJson.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(com.furay.app.data.model.SearchPreset.serializer()),
                    raw
                )
            } catch (_: Exception) {
                emptyList()
            }
        } ?: (prefs[QUICK_PRESETS_KEY] ?: "")
            .split("|||")
            .filter { it.isNotEmpty() }
            .map { com.furay.app.data.model.SearchPreset(name = it, query = it) }

        return com.furay.app.data.model.SettingsBackup(
            appearance = com.furay.app.data.model.AppearanceSettingsBackup(
                themeId = prefs[THEME_ID_KEY] ?: 0,
                textScale = prefs[TEXT_SCALE_KEY] ?: 1.0f,
                liquidGlass = com.furay.app.ui.glass.LiquidGlassConfig.decodeJson(prefs[LIQUID_GLASS_CONFIG_KEY]),
                themeConfig = com.furay.app.ui.theme.ThemeConfig.decodeJson(prefs[THEME_CONFIG_KEY]).forBackup(),
                splashBannerRefresh = prefs[SPLASH_BANNER_REFRESH_KEY] ?: true,
                splashBannerLandscapeTop = prefs[SPLASH_BANNER_LANDSCAPE_TOP_KEY] ?: true,
                splashBannerPortraitRight = prefs[SPLASH_BANNER_PORTRAIT_RIGHT_KEY] ?: false
            ),
            browsing = com.furay.app.data.model.BrowsingSettingsBackup(
                defaultTab = prefs[DEFAULT_TAB_KEY] ?: 0,
                viewMode = viewMode.name,
                downloadsViewMode = downloadsViewMode.name,
                searchViewMode = com.furay.app.data.model.SearchResultView.fromId(prefs[SEARCH_VIEW_MODE_KEY]).id,
                gridColumns = prefs[GRID_COLUMNS_KEY] ?: 2,
                cardTitles = prefs[CARD_TITLES_KEY] ?: true,
                hideBarsOnScroll = prefs[HIDE_BARS_KEY] ?: true,
                hideBottomBarLabels = prefs[HIDE_BOTTOM_BAR_LABELS_KEY] ?: false,
                autoAppendNextPage = prefs[AUTO_APPEND_NEXT_PAGE_KEY] ?: false,
                rememberTimelinePosition = prefs[REMEMBER_TIMELINE_KEY] ?: true,
                detailLayout = prefs[DETAIL_LAYOUT_KEY] ?: DETAIL_LAYOUT_AUTO,
                detailSplitPercent = prefs[DETAIL_SPLIT_KEY] ?: DETAIL_SPLIT_DEFAULT,
                watchlistBannerSource = prefs[WATCHLIST_BANNER_SOURCE_KEY] ?: WATCHLIST_BANNER_SOURCE_BANNER,
                watchlistBannerBlurDp = prefs[WATCHLIST_BANNER_BLUR_KEY] ?: 0f,
                watchlistSortMode = prefs[WATCHLIST_SORT_MODE_KEY] ?: "default",
                galleryPreloadPageCount = com.furay.app.data.model.GalleryPaginationLogic.clampPreloadPageCount(
                    prefs[PRELOAD_PAGE_COUNT_KEY] ?: com.furay.app.data.model.GalleryPaginationLogic.DEFAULT_PRELOAD_PAGES
                ),
                galleryPagerCollapsed = prefs[GALLERY_PAGER_COLLAPSED_KEY] ?: true,
                galleryPagerOffsetXDp = prefs[GALLERY_PAGER_OFFSET_X_KEY] ?: -12f,
                galleryPagerOffsetYDp = prefs[GALLERY_PAGER_OFFSET_Y_KEY] ?: 172f,
                galleryStyle = com.furay.app.data.model.GalleryStyleConfig.decodeJson(prefs[GALLERY_STYLE_CONFIG_KEY])
            ),
            image = com.furay.app.data.model.ImageSettingsBackup(
                thumbnailQuality = thumbQuality,
                detailImageQuality = prefs[DETAIL_IMAGE_QUALITY_KEY] ?: DETAIL_QUALITY_AUTO,
                imageInterpolation = prefs[IMAGE_INTERPOLATION_KEY] ?: IMAGE_INTERPOLATION_AUTO,
                imageFidelity = prefs[IMAGE_FIDELITY_KEY] ?: false,
                imageFidelityThumbnails = prefs[IMAGE_FIDELITY_THUMBS_KEY] ?: false,
                imageCacheLimitBytes = prefs[IMAGE_CACHE_LIMIT_KEY] ?: IMAGE_CACHE_LIMIT_DEFAULT
            ),
            downloads = com.furay.app.data.model.DownloadSettingsBackup(
                downloadFolder = normalizeDownloadFolder(prefs[DOWNLOAD_FOLDER_KEY] ?: ""),
                downloadMethod = prefs[DOWNLOAD_METHOD_KEY] ?: DOWNLOAD_METHOD_COPY,
                downloadFilenameTemplate = prefs[DOWNLOAD_FILENAME_TEMPLATE_KEY]
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: com.furay.app.data.download.DownloadFilenameTemplate.DEFAULT_TEMPLATE,
                downloadWriteMetadata = prefs[DOWNLOAD_WRITE_METADATA_KEY] ?: true,
                downloadOpenTarget = when (prefs[DOWNLOAD_OPEN_TARGET_KEY]) {
                    DOWNLOAD_OPEN_INAPP -> DOWNLOAD_OPEN_INAPP
                    else -> DOWNLOAD_OPEN_SYSTEM
                },
                favoriteDownloadAll = prefs[FAVORITE_DOWNLOAD_ALL_KEY] ?: false
            ),
            filters = com.furay.app.data.model.FilterSettingsBackup(
                nsfwEnabled = prefs[NSFW_ENABLED_KEY] ?: true,
                mutedWords = mutedWords,
                blockedArtists = blockedArtists
            ),
            behavior = com.furay.app.data.model.BehaviorSettingsBackup(
                personalizedRecommendations = prefs[PERSONALIZED_RECOMMENDATIONS_KEY] ?: true,
                clipboardLinkEnabled = prefs[CLIPBOARD_LINK_KEY] ?: true,
                predictiveBackEnabled = prefs[PREDICTIVE_BACK_KEY] ?: true,
                logLevelName = prefs[LOG_LEVEL_KEY] ?: "INFO"
            ),
            searchPresets = presets,
            userNotes = decodeUserNotes(prefs[USER_NOTES_KEY])
        )
    }

    suspend fun importSettingsBackupParts(backup: com.furay.app.data.model.SettingsBackup) {
        val clean = backup.normalized()
        context.dataStore.edit { prefs ->
            clean.appearance?.let { a ->
                prefs[THEME_ID_KEY] = a.themeId
                prefs[TEXT_SCALE_KEY] = a.textScale
                prefs[LIQUID_GLASS_CONFIG_KEY] = a.liquidGlass.encodeJson()
                prefs[THEME_CONFIG_KEY] = a.themeConfig.forBackup().encodeJson()
                prefs[SPLASH_BANNER_REFRESH_KEY] = a.splashBannerRefresh
                prefs[SPLASH_BANNER_LANDSCAPE_TOP_KEY] = a.splashBannerLandscapeTop
                prefs[SPLASH_BANNER_PORTRAIT_RIGHT_KEY] = a.splashBannerPortraitRight
            }
            clean.browsing?.let { b ->
                prefs[DEFAULT_TAB_KEY] = b.defaultTab
                prefs[VIEW_MODE_KEY] = b.viewMode
                prefs[DOWNLOADS_VIEW_MODE_KEY] = b.downloadsViewMode
                prefs[SEARCH_VIEW_MODE_KEY] = b.searchViewMode
                prefs[GRID_COLUMNS_KEY] = b.gridColumns
                prefs[CARD_TITLES_KEY] = b.cardTitles
                prefs[HIDE_BARS_KEY] = b.hideBarsOnScroll
                prefs[HIDE_BOTTOM_BAR_LABELS_KEY] = b.hideBottomBarLabels
                prefs[AUTO_APPEND_NEXT_PAGE_KEY] = b.autoAppendNextPage
                prefs[REMEMBER_TIMELINE_KEY] = b.rememberTimelinePosition
                prefs[DETAIL_LAYOUT_KEY] = b.detailLayout
                prefs[DETAIL_SPLIT_KEY] = b.detailSplitPercent
                prefs[WATCHLIST_BANNER_SOURCE_KEY] = b.watchlistBannerSource
                prefs[WATCHLIST_BANNER_BLUR_KEY] = b.watchlistBannerBlurDp
                prefs[WATCHLIST_SORT_MODE_KEY] = b.watchlistSortMode
                prefs[PRELOAD_PAGE_COUNT_KEY] = b.galleryPreloadPageCount
                prefs[GALLERY_PAGER_COLLAPSED_KEY] = b.galleryPagerCollapsed
                prefs[GALLERY_PAGER_OFFSET_X_KEY] = b.galleryPagerOffsetXDp
                prefs[GALLERY_PAGER_OFFSET_Y_KEY] = b.galleryPagerOffsetYDp
                prefs[GALLERY_STYLE_CONFIG_KEY] = b.galleryStyle.normalized().encodeJson()
            }
            clean.image?.let { img ->
                prefs[THUMBNAIL_QUALITY_KEY] = img.thumbnailQuality
                prefs[DETAIL_IMAGE_QUALITY_KEY] = img.detailImageQuality
                prefs[IMAGE_INTERPOLATION_KEY] = img.imageInterpolation
                prefs[IMAGE_FIDELITY_KEY] = img.imageFidelity
                prefs[IMAGE_FIDELITY_THUMBS_KEY] = img.imageFidelityThumbnails
                prefs[IMAGE_CACHE_LIMIT_KEY] = img.imageCacheLimitBytes
            }
            clean.downloads?.let { dl ->
                prefs[DOWNLOAD_FOLDER_KEY] = normalizeDownloadFolder(dl.downloadFolder)
                prefs[DOWNLOAD_METHOD_KEY] = dl.downloadMethod
                prefs[DOWNLOAD_FILENAME_TEMPLATE_KEY] = dl.downloadFilenameTemplate
                prefs[DOWNLOAD_WRITE_METADATA_KEY] = dl.downloadWriteMetadata
                prefs[DOWNLOAD_OPEN_TARGET_KEY] = dl.downloadOpenTarget
                prefs[FAVORITE_DOWNLOAD_ALL_KEY] = dl.favoriteDownloadAll
            }
            clean.filters?.let { f ->
                prefs[NSFW_ENABLED_KEY] = f.nsfwEnabled
                prefs[MUTED_WORDS_KEY] = f.mutedWords.joinToString("|||")
                prefs[BLOCKED_ARTISTS_KEY] = f.blockedArtists.joinToString("|||")
            }
            clean.behavior?.let { beh ->
                prefs[PERSONALIZED_RECOMMENDATIONS_KEY] = beh.personalizedRecommendations
                prefs[CLIPBOARD_LINK_KEY] = beh.clipboardLinkEnabled
                prefs[PREDICTIVE_BACK_KEY] = beh.predictiveBackEnabled
                prefs[LOG_LEVEL_KEY] = beh.logLevelName
            }
            clean.searchPresets?.let { presets ->
                prefs[SEARCH_PRESETS_KEY] = filterJson.encodeToString(
                    kotlinx.serialization.builtins.ListSerializer(com.furay.app.data.model.SearchPreset.serializer()),
                    presets
                )
            }
            clean.userNotes?.let { notes ->
                prefs[USER_NOTES_KEY] = if (notes.isEmpty()) "" else json.encodeToString(userNotesSerializer, notes)
            }
        }
        // Immediately sync hot in-memory StateFlows
        clean.appearance?.let { a ->
            _liquidGlassConfigState.value = a.liquidGlass
            val portableTheme = a.themeConfig.forBackup()
            _themeConfigState.value = portableTheme
            hasCachedThemeRaw = true
            lastThemeConfigRaw = portableTheme.encodeJson()
        }
        clean.browsing?.let { b ->
            _viewModeState.value = com.furay.app.data.model.GalleryViewMode.fromId(b.viewMode)
            _downloadsViewModeState.value = com.furay.app.data.model.GalleryViewMode.fromId(b.downloadsViewMode)
            _searchViewModeState.value = com.furay.app.data.model.SearchResultView.fromId(b.searchViewMode)
            _gridColumnsState.value = b.gridColumns
            _cardTitlesState.value = b.cardTitles
            _hideBottomBarLabelsState.value = b.hideBottomBarLabels
            _autoAppendNextPageState.value = b.autoAppendNextPage
            _rememberTimelinePositionState.value = b.rememberTimelinePosition
            val cleanStyle = b.galleryStyle.normalized()
            _galleryStyleConfigState.value = cleanStyle
            hasCachedGalleryStyleRaw = true
            lastGalleryStyleRaw = cleanStyle.encodeJson()
        }
        clean.behavior?.let { beh ->
            _personalizedRecommendationsState.value = beh.personalizedRecommendations
            _predictiveBackEnabledState.value = beh.predictiveBackEnabled
        }
    }
}