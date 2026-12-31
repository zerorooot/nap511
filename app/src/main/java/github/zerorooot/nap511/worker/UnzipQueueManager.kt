package github.zerorooot.nap511.worker

import android.content.Context
import github.zerorooot.nap511.util.sharedGson
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.elvishew.xlog.XLog
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 全局解压队列管理器 (SSOT 单一数据源)
 * 职责：
 * 1. 内存高性能待办池 + 磁盘原子落盘，防止进程被杀 (LMK) 后解压任务丢失；
 * 2. 状态机互斥与 Double-Check 退出机制，彻底杜绝 Worker 退出临界点与新追加任务产生的假死竞态。
 */
@Singleton
class UnzipQueueManager @Inject constructor(
    @ApplicationContext context: Context
) {
    val lock = Any()
    private val queue = ConcurrentLinkedQueue<UnzipTaskItem>()
    private val totalCount = AtomicInteger(0)
    private val processedCount = AtomicInteger(0)
    private val gson = sharedGson
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @Volatile
    private var currentRunningTask: UnzipTaskItem? = null

    // 标记当前是否有活跃 Worker 处于运行消费状态
    @Volatile
    var isWorkerRunning: Boolean = false
        private set

    // 队列更新回调监听器（当 Worker 运行时有新任务入队，即时通知外部）
    @Volatile
    var onQueueChangeListener: ((processed: Int, total: Int) -> Unit)? = null

    // 采用标准 Elvis 降级策略：如果 applicationContext 为 null，退回使用 context 本身
    private val appContext: Context = context.applicationContext ?: context
    private val backupDir: File = appContext.filesDir ?: File(".")

    init {
        restoreFromDisk()
    }

    // 持久化备份文件
    internal val queueBackupFile: File
        get() = File(backupDir, "unzip_task_queue_v2.json")

    /**
     * 任务入队并触发后台 Worker 调度（单 Worker 消费者模式，ExistingWorkPolicy.KEEP）
     */
    fun enqueueAndStartWorker(
        items: List<UnzipTaskItem>,
        context: Context? = null
    ) {
        if (items.isEmpty()) return
        enqueue(items)

        val targetContext = context?.applicationContext ?: appContext

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequest.Builder(UnzipAllFileWorker::class.java)
            .setConstraints(constraints)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag("UnzipAllFileWorkerOneTimeWorkRequest")
            .build()

        try {
            val workManager = WorkManager.getInstance(targetContext)
            workManager.enqueueUniqueWork(
                "unzipAllFileWorker", ExistingWorkPolicy.KEEP, request
            )
        } catch (e: Throwable) {
            XLog.w("UnzipQueueManager: WorkManager 调度失败: ${e.message}")
        }
    }

    /**
     * 任务入队：追加到内存队列并同步落盘
     */
    fun enqueue(items: List<UnzipTaskItem>) {
        val (p, t) = synchronized(lock) {
            if (queue.isEmpty() && currentRunningTask == null && !isWorkerRunning) {
                // 前序批次全部处理完毕且无 Worker 运行时，重置计数器
                totalCount.set(0)
                processedCount.set(0)
            }
            totalCount.addAndGet(items.size)
            queue.addAll(items)
            persistToDisk(force = true)
            XLog.d("UnzipQueueManager: 入队 ${items.size} 项, 当前待办: ${queue.size}, 总计: ${totalCount.get()}")
            getProgress()
        }
        if (isWorkerRunning) {
            scope.launch {
                XLog.d("UnzipQueueManager: 触发队列监听器回调通知 Worker (已处理: $p, 总计: $t)")
                onQueueChangeListener?.invoke(p, t)
            }
        }
    }

    /**
     * 取出下一个待处理任务
     */
    fun pollNext(): UnzipTaskItem? = synchronized(lock) {
        val item = queue.poll()
        currentRunningTask = item
        persistToDisk()
        return@synchronized item
    }

    /**
     * 单个任务完成：步进进度、清空当前运行任务并落盘
     */
    fun onTaskCompleted(task: UnzipTaskItem) {
        synchronized(lock) {
            if (currentRunningTask?.taskId == task.taskId) {
                currentRunningTask = null
            }
            processedCount.incrementAndGet()
            persistToDisk()
        }
    }

    /**
     * Worker 标记自身已开始运行
     */
    fun markWorkerRunning() {
        synchronized(lock) {
            isWorkerRunning = true
        }
    }

    /**
     * 检查是否还有待处理任务
     */
    fun hasMore(): Boolean = synchronized(lock) {
        !queue.isEmpty() || currentRunningTask != null
    }

    /**
     * 双重检查退出判定 (Double-Check Drain Pattern)
     * 只有在 synchronized 临界区内确认队列确已为空，才允许 Worker 终止退出；
     * @return true 允许退出 (队列确为空)；false 有并发新任务追加，必须继续消费！
     */
    fun tryFinishWorker(): Boolean = synchronized(lock) {
        if (queue.isEmpty() && currentRunningTask == null) {
            isWorkerRunning = false
            persistToDisk()
            return@synchronized true
        }
        return@synchronized false
    }

    /**
     * 恢复 Worker 运行状态 (当在收尾临界区发现有新任务注入时)
     */
    fun resumeWorkerRunning() {
        synchronized(lock) {
            isWorkerRunning = true
        }
    }

    /**
     * 用户主动取消或重置：清空内存与磁盘
     */
    fun clear() {
        synchronized(lock) {
            queue.clear()
            currentRunningTask = null
            totalCount.set(0)
            processedCount.set(0)
            isWorkerRunning = false
            onQueueChangeListener = null
            if (queueBackupFile.exists()) {
                queueBackupFile.delete()
            }
        }
    }

    /**
     * 获取当前处理进度 (已处理数, 总数)
     */
    fun getProgress(): Pair<Int, Int> {
        val total = totalCount.get().coerceAtLeast(1)
        val processed = processedCount.get().coerceAtMost(total)
        return Pair(processed, total)
    }

    // --- 持久化与恢复支持 ---

    @Volatile
    private var lastPersistTs = 0L

    private fun persistToDisk(force: Boolean = false) {
        // 中间进度 1s 节流——每次状态迁移全量 gson 序列化+落盘是 O(n²) 磁盘 IO
        // （500 项 ≈100MB 累计写、1000 次锁内同步 IO，拖慢解压主循环）；队列空终态必落盘
        // （覆盖 worker 结束边界，防最终状态丢失；进程被杀最多丢 1s 中间进度，任务从队列头重做语义不变）。
        // force 绕过节流：入队边界须立即落盘，否则解压高峰期（距上次落盘 <1s）新批次入队被跳过落盘，
        // 进程被杀则整批不在磁盘（超出「丢 1s 进度」语义）
        val now = System.currentTimeMillis()
        val isTerminal = queue.isEmpty() && currentRunningTask == null
        if (!force && !isTerminal && now - lastPersistTs < 1000L) return
        lastPersistTs = now
        val file = queueBackupFile
        try {
            val list = listOfNotNull(currentRunningTask) + queue.toList()
            if (list.isEmpty()) {
                if (file.exists()) file.delete()
            } else {
                val tempFile = File(file.parentFile, "unzip_task_queue_v2.tmp")
                tempFile.writeText(gson.toJson(list))
                tempFile.renameTo(file)
            }
        } catch (e: Exception) {
            XLog.e("UnzipQueueManager persistToDisk 失败", e)
        }
    }

    private fun restoreFromDisk() {
        synchronized(lock) {
            val file = queueBackupFile
            try {
                if (file.exists()) {
                    val json = file.readText()
                    val type = object : TypeToken<List<UnzipTaskItem>>() {}.type
                    val items: List<UnzipTaskItem>? = gson.fromJson(json, type)
                    if (!items.isNullOrEmpty()) {
                        queue.clear()
                        currentRunningTask = null
                        queue.addAll(items)
                        totalCount.set(items.size)
                        processedCount.set(0)
                        XLog.i("UnzipQueueManager: 从崩溃/重启中成功恢复 ${items.size} 个未完成解压任务")
                    }
                }
            } catch (e: Exception) {
                XLog.e("UnzipQueueManager restoreFromDisk 失败", e)
            }
        }
    }
}
