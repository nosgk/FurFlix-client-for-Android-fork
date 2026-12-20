package com.furflix.app.data.remote

import com.furflix.app.data.log.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * 抓取链路的**自适应并发闸门 + 前后台优先级调度 + 类人节律**（纯 Kotlin，可直接 JVM 单测）。
 *
 * ## 核心机制
 *  - **AIMD 调窗**：成功 → 窗口 `+1`（上限 `lane.max`）；429/503/CF 拦截 → 窗口减半
 *    （不低于 `lane.min`）。TCP 拥塞控制同款收敛，抗压快、恢复快；
 *  - **原子槽位预约（无 CAS 竞态）**：单次原子 `compareAndSet` 推进 `lastPermitAtMs`，
 *    彻底消除旧版两次 `.get()` 竞态与多轮随机抖动重掷，实现真正均匀的出站间隔；
 *  - **前后台双优先级 ([Priority])**：
 *    - [Priority.FOREGROUND]（用户点击、首屏加载、翻页）始终优先抢占并发名额；
 *    - [Priority.BACKGROUND]（视口统计预填、后页预加载、缩略图静默预热）在有前台排队时
 *      自动让路，并发上限收敛在 `max(1, window / 2)` 且惩罚刚结束后自动让出，绝不抢占
 *      用户交互响应，也不会把 FA 应用层 503 顶爆；
 *  - **HTTP/2 & HTTP/3 多路复用适配**：
 *    - [Lane.DOCUMENT]：`min=2, max=8, initial=4, base=165ms`；
 *    - [Lane.ASSET]：`min=6, max=24, initial=12, base=20ms`（CDN 缓存资源，释放多路复用吞吐）；
 *  - **取消即时唤醒**：支持在等待惩罚窗/窗口/节律期间即时感知 OkHttp `call.isCanceled()`，
 *    快速切页不再白占工作线程与并发名额。
 */
object ScrapeThrottle {

    /** 请求优先级：决定并发抢占顺序、后台并发上限及 HTTP/3 流优先级。 */
    enum class Priority {
        FOREGROUND,
        BACKGROUND
    }

    /** Coil 图片预热透传后台优先级的内部请求头（出网前由 ImageLoaderFactory 剥离）。 */
    const val PRIORITY_HEADER = "X-FurFlix-Priority"
    const val PRIORITY_BACKGROUND = "background"

    /** 请求车道。 */
    enum class Lane(
        val label: String,
        val min: Int,
        val max: Int,
        val initial: Int,
        val baseIntervalMs: Long,
        val jitterRatio: Double
    ) {
        /**
         * 文档导航：前台交互快速响应（≈6/s 峰值，抖动 ±25%），后台预填自动放宽至 1.4× 间隔
         * 且限半窗并向前台让路，兼顾「秒开」与防 FA 503。
         */
        DOCUMENT("doc", min = 2, max = 8, initial = 4, baseIntervalMs = 165L, jitterRatio = 0.25),

        /**
         * 静态资源：t/d/a.furaffinity.net 由 Cloudflare CDN 承载且支持 HTTP/2 & HTTP/3
         * 多路复用，20ms 轻节律（±30%）+ 最大 24 并发，首屏瀑布流图墙 3× 提速。
         */
        ASSET("asset", min = 6, max = 24, initial = 12, baseIntervalMs = 20L, jitterRatio = 0.30)
    }

    /** 命中 CF 封禁/1015 后的排队惩罚窗（两车道同步） */
    const val BLOCK_PENALTY_MS = 8_000L

    /** 429 / FA 503 的最小退避（配合 RetryInterceptor 的 Retry-After） */
    const val THROTTLE_PENALTY_MS = 2_500L

    /** 窗口减半后多久才允许重新加窗：防止抖动期震荡 */
    const val GROWTH_COOLDOWN_MS = 1_200L

    /** 后台预热节律倍率：比前台稍温和，给交互点击留足余量 */
    private const val BACKGROUND_INTERVAL_MULTIPLIER = 1.4

