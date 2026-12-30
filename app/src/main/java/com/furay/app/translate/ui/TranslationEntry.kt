package com.furay.app.translate.ui

import com.furay.app.FurayApp
import com.furay.app.translate.data.TranslationCategory
import com.furay.app.translate.data.TranslationConfig
import com.furay.app.translate.data.TranslationErrors
import com.furay.app.translate.data.TranslationException
import com.furay.app.translate.data.TranslationPriority
import com.furay.app.translate.data.TranslationProvider
import com.furay.app.translate.data.TranslationService
import com.furay.app.translate.data.TranslationSettings
import com.furay.app.translate.data.translationLooksChinese
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 单段文本的翻译状态机（蓝本 TranslationEntry 的 StateFlow 版）。 */
sealed interface TranslationUiState {
    /** autoAttempted：自动翻译已尝试过（含中文跳过），避免重复自动触发。 */
    data class Idle(val autoAttempted: Boolean = false) : TranslationUiState
    data object Loading : TranslationUiState
    data class Success(
        val translated: String,
        val providerLabel: String,
        /** true = 显示译文；false = 显示原文（按钮/署名行切换）。 */
        val showing: Boolean,
    ) : TranslationUiState

    data class Failed(
        val message: String,
        val code: Int?,
        val detail: String?,
    ) : TranslationUiState
}

/**
 * 挂在一段原文上的翻译状态。请求跑在 TranslationService 自有 scope 中：
 * entry 离开组合只中断状态更新与等待，在飞结果照常入缓存供其他等待者复用。
 */
class TranslationEntry(
    val text: String,
    val category: TranslationCategory,
    /** 标签等短文本：跳过分块，单条一个请求。 */
    val singleRequest: Boolean = false,
    /** 描述等 HTML 内容：htmlIn=false 的服务商会先剥标签再发送。 */
    val contentIsHtml: Boolean = false,
    /**
     * 配置覆盖流：非空时用它替代全局 config（文档查看器专用翻译服务走这条），
     * 为空沿用全局。构造期传入并保持不变——切换服务商会重建 entry。
     */
    private val configOverride: kotlinx.coroutines.flow.Flow<TranslationConfig>? = null,
    private val onStateChanged: (() -> Unit)? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    @Volatile
    private var lastRequestAuto: Boolean = false

    private val _state = MutableStateFlow<TranslationUiState>(TranslationUiState.Idle())
    val state: StateFlow<TranslationUiState> = _state.asStateFlow()

    private val service: TranslationService by lazy {
        TranslationService.getInstance(FurayApp.instance)
    }

    private val settings: TranslationSettings by lazy {
        TranslationSettings.getInstance(FurayApp.instance)
    }

    /** 手动触发（按钮点击，最高优先级）。Success 态下等效于切换显示/原文。 */
    fun translate(priority: TranslationPriority = TranslationPriority.MANUAL) =
        start(auto = false, priority = priority)

    /** 自动触发：视口内条目默认按 [TranslationPriority.VIEWPORT_ITEM] 调度。 */
    fun translateAuto(priority: TranslationPriority = TranslationPriority.VIEWPORT_ITEM) =
        start(auto = true, priority = priority)

    /** 显式设置已翻译条目的译文显隐状态（供阅读器“隐藏/显示译文”批量统一切换）。 */
    fun setShowing(show: Boolean) {
        val current = _state.value
        if (current is TranslationUiState.Success && current.showing != show) {
            _state.value = current.copy(showing = show)
            onStateChanged?.invoke()
        }
    }

    /** 触发并挂起等待当前尝试完成；若等待方被取消（滑出/切页），同步中止本次未完成加载。 */
    suspend fun translateAndWait(
        auto: Boolean = false,
        priority: TranslationPriority = if (auto) TranslationPriority.VIEWPORT_ITEM else TranslationPriority.MANUAL,
    ) {
        val launched = startAndReturnJob(auto = auto, priority = priority) ?: return
        try {
            launched.join()
        } catch (e: CancellationException) {
            if (auto) cancelAutoIfRunning() else cancelIfLoading()
            throw e
        }
    }

    private fun start(auto: Boolean, priority: TranslationPriority) {
        startAndReturnJob(auto = auto, priority = priority)
    }

    private fun startAndReturnJob(auto: Boolean, priority: TranslationPriority): Job? {
        val current = _state.value
        if (current is TranslationUiState.Loading) {
            if (!auto && lastRequestAuto) {
                // 用户手动点击覆盖自动任务：取消旧自动排队，以 MANUAL 优先级立即重发
                job?.cancel()
                job = null
            } else {
                return job
            }
        }
        if (current is TranslationUiState.Success) {
            _state.value = current.copy(showing = !current.showing)
            onStateChanged?.invoke()
            return null
        }
        if (text.isBlank()) return null
        job?.cancel()
        lastRequestAuto = auto
        _state.value = TranslationUiState.Loading
        val newJob = scope.launch {
            try {
                val config = (configOverride ?: settings.config).first()
                if (auto &&
                    config.targetLanguage.startsWith("zh", ignoreCase = true) &&
                    translationLooksChinese(text)
                ) {
                    _state.value = TranslationUiState.Idle(autoAttempted = true)
                    return@launch
                }
                if (!auto) ensureKeyPresent(config)
                val translated = service.translate(text, config, singleRequest, contentIsHtml, priority)
                _state.value = TranslationUiState.Success(
                    translated = translated,
                    providerLabel = providerLabel(config),
                    showing = true,
                )
                onStateChanged?.invoke()
            } catch (e: TranslationException) {
                _state.value = TranslationUiState.Failed(
                    e.message ?: TranslationErrors.NETWORK, e.code, e.detail,
                )
            } catch (_: CancellationException) {
                // 被滑出/切页取消时重置为未尝试，回到视口后可再次触发
                if (_state.value is TranslationUiState.Loading) {
                    _state.value = TranslationUiState.Idle(autoAttempted = false)
                }
            } catch (e: Exception) {
                _state.value = TranslationUiState.Failed(
                    TranslationErrors.NETWORK, null, e.message?.take(200),
                )
            }
        }
        job = newJob
        return newJob
    }

    /** 仅取消自动触发中的加载任务并恢复空闲，不打断用户手动触发的翻译。 */
    fun cancelAutoIfRunning() {
        if (!lastRequestAuto) return
        cancelIfLoading()
    }

    /** 取消正在进行中的加载任务并恢复空闲（不销毁 scope）。 */
    fun cancelIfLoading() {
        if (_state.value !is TranslationUiState.Loading) return
        job?.cancel()
        job = null
        _state.value = TranslationUiState.Idle(autoAttempted = false)
    }

    private fun ensureKeyPresent(config: TranslationConfig) {
        val missing = when (config.provider) {
            TranslationProvider.OPENAI -> config.apiKey.isBlank()
            TranslationProvider.AZURE -> config.azureKey.isBlank()
            else -> false
        }
        if (missing) throw TranslationException(TranslationErrors.NO_KEY)
    }

    // 署名：OpenAI 用模型名，其余用服务商短名（蓝本 §6.1）
    private fun providerLabel(config: TranslationConfig): String =
        if (config.provider == TranslationProvider.OPENAI) config.model
        else config.provider.shortLabel

    fun cancel() {
        job?.cancel()
        scope.cancel()
    }
}
