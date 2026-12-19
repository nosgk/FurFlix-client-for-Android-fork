package com.furflix.app.data.repository

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * 引用计数单飞器：同一时刻同一 key 只发起一次远端抓取；
 * 若某个调用方被取消但仍有其他调用方在等待，底层抓取继续运行；
 * 仅当全部等待方均取消时才取消底层任务。
 *
 * 可见性为 internal 以便 JVM 单测直接验证并发语义。
 */
internal class SingleFlight(private val scope: CoroutineScope) {
    private class Entry<T>(
        val deferred: Deferred<T>,
        var waiters: Int = 0
    )

    private val lock = Any()
    private val entries = HashMap<String, Entry<*>>()

    suspend fun <T> run(key: String, block: suspend () -> T): T {
        val entry = synchronized(lock) {
            @Suppress("UNCHECKED_CAST")
            val existing = entries[key] as? Entry<T>
            // 不能用 isActive：LAZY 未 start 的 Deferred 处于 EMPTY_NEW，
            // isActive()==false 而任务尚未完成。两个线程在入表后、start 前进入
            // 时会被误判为「没有在飞任务」，重复发起抓取并覆盖表项。
            if (existing != null && !existing.deferred.isCompleted && !existing.deferred.isCancelled) {
                existing.waiters++
                existing
            } else {
                lateinit var holder: Entry<T>
                val created = scope.async(start = CoroutineStart.LAZY) {
                    try {
                        block()
                    } finally {
                        synchronized(lock) {
                            if (entries[key] === holder) {
                                entries.remove(key)
                            }
                        }
                    }
                }
                holder = Entry(deferred = created, waiters = 1)
                entries[key] = holder
                // 在锁内启动：关闭「已入表但还没 start」的窗口，后来者一定看到
                // 一个已启动或已取消的任务。
                created.start()
                holder
            }
        }
        return try {
            entry.deferred.await()
        } finally {
            var toCancel: Deferred<*>? = null
            synchronized(lock) {
                entry.waiters--
                if (entry.waiters <= 0) {
                    if (entries[key] === entry) {
                        entries.remove(key)
                    }
                    toCancel = entry.deferred
                }
            }
            toCancel?.cancel()
        }
    }

    /** 当前在飞 key 数量（诊断/测试用）。 */
    internal fun inFlightCount(): Int = synchronized(lock) { entries.size }
}
