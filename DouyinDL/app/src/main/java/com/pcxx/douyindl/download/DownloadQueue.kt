package com.pcxx.douyindl.download

import android.content.Context
import com.pcxx.douyindl.R
import com.pcxx.douyindl.core.Diag
import com.pcxx.douyindl.model.MediaItem
import com.pcxx.douyindl.model.MediaPost
import com.pcxx.douyindl.model.Platform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 全局下载队列（单例，进程内）：一个工人协程**逐条**执行，前面下完才下一条。
 *
 * 为什么要有它：
 *   - 以前 `MainActivity.startDownload` 每点一次就起一条协程，多条任务并行、互相抢带宽；
 *   - 现在统一定队：连点 / 重复点 → key 已在队列里 → 不入队（界面 toast「正在下载中」）；
 *     不同作品 / 不同条目可以混着加，按加入顺序一条条来。
 *   - 队列活跃期间 [DownloadService] 是前台服务（通知栏进度 + 取消），App 切后台 / 锁屏也能继续下。
 *
 * 只在主线程使用（enqueue / cancelAll 由界面或服务在主线程调；worker 用 Dispatchers.Main.immediate）。
 * **不持久化**：App 进程被杀 → 队列清空（没做断点续传）。
 */
object DownloadQueue {

    enum class State { QUEUED, RUNNING, DONE, FAILED, CANCELLED }

    class Task internal constructor(
        val key: String,
        val post: MediaPost,
        val index: Int,
        val baseName: String,
        val item: MediaItem,
        val platform: Platform,
    ) {
        @Volatile
        var state: State = State.QUEUED

        @Volatile
        var message: String = ""
    }

    interface Listener {
        /** 某条任务状态变了（主线程回调） */
        fun onTaskChanged(task: Task)

        /** 队列的「等待数 / 是否有在跑」变了（主线程回调）；queue 空了也会回调一次 */
        fun onQueueChanged(queued: Int, running: Boolean)

        /** 历史记录变了（任务完成 / 取消 / 清空记录） */
        fun onHistoryChanged() {}
    }

    /** 多个页面（解析页 / 下载页）同时监听，用 CopyOnWriteArrayList 避免遍历时并发修改 */
    private val listeners = CopyOnWriteArrayList<Listener>()

    fun addListener(l: Listener) {
        if (!listeners.contains(l)) listeners.add(l)
    }

    fun removeListener(l: Listener) {
        listeners.remove(l)
    }

    private const val MAX_HISTORY = 50

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val pending = ArrayDeque<Task>()
    private var running: Task? = null
    private var worker: Job? = null
    private var downloader: Downloader? = null
    private var appContext: Context? = null

    /** 本轮结束的任务（最近的在最前），最多保留 [MAX_HISTORY] 条；只在内存里，进程结束即清空 */
    private val historyList = ArrayList<Task>()

    private fun recordHistory(t: Task) {
        historyList.add(0, t)
        while (historyList.size > MAX_HISTORY) historyList.removeAt(historyList.size - 1)
        listeners.forEach { it.onHistoryChanged() }
    }

    fun history(): List<Task> = historyList.toList()

    fun clearHistory() {
        historyList.clear()
        listeners.forEach { it.onHistoryChanged() }
    }

    /** 当前排队中 + 正在下载的任务（给下载页展示） */
    fun activeTasks(): List<Task> = buildList {
        running?.let { add(it) }
        addAll(pending)
    }

    /** 本轮（空闲 → 空闲）的计数，给界面 / 通知的收尾文案用 */
    var doneInRound = 0
        private set
    var failedInRound = 0
        private set
    var cancelledInRound = 0
        private set

    val isActive: Boolean get() = running != null || pending.isNotEmpty()

    /** 任务 key 带平台前缀：不同平台可能出现相同的作品 id */
    private fun keyOf(platform: Platform, postId: String, index: Int): String =
        "${platform.id}:$postId#$index"

    private fun contains(key: String): Boolean = running?.key == key || pending.any { it.key == key }