    interface Clock {
        fun nowMs(): Long
        suspend fun sleepMs(ms: Long)
    }

    private object RealClock : Clock {
        override fun nowMs(): Long = System.currentTimeMillis()
        override suspend fun sleepMs(ms: Long) {
            if (ms > 0) delay(ms)
        }
    }

    @Volatile
    internal var clock: Clock = RealClock

    private class LaneState(val lane: Lane) {
        val window = AtomicInteger(lane.initial)
        val inFlight = AtomicInteger(0)
        val foregroundWaiters = AtomicInteger(0)
        val lastPermitAtMs = AtomicLong(0L)
        val growthBlockedUntilMs = AtomicLong(0L)
        val ok = AtomicLong(0L)
        val failed = AtomicLong(0L)
        val throttled = AtomicLong(0L)
        val lastRttMs = AtomicLong(0L)
        val ewmaRttMs = AtomicLong(0L)
    }

    private val lanes: Map<Lane, LaneState> = Lane.entries.associateWith { LaneState(it) }

    private val penaltyUntilMs = AtomicLong(0L)

    private fun state(lane: Lane): LaneState = lanes.getValue(lane)

    /** 当前窗口（诊断用） */
    fun currentWindow(lane: Lane = Lane.DOCUMENT): Int = state(lane).window.get()

    /** 诊断快照（纯数据，便于设置页/日志导出） */
    data class Stats(
        val lane: String,
        val window: Int,
        val inFlight: Int,
        val ok: Long,
        val failed: Long,
        val throttled: Long,
        val lastRttMs: Long,
        val penaltyRemainingMs: Long,
        val ewmaRttMs: Long = 0L
    )

    fun stats(lane: Lane = Lane.DOCUMENT): Stats {
        val s = state(lane)
        val now = clock.nowMs()
        return Stats(
            lane = lane.label,
            window = s.window.get(),
            inFlight = s.inFlight.get(),
            ok = s.ok.get(),
            failed = s.failed.get(),
            throttled = s.throttled.get(),
            lastRttMs = s.lastRttMs.get(),
            penaltyRemainingMs = max(0L, penaltyUntilMs.get() - now),
            ewmaRttMs = s.ewmaRttMs.get()
        )
    }

    /**
     * 取一个执行许可：等惩罚窗、按优先级抢占窗口余量、再原子预约节律槽位。
     * 返回后可执行一次请求，完成后**必须**调用对应的 [onSuccess] / [onThrottled] / [onFailure]。
     *
     * @param priority 请求优先级；[Priority.BACKGROUND] 在存在前台等待者时自动让路，且并发上限为半窗。
     * @param isCanceled 可选取消探针（供 OkHttp 拦截器传入 `call::isCanceled`），触发时立即抛 [IOException]
     *   并回滚已占用的并发名额。
     */
    suspend fun acquire(
        lane: Lane = Lane.DOCUMENT,
        priority: Priority = Priority.FOREGROUND,
        isCanceled: (() -> Boolean)? = null
    ) {
        val s = state(lane)
        val checkCanceled: () -> Unit = {
            if (isCanceled?.invoke() == true || Thread.currentThread().isInterrupted) {
                throw IOException("Canceled")
            }
        }
        checkCanceled()

        if (priority == Priority.FOREGROUND) {
            s.foregroundWaiters.incrementAndGet()
        }
        var permitAcquired = false
        try {
            // 1) 惩罚窗排队（不丢弃请求；取消立即退出）
            while (true) {
                checkCanceled()
                val now = clock.nowMs()
                val penalty = penaltyUntilMs.get()
                if (now >= penalty) break
                clock.sleepMs(min(penalty - now, 100L))
            }

            // 2) 优先级 + AIMD 并发窗口抢占
            while (true) {
                checkCanceled()
                if (priority == Priority.BACKGROUND && s.foregroundWaiters.get() > 0) {
                    clock.sleepMs(20L)
                    continue
                }
                val limit = effectiveWindowLimit(s, priority)
                val cur = s.inFlight.get()
                if (cur < limit && s.inFlight.compareAndSet(cur, cur + 1)) {
                    permitAcquired = true
                    break
                }
                clock.sleepMs(10L)
            }

            // 3) 原子预约均匀节律槽位（消除旧版双 .get() 竞态与多轮重掷抖动）
            val slotAtMs = reserveSlotAtMs(s, priority)
            while (true) {
                checkCanceled()
                val now = clock.nowMs()
                val waitMs = slotAtMs - now
                if (waitMs <= 0L) break
                clock.sleepMs(min(waitMs, 60L))
            }
        } catch (t: Throwable) {
            if (permitAcquired) {
                s.inFlight.decrementAndGet()
            }
            throw t
        } finally {
            if (priority == Priority.FOREGROUND) {
                s.foregroundWaiters.decrementAndGet()
            }
        }
    }

