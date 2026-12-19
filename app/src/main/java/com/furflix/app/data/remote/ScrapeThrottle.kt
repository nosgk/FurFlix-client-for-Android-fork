package com.furflix.app.data.remote

import com.furflix.app.data.log.AppLog
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * 抓取链路的**自适应并发闸门 + 类人节律**（纯 Kotlin，可直接 JVM 单测）。
 *
 * ## 为什么需要
 * 固定高并发对 FA/CF 是双输：瞬时请求密度会把 bot score 顶到阈值以上（CF 1015
 * 限流 / managed challenge 增多），而固定低并发又让首屏变慢。本闸门按运行时
 * 反馈动态调节：
 *
 *  - **AIMD 调窗**：成功 → 窗口 `+1`（上限 `lane.max`）；429/5xx/CF 拦截 → 窗口
 *    减半（不低于 `lane.min`）。TCP 拥塞控制的同款收敛，对服务端压力信号反应快、
 *    恢复也快；
 *  - **均匀间隔节律**：每 `lane.baseIntervalMs` 发一个请求（±抖动），而不是
 *    「突发 N 个再全等」——真实用户的浏览是持续均匀的点击流，突发是爬虫的典型
 *    特征；
 *  - **硬闸**：命中 CF 封禁后进入惩罚窗，期内所有新请求排队等待（不丢弃），
 *    避免「越拒越试」的恶性循环；
 *  - **双车道**：文档导航（[Lane.DOCUMENT]）走严格的拟人节律；静态资源
 *    （[Lane.ASSET]：缩略图/头像/媒体）走独立的高吞吐车道——浏览器渲染一屏本来
 *    就并发拉 10+ 张图，把它们压到人类的「点击间隔」既不像人也拖慢首屏。
 *
 * 单实例每进程一份（[FurAffinityScraper] / [FaMediaClient] / 图片与下载链路共用），
 * 任何一条链路被限流，全链路同步退让——这正是一个真实会话该有的表现。
 */
object ScrapeThrottle {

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
         * 文档导航：人类点击节奏，每 IP 每秒 ≈ 3.8 请求，抖动 ±25%。
         * 窗口小是因为「同时翻 6 个页面」本来就不像人。
         */
        DOCUMENT("doc", min = 2, max = 6, initial = 3, baseIntervalMs = 260L, jitterRatio = 0.25),

        /**
         * 静态资源：浏览器渲染一屏会并发拉 10+ 张图，节律压到 60ms（≈16/s）
         * 仍然温和，窗口放到 16 让瀑布流首屏不排队。
         */
        ASSET("asset", min = 4, max = 16, initial = 8, baseIntervalMs = 60L, jitterRatio = 0.3)
    }

    /** 命中 CF 封禁/1015 后的排队惩罚窗（两车道同步） */
    const val BLOCK_PENALTY_MS = 8_000L

    /** 429 的最小退避（配合 RetryInterceptor 的 Retry-After） */
    const val THROTTLE_PENALTY_MS = 2_500L

    /** 窗口减半后多久才允许重新加窗：防止抖动期震荡 */
    const val GROWTH_COOLDOWN_MS = 1_200L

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
        val lastPermitAtMs = AtomicLong(0L)
        val growthBlockedUntilMs = AtomicLong(0L)
        val ok = AtomicLong(0L)
        val failed = AtomicLong(0L)
        val throttled = AtomicLong(0L)
        val lastRttMs = AtomicLong(0L)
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
        val penaltyRemainingMs: Long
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
            penaltyRemainingMs = max(0L, penaltyUntilMs.get() - now)
        )
    }

    /**
     * 取一个执行许可：等节律间隔、等惩罚窗、等窗口余量。返回后可执行一次请求，
     * 完成后**必须**调用对应的 [onSuccess] / [onThrottled] / [onFailure]。
     */
    suspend fun acquire(lane: Lane = Lane.DOCUMENT) {
        val s = state(lane)
        // 1) 惩罚窗排队（不丢弃请求）
        while (true) {
            val now = clock.nowMs()
            val penalty = penaltyUntilMs.get()
            if (now >= penalty) break
            clock.sleepMs(min(penalty - now, 250L))
        }
        // 2) 均匀节律 + 抖动（车道内串行采样，跨车道互不阻塞）
        while (true) {
            val now = clock.nowMs()
            val base = s.lane.baseIntervalMs
            val jitter = (base * s.lane.jitterRatio).toLong().coerceAtLeast(1L)
            val interval = base + Random.nextLong(-jitter, jitter + 1)
            val earliest = s.lastPermitAtMs.get() + interval
            if (now >= earliest) {
                if (s.lastPermitAtMs.compareAndSet(s.lastPermitAtMs.get(), now)) break
            } else {
                clock.sleepMs(min(earliest - now, 120L))
            }
        }
        // 3) 窗口余量（AIMD）
        while (true) {
            if (s.inFlight.get() < s.window.get()) {
                if (s.inFlight.incrementAndGet() <= s.window.get()) return
                s.inFlight.decrementAndGet()
            }
            clock.sleepMs(15L)
        }
    }

    /** 请求成功：归还并发、窗口 +1（受冷却与上限约束）。 */
    fun onSuccess(lane: Lane = Lane.DOCUMENT, rttMs: Long = 0L) {
        val s = state(lane)
        s.inFlight.decrementAndGet()
        s.ok.incrementAndGet()
        if (rttMs > 0) s.lastRttMs.set(rttMs)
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
            s.lastPermitAtMs.set(0L)
            s.growthBlockedUntilMs.set(0L)
            s.ok.set(0L)
            s.failed.set(0L)
            s.throttled.set(0L)
            s.lastRttMs.set(0L)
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
    suspend fun <T> withPermit(lane: Lane = Lane.DOCUMENT, block: suspend () -> T): T {
        acquire(lane)
        val started = clock.nowMs()
        return try {
            val result = block()
            onSuccess(lane, clock.nowMs() - started)
            result
        } catch (e: CloudflareBlockedException) {
            onThrottled(lane, hardBlock = true)
            throw e
        } catch (e: CloudflareChallengeException) {
            // 挑战也是「被判定可疑」的服务端信号：归还并发并收缩窗口（不设长惩罚）
            onThrottled(lane, hardBlock = false)
            throw e
        } catch (e: HttpStatusException) {
            if (e.statusCode == 429 || e.statusCode >= 500) onThrottled(lane) else onFailure(lane)
            throw e
        } catch (e: kotlinx.coroutines.CancellationException) {
            state(lane).inFlight.decrementAndGet()
            throw e
        } catch (e: Throwable) {
            onFailure(lane)
            throw e
        }
    }
}
