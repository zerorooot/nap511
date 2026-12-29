package github.zerorooot.nap511.ui.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSink
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.MediaSource
import com.shuyu.gsyvideoplayer.player.PlayerFactory
import github.zerorooot.nap511.data.network.client.VideoErrorInterceptor
import okhttp3.MediaType
import okhttp3.OkHttpClient
import tv.danmaku.ijk.media.exo2.Exo2PlayerManager
import tv.danmaku.ijk.media.exo2.ExoMediaSourceInterceptListener
import tv.danmaku.ijk.media.exo2.ExoSourceManager
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * GSY/Exo 内核全局初始化：GSY 播放内核注册 + OkHttp 数据源 + 视频错误拦截器。
 *
 * [init] 为幂等单点入口，延迟至首个播放内核注册点（音频 VM init / 两个视频页 onCreate）
 * 触发——构建专用 OkHttpClient、注册全局 ExoSourceManager 拦截监听、设置 GSY Exo2 内核。
 * 不在 Application.onCreate 同步执行：该能力仅播放发生时才需要，纯音频/纯文件用户
 * 不付出冷启动构建成本；所有 GSY 播放路径均先经本入口，注册早于任何播放器创建，无竞态。
 * 错误处理委托由各视频页经 [setErrorHandler]/[clearErrorHandler] 按身份装载与清除，
 * 避免新旧两页各自重复覆盖全局注册。无页面处于活跃时委托为 null，
 * 拦截器对非 2xx 响应原样放行（等价于无拦截，VideoErrorInterceptor 契约）。
 */
object ExoPlayerInitializer {

    /** 单点幂等门闩：并发调用仅首个执行注册（各调用点均主线程，门闩为防御性） */
    private val initialized = AtomicBoolean(false)

    /** 当前视频页的错误处理委托（@Volatile：主线程写、OkHttp 工作线程读） */
    @Volatile
    private var errorHandler: ((url: String, contentType: MediaType, errorBody: String) -> Boolean)? =
        null

    /** 装载错误处理委托（视频页创建时调用） */
    fun setErrorHandler(
        handler: (url: String, contentType: MediaType, errorBody: String) -> Boolean
    ) {
        errorHandler = handler
    }

    /** 按身份清除错误处理委托（视频页销毁时调用）：新页已装载自己的委托时不误清 */
    fun clearErrorHandler(
        handler: (url: String, contentType: MediaType, errorBody: String) -> Boolean
    ) {
        if (errorHandler === handler) errorHandler = null
    }

    /** 幂等初始化：GSY Exo2 内核注册 + 专用 OkHttp 客户端构建 + 全局拦截监听注册 */
    fun init() {
        if (!initialized.compareAndSet(false, true)) return

        // GSY 播放内核单点注册（原音频 VM 与两个视频页三处各自 setPlayManager，收拢于此）
        PlayerFactory.setPlayManager(Exo2PlayerManager::class.java)

        val customOkHttpClient = OkHttpClient.Builder()
            .addInterceptor(VideoErrorInterceptor { url, contentType, errorBody ->
                errorHandler?.invoke(url, contentType, errorBody) ?: false
            })
            .build()

        ExoSourceManager.setExoMediaSourceInterceptListener(object :
            ExoMediaSourceInterceptListener {
            override fun getMediaSource(
                dataSource: String?,
                preview: Boolean,
                cacheEnable: Boolean,
                isLooping: Boolean,
                cacheDir: File?
            ): MediaSource? {
                return null
            }

            @OptIn(UnstableApi::class)
            override fun getHttpDataSourceFactory(
                userAgent: String?,
                listener: TransferListener?,
                connectTimeoutMillis: Int,
                readTimeoutMillis: Int,
                mapHeadData: Map<String?, String?>?,
                allowCrossProtocolRedirects: Boolean
            ): DataSource.Factory {
                val okHttpDataSourceFactory = OkHttpDataSource.Factory(customOkHttpClient)
                mapHeadData?.let {
                    @Suppress("UNCHECKED_CAST")
                    okHttpDataSourceFactory.setDefaultRequestProperties(it as Map<String, String>)
                }
                return okHttpDataSourceFactory
            }

            @OptIn(UnstableApi::class)
            override fun cacheWriteDataSinkFactory(
                cachePath: String?,
                url: String?
            ): DataSink.Factory? {
                return null
            }
        })
    }
}