    private fun effectiveWindowLimit(s: LaneState, priority: Priority): Int {
        val window = s.window.get()
        if (priority == Priority.FOREGROUND) return window
        // 冷却期内（刚受过限流/503）后台降到 1 路，给前台与站点喘息窗口
        val inCooldown = clock.nowMs() < s.growthBlockedUntilMs.get()
        return if (inCooldown) 1 else max(1, window / 2)
    }

    private fun reserveSlotAtMs(s: LaneState, priority: Priority): Long {
        val rawBase = if (priority == Priority.BACKGROUND) {
            (s.lane.baseIntervalMs * BACKGROUND_INTERVAL_MULTIPLIER).toLong()
        } else {
            s.lane.baseIntervalMs
        }
        val base = rawBase.coerceAtLeast(1L)
        val jitter = (base * s.lane.jitterRatio).toLong().coerceAtLeast(1L)
        val interval = (base + Random.nextLong(-jitter, jitter + 1)).coerceAtLeast(1L)
        while (true) {
            val now = clock.nowMs()
            val prev = s.lastPermitAtMs.get()
            val target = if (prev == 0L) now else max(now, prev + interval)
            if (s.lastPermitAtMs.compareAndSet(prev, target)) {
                return target
            }
        }
    }

    /** 请求成功：归还并发、更新 EWMA RTT、窗口 +1（受冷却与上限约束）。 */
    fun onSuccess(lane: Lane = Lane.DOCUMENT, rttMs: Long = 0L) {
        val s = state(lane)
        s.inFlight.decrementAndGet()
        s.ok.incrementAndGet()
        if (rttMs > 0L) {
            s.lastRttMs.set(rttMs)
            s.ewmaRttMs.updateAndGet { prev ->
                if (prev <= 0L) rttMs else (prev * 3L + rttMs) / 4L
            }
        }
        val now = clock.nowMs()
        if (now < s.growthBlockedUntilMs.get()) return
        while (true) {
            val cur = s.window.get()
            if (cur >= s.lane.max) return
            if (s.window.compareAndSet(cur, min(cur + 1, s.lane.max))) return
        }
    }

    /**
     * 命中 429 / CF 限流 / 封禁页：归还并发、窗口减半、进惩罚窗。
     * `hardBlock = true`（CF 1015/1020 或 Cf-Mitigated: block）用更长的惩罚窗，
     * 且**两车道同步**退让——被 CF 判定后继续猛拉图片是最快的封禁路径。
     */
    fun onThrottled(lane: Lane = Lane.DOCUMENT, hardBlock: Boolean = false) {
        val s = state(lane)
        s.inFlight.decrementAndGet()
        s.throttled.incrementAndGet()
        shrink(s)
        if (hardBlock) {
            shrink(lanes.getValue(if (lane == Lane.DOCUMENT) Lane.ASSET else Lane.DOCUMENT))
        }
        val now = clock.nowMs()
        val penalty = if (hardBlock) BLOCK_PENALTY_MS else THROTTLE_PENALTY_MS
        penaltyUntilMs.updateAndGet { prev -> max(prev, now + penalty) }
        AppLog.warning(
            "ScrapeThrottle",
            "throttled lane=${lane.label} (hard=$hardBlock) window=${s.window.get()} penalty=${penalty}ms"
        )
    }

