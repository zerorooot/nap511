package github.zerorooot.nap511.data.network.sync

import com.google.gson.Gson
import github.zerorooot.nap511.util.sharedGson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

/** 请求行/头部单行字节上限——超限视为畸形请求直接断开（防巨行内存填充） */
private const val MAX_LINE_BYTES = 8192

/** 头部行数上限——超过即停止读取（防头部洪泛拖住处理循环） */
private const val MAX_HEADER_COUNT = 64

/** 单连接读取超时：挂起探测连接被打断后继续接受下一连接 */
private const val CONNECTION_READ_TIMEOUT_MS = 5000

/**
 * 局域网同步服务端会话控制器
 * 基于裸 ServerSocket + 手写最小 HTTP 响应提供高安全性单次消费与防探测自毁机制。
 *
 * 协议面钉死为单 GET /sync?t=<token> + 单 JSON 响应（无 chunked/keep-alive/multipart），
 * 手写解析边界仅覆盖请求行 + 头部空行边界 + Connection close；鉴权失败计数、3 次熔断、
 * 成功后延时自毁与 60 秒防挂起自毁逻辑与原实现逐项一致。
 *
 * @param hostIp 服务监听绑定的本机局域网 IPv4
 * @param expectedToken 用于接口鉴权的 16 字节随机 Token (Hex)
 * @param keyBytes 用于 AES-GCM 加密的 32 字节对称密钥
 * @param payloadProvider 待加密返回的业务载荷 JSON 提供者（根据当前模式动态获取）
 * @param onCompleted 成功向客户端传输并正常关闭后的回调
 * @param onError 异常或探测超限导致熔断时的回调
 * @param selfDestructTimeoutMs 防挂起自毁超时（默认 60 秒；测试可注入短值回归）
 */