    /**
     * 入队（主线程调用）。[indexes] 里已在队列 / 正在下载的条目会被跳过。
     *
     * @return 实际入队的条数；0 = 全部已在下载中（界面 toast「正在下载中」）
     */
    fun enqueue(
        ctx: Context,
        post: MediaPost,
        indexes: List<Int>,
        nameOf: (MediaPost, Int) -> String,
    ): Int {
        val app = ctx.applicationContext
        appContext = app
        if (!isActive) {
            doneInRound = 0
            failedInRound = 0
            cancelledInRound = 0
        }
        if (downloader == null) downloader = Downloader(app)

        val added = ArrayList<Task>()
        for (i in indexes) {
            if (i !in post.items.indices) continue
            val key = keyOf(post.platform, post.id, i)
            if (contains(key)) continue
            val t = Task(key, post, i, nameOf(post, i), post.items[i], post.platform)
            pending.addLast(t)
            added.add(t)
        }
        if (added.isEmpty()) return 0

        Diag.log("DL", "入队 ${added.size} 条（排队 ${pending.size}，进行中 ${if (running != null) 1 else 0}）")
        DownloadService.start(app)
        ensureWorker()
        emitQueue()
        return added.size
    }

    /** 取消：等待中的直接标 CANCELLED，正在下的打断 OkHttp 调用并 cancel 工人协程 */
    fun cancelAll() {
        if (!isActive) return
        Diag.log("DL", "用户取消下载（排队 ${pending.size}，进行中 ${if (running != null) 1 else 0}）")
        val queued = pending.toList()
        pending.clear()
        queued.forEach {
            it.state = State.CANCELLED
            cancelledInRound++
            emitTask(it)
            recordHistory(it)
        }
        DownloadCalls.cancelAll() // 立刻打断阻塞中的 OkHttp execute
        worker?.cancel()          // 让 runLoop 里的 withContext 抛 CancellationException 退出
        emitQueue()
    }

    /** 状态文案（主线程 / 通知用）：已完成 x / 共 y 项 */
    fun statusText(ctx: Context): String {
        val finished = doneInRound + failedInRound + cancelledInRound
        val total = finished + pending.size + (if (running != null) 1 else 0)
        return ctx.getString(R.string.status_download_progress, finished, total)
    }

    /** 队列空了以后的收尾文案 */
    fun summaryText(ctx: Context): String = when {
        cancelledInRound > 0 -> ctx.getString(R.string.status_download_cancelled, doneInRound)
        failedInRound > 0 -> ctx.getString(R.string.toast_save_fail, failedInRound)
        else -> ctx.getString(R.string.status_download_done, doneInRound)
    }

    private fun ensureWorker() {
        if (worker?.isActive == true) return
        worker = scope.launch { runLoop() }
    }

    private suspend fun runLoop() {
        try {
            while (true) {
                val t = pending.removeFirstOrNull() ?: break
                running = t
                t.state = State.RUNNING
                emitTask(t)
                emitQueue()
                var next: State
                try {
                    val ok = downloader?.download(t.item, t.platform, t.baseName) ?: false
                    next = if (ok) State.DONE else State.FAILED
                } catch (e: CancellationException) {
                    throw e // 状态由 finally 里标 CANCELLED
                } catch (e: Exception) {
                    t.message = e.message ?: ""
                    next = State.FAILED
                }
                running = null
                t.state = next
                if (next == State.DONE) doneInRound++ else failedInRound++
                Diag.log("DL", "队列任务 ${t.key} → $next${if (t.message.isNotBlank()) "（${t.message}）" else ""}")
                emitTask(t)
                recordHistory(t)
                emitQueue()
            }
        } finally {
            // 被 cancelAll() 取消时正在跑的那条
            running?.let { t ->
                if (t.state == State.RUNNING) {
                    t.state = State.CANCELLED
                    cancelledInRound++
                    Diag.log("DL", "队列任务 ${t.key} → CANCELLED")
                }
                running = null
                emitTask(t)
                recordHistory(t)
            }
            emitQueue()
        }
    }

    private fun emitTask(t: Task) {
        listeners.forEach { it.onTaskChanged(t) }
        DownloadService.refresh()
    }

    private fun emitQueue() {
        listeners.forEach { it.onQueueChanged(pending.size, running != null) }
        if (isActive) {
            DownloadService.refresh()
        } else {
            appContext?.let { DownloadService.stop(it) }
        }
    }
}