    /** 请求失败（IO/超时）：归还并发；窗口只在每 3 次失败时收缩。 */
    fun onFailure(lane: Lane = Lane.DOCUMENT) {
        val s = state(lane)
        s.inFlight.decrementAndGet()
        s.failed.incrementAndGet()
        if (s.failed.get() % 3L == 0L) shrink(s)
    }

    /** 请求被主动取消（未发网或半途取消）：仅归还并发，不计入失败也不惩罚窗口。 */
    fun onCanceled(lane: Lane = Lane.DOCUMENT) {
        state(lane).inFlight.decrementAndGet()
    }

    private fun shrink(s: LaneState) {
        s.growthBlockedUntilMs.set(clock.nowMs() + GROWTH_COOLDOWN_MS)
        while (true) {
            val cur = s.window.get()
            if (cur <= s.lane.min) return
            val next = max(s.lane.min, cur / 2)
            if (s.window.compareAndSet(cur, next)) return
        }
    }

    /** 设置页「重置统计」/单测用。 */
    fun resetForTest(clockOverride: Clock? = null) {
        clock = clockOverride ?: RealClock
        lanes.forEach { (lane, s) ->
            s.window.set(lane.initial)
            s.inFlight.set(0)
            s.foregroundWaiters.set(0)
            s.lastPermitAtMs.set(0L)
            s.growthBlockedUntilMs.set(0L)
            s.ok.set(0L)
            s.failed.set(0L)
            s.throttled.set(0L)
            s.lastRttMs.set(0L)
            s.ewmaRttMs.set(0L)
        }
        penaltyUntilMs.set(0L)
    }

    /** 仅供测试：读取/改写窗口（验证 AIMD 行为）。 */
    internal fun setWindowForTest(lane: Lane, value: Int) {
        state(lane).window.set(value.coerceIn(lane.min, lane.max))
    }

    /** 仅供测试：直接进入惩罚（验证排队行为）。 */
    internal fun setPenaltyForTest(untilMs: Long) {
        penaltyUntilMs.set(untilMs)
    }

    /** 便捷包装：成功/异常自动归档（供不在拦截器链路上的调用点使用）。 */
    suspend fun <T> withPermit(
        lane: Lane = Lane.DOCUMENT,
        priority: Priority? = null,
        block: suspend () -> T
    ): T {
        val effectivePriority = priority ?: currentScrapePriority()
        acquire(lane, effectivePriority)
        val started = clock.nowMs()
        return try {
            val result = block()
            onSuccess(lane, clock.nowMs() - started)
            result
        } catch (e: CloudflareBlockedException) {
            onThrottled(lane, hardBlock = true)
            throw e
        } catch (e: CloudflareChallengeException) {
            onThrottled(lane, hardBlock = false)
            throw e
        } catch (e: HttpStatusException) {
            if (e.statusCode == 429 || e.statusCode >= 500) onThrottled(lane) else onFailure(lane)
            throw e
        } catch (e: CancellationException) {
            onCanceled(lane)
            throw e
        } catch (e: Throwable) {
            onFailure(lane)
            throw e
        }
    }
}

/** 协程上下文传播的抓取优先级元素（无需穿透改造全部 Repository/ViewModel 方法签名）。 */
class ScrapePriorityElement(
    val priority: ScrapeThrottle.Priority
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ScrapePriorityElement>
}

/** 在指定优先级上下文中执行抓取/预热逻辑（自动透传至所有下层 `fetchDocument` 请求）。 */
suspend inline fun <T> withScrapePriority(
    priority: ScrapeThrottle.Priority,
    crossinline block: suspend () -> T
): T = withContext(ScrapePriorityElement(priority)) { block() }

/** 读取当前协程的抓取优先级（默认 [ScrapeThrottle.Priority.FOREGROUND]）。 */
suspend fun currentScrapePriority(): ScrapeThrottle.Priority =
    coroutineContext[ScrapePriorityElement]?.priority ?: ScrapeThrottle.Priority.FOREGROUND