class LanSyncServerSession(
    private val hostIp: String,
    private val expectedToken: String,
    private val keyBytes: ByteArray,
    private val payloadProvider: () -> String,
    private val onCompleted: () -> Unit = {},
    private val onError: (String) -> Unit = {},
    private val selfDestructTimeoutMs: Long = 60_000L
) {
    private val failureCount = AtomicInteger(0)
    private val isStopped = AtomicBoolean(false)
    private val gson = sharedGson
    private var timeoutJob: Job? = null
    private var serverSocket: ServerSocket? = null

    /**
     * 启动微型 HTTP 服务，返回实际监听的动态端口号
     */
    fun start(scope: CoroutineScope): Int {
        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(hostIp, 0))
        serverSocket = socket

        // 串行接受循环：同步成功后服务即自毁；探测连接被读取超时打断后继续下一个。
        // 单连接串行处理，避免并发写响应串扰
        scope.launch(Dispatchers.IO) {
            while (!isStopped.get()) {
                val client = try {
                    socket.accept()
                } catch (_: Exception) {
                    break // stop() 关闭监听套接字后退出循环
                }
                handleConnection(client, scope)
            }
        }

        // 防挂起倒计时自毁机制
        timeoutJob = scope.launch(Dispatchers.IO) {
            delay(selfDestructTimeoutMs.milliseconds)
            if (!isStopped.get()) {
                stop()
                onError("同步服务已达 ${selfDestructTimeoutMs / 1000} 秒时限，自动销毁")
            }
        }

        return socket.localPort
    }

    /**
     * 停止并释放服务端套接字资源
     */
    fun stop() {
        if (isStopped.compareAndSet(false, true)) {
            timeoutJob?.cancel()
            try {
                serverSocket?.close()
            } catch (_: Exception) {}
        }
    }

    /** 单连接处理：有界解析请求行与头部边界，按鉴权结果响应后关闭连接 */
    private fun handleConnection(client: Socket, scope: CoroutineScope) {
        try {
            client.soTimeout = CONNECTION_READ_TIMEOUT_MS
            val input = client.getInputStream()

            // 请求行：METHOD SP TARGET SP VERSION（有界读取）
            val requestLine = readLimitedLine(input) ?: return
            // 丢弃头部值，止于空行（头部边界）或 EOF；行数封顶防头部洪泛
            var headerCount = 0
            while (headerCount < MAX_HEADER_COUNT) {
                val line = readLimitedLine(input) ?: break
                if (line.isEmpty()) break
                headerCount++
            }

            val parts = requestLine.split(' ')
            if (parts.size != 3 || parts[0] != "GET") {
                writeResponse(client, 405, "Method Not Allowed", "text/plain; charset=utf-8")
                return
            }

            val target = parts[1]
            val queryIndex = target.indexOf('?')
            val path = if (queryIndex >= 0) target.substring(0, queryIndex) else target
            val query = if (queryIndex >= 0) target.substring(queryIndex + 1) else ""
            // Token 为 URL 安全 Hex 串，客户端拼接原样传递，无需解码
            val token = query.split('&')
                .firstOrNull { it.startsWith("t=") }
                ?.substringAfter('=')
                ?: ""

            // 接口路径必须为 /sync，且使用常量时间安全比较校验 Token
            if (!path.startsWith("/sync") || !LanSyncCrypto.constantTimeEquals(token, expectedToken)) {
                val failures = failureCount.incrementAndGet()
                if (failures >= 3) {
                    scope.launch(Dispatchers.IO) { stop() }
                    onError("安全防护触发：非法探测次数超限，服务已即时熔断销毁")
                }
                writeResponse(client, 403, "Forbidden", "text/plain; charset=utf-8")
                return
            }

            // 鉴权通过：获取业务数据并执行 AES-GCM 加密返回
            try {
                val plainJson = payloadProvider()
                val encryptedResponse = LanSyncCrypto.encryptAesGcm(plainJson, keyBytes)
                val responseJson = gson.toJson(encryptedResponse)

                // 延时 200ms 保证客户端完整读取 HTTP 报文后立即自毁服务端
                scope.launch(Dispatchers.IO) {
                    delay(200.milliseconds)
                    stop()
                    onCompleted()
                }

                writeResponse(client, 200, "OK", "application/json; charset=utf-8", responseJson)
            } catch (_: Exception) {
                writeResponse(client, 500, "Internal Server Error", "text/plain; charset=utf-8")
            }
        } catch (_: Exception) {
            // 探测断连/读取超时/畸形请求——按无鉴权语义断开，不计入熔断计数
        } finally {
            try {
                client.close()
            } catch (_: Exception) {}
        }
    }

    /**
     * 写最小 HTTP/1.1 响应：状态行 + Content-Length + Connection close。
     * [statusText] 同时用作纯文本错误响应体（与原 MockResponse body 口径一致）。
     */
    private fun writeResponse(
        client: Socket,
        status: Int,
        statusText: String,
        contentType: String,
        body: String = statusText
    ) {
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(statusText).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(bodyBytes.size).append("\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        client.getOutputStream().apply {
            write(header.toByteArray(Charsets.ISO_8859_1))
            write(bodyBytes)
            flush()
        }
    }

    /**
     * 有界读取单行（至 CRLF/LF）：EOF 且无内容返回 null；超过行字节上限返回 null
     * 视为畸形请求。头部按 ISO-8859-1 解码（HTTP 头部字节语义）。
     */
    private fun readLimitedLine(input: InputStream): String? {
        val buffer = ByteArrayOutputStream(64)
        while (true) {
            val b = input.read()
            if (b == -1) return if (buffer.size() == 0) null else String(buffer.toByteArray(), Charsets.ISO_8859_1)
            if (b == '\n'.code) break
            if (b != '\r'.code) buffer.write(b)
            if (buffer.size() > MAX_LINE_BYTES) return null
        }
        return String(buffer.toByteArray(), Charsets.ISO_8859_1)
    }
}