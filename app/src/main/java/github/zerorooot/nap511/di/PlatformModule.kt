package github.zerorooot.nap511.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import coil.ImageLoader
import coil.imageLoader
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import github.zerorooot.nap511.data.repository.settingDataStore
import github.zerorooot.nap511.platform.AndroidAppStringProvider
import github.zerorooot.nap511.platform.AndroidToastProvider
import github.zerorooot.nap511.platform.AppStringProvider
import github.zerorooot.nap511.platform.CoilThumbnailPathResolver
import github.zerorooot.nap511.data.local.cache.FileCacheManager
import github.zerorooot.nap511.platform.ThumbnailPathResolver
import github.zerorooot.nap511.platform.ToastProvider
import javax.inject.Singleton

/**
 * 平台级组件与本地持久化依赖注入模块
 *
 * 负责绑定 Android 平台特定的 Toast 提示器、字符串资源提供者以及 DataStore 键值存储单例。
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class PlatformModule {

    @Binds
    @Singleton
    abstract fun bindToastProvider(impl: AndroidToastProvider): ToastProvider

    @Binds
    @Singleton
    abstract fun bindStringProvider(impl: AndroidAppStringProvider): AppStringProvider

    @Binds
    @Singleton
    abstract fun bindThumbnailPathResolver(impl: CoilThumbnailPathResolver): ThumbnailPathResolver

    companion object {
        @Provides
        @Singleton
        fun provideSettingsDataStore(@ApplicationContext context: Context): DataStore<Preferences> {
            return context.settingDataStore
        }

        /** 暴露 Coil 全局 ImageLoader 单例（NapApplication 定制工厂产物），供依赖注入使用 */
        @Provides
        @Singleton
        fun provideImageLoader(@ApplicationContext context: Context): ImageLoader =
            context.imageLoader

        /** FileCacheManager object 单例暴露为可注入（服务定位器 DI 化的过渡桥，调用点渐进迁移） */
        @Provides
        @Singleton
        fun provideFileCacheManager(): FileCacheManager = FileCacheManager
    }
}
