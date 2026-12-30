package com.furay.app.data.lifecycle

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.furay.app.data.log.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/**
 * 前后台生命周期联动（ProcessLifecycleOwner 为单一事实源）：
 * - 前台：一切加载照常；
 * - 后台：图片网络层闸门关闭（内存/磁盘命中不经过网络层、不受影响），
 *   统计预热/横幅预解析等后台协程挂起等待回前台——杜绝"退到桌面还在
 *   偷偷拉流量"的隐性损耗。
 *
 * 冷启动默认按前台处理：ProcessLifecycleOwner 的 onStart 在主线程第一时间
 * 触发，此前短暂窗口内几乎没有加载发生，误伤可忽略。
 */
object AppLifecycleTracker {

    private val _isForeground = MutableStateFlow(true)
    val isForeground: StateFlow<Boolean> = _isForeground.asStateFlow()

    private val foregroundLock = Any()

    /** 当前处于 STARTED..STOPPED 之间的前台 Activity 计数，避免 ProcessLifecycleOwner 滞后把图片闸门锁死 */
    private val startedActivities = java.util.concurrent.atomic.AtomicInteger(0)

    /** 最近进入 RESUMED 的 Activity 弱引用（避免静态强引用泄漏销毁中的 Activity） */
    @Volatile
    private var resumedActivityRef: java.lang.ref.WeakReference<Activity>? = null

    /** 最近 resumed 的前台 Activity；无（后台/极端时序）返回 null */
    fun currentActivity(@Suppress("UNUSED_PARAMETER") context: Context): Activity? =
        resumedActivityRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

    private fun markForeground(reason: String) {
        val wasBg = !_isForeground.value
        _isForeground.value = true
        synchronized(foregroundLock) {
            (foregroundLock as Object).notifyAll()
        }
        if (wasBg) {
            AppLog.info("Lifecycle", "App moved to foreground ($reason); releasing network gate")
        }
    }

    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivities.incrementAndGet()
                markForeground("activity-started")
            }

            override fun onActivityResumed(activity: Activity) {
                resumedActivityRef = java.lang.ref.WeakReference(activity)
                markForeground("activity-resumed")
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities.updateAndGet { cur -> (cur - 1).coerceAtLeast(0) }
                if (resumedActivityRef?.get() === activity) {
                    resumedActivityRef = null
                }
            }

            override fun onActivityDestroyed(activity: Activity) {
                if (resumedActivityRef?.get() === activity) {
                    resumedActivityRef = null
                }
                com.furay.app.data.remote.CloudflareSilentVerifier.onActivityDestroyed(activity)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        })
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    markForeground("process-start")
                    // 回前台即重查"已下载"登记：用户可能在文件管理器里删掉了文件，
                    // 下载状态必须随时准确（无时间窗口限制，每次回前台都实打实核对）
                    com.furay.app.data.local.DownloadedMediaRegistry.refreshInBackground(app)
                }

                override fun onStop(owner: LifecycleOwner) {
                    if (startedActivities.get() > 0) {
                        AppLog.debug("Lifecycle", "Ignoring stale process onStop while activity is started")
                        return
                    }
                    _isForeground.value = false
                    AppLog.info("Lifecycle", "App moved to background; closing image/prefetch network gate")
                }
            }
        )
    }

    /**
     * OkHttp 线程用的阻塞等待：后台时在此挂起直至回前台或 [isCanceled] 为真
     * （短切片醒检避免已取消请求在后台长占调度线程）。仅网络层调用——缓存命中的请求不会走到这里。
     */
    fun blockUntilForeground(isCanceled: (() -> Boolean)? = null) {
        if (_isForeground.value || isCanceled?.invoke() == true) return
        // 自愈兜底：若前台 Activity 明显存活，说明进程生命周期回调出现错序，立即恢复放行
        val active = resumedActivityRef?.get()
        if (startedActivities.get() > 0 || (active != null && !active.isFinishing && !active.isDestroyed)) {
            markForeground("self-heal")
            return
        }
        val sliceMs = if (isCanceled != null) 250L else 5_000L
        while (!_isForeground.value && isCanceled?.invoke() != true) {
            val live = resumedActivityRef?.get()
            if (startedActivities.get() > 0 || (live != null && !live.isFinishing && !live.isDestroyed)) {
                markForeground("self-heal-loop")
                return
            }
            synchronized(foregroundLock) {
                if (!_isForeground.value && isCanceled?.invoke() != true) {
                    try {
                        (foregroundLock as Object).wait(sliceMs)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return
                    }
                }
            }
        }
    }

    /** 协程用的挂起等待：后台时挂起，回前台自动恢复（不占线程）。 */
    suspend fun suspendUntilForeground() {
        val live = resumedActivityRef?.get()
        if (!_isForeground.value && (startedActivities.get() > 0 || (live != null && !live.isFinishing && !live.isDestroyed))) {
            markForeground("suspend-self-heal")
            return
        }
        _isForeground.first { it }
    }
}
