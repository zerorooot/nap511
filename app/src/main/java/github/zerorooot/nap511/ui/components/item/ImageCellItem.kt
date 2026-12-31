package github.zerorooot.nap511.ui.components.item

import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import github.zerorooot.nap511.ui.theme.expressive.ExpressiveSemantic
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.imageLoader
import coil.memory.MemoryCache
import coil.request.ImageRequest
import com.elvishew.xlog.XLog
import github.zerorooot.nap511.R
import github.zerorooot.nap511.data.model.ImageBean
import github.zerorooot.nap511.data.model.uniqueId
import github.zerorooot.nap511.ui.model.FileItemActions
import github.zerorooot.nap511.ui.model.FileItemUiModel
import github.zerorooot.nap511.ui.model.LocalHighlightedFileId

// 全局内存缓存图片宽高比，避免快速滑动和 Item 离屏复用时高度重置引发瀑布流跳动闪烁
// 限定最多保存 1150 张图片的宽高比，超过后自动淘汰最久未使用的条目
internal val aspectRatioCache = object : LruCache<String, Float>(1150) {}

@Composable
fun ImageCellItem(
    uiModel: FileItemUiModel,
    //删除会有动画
    modifier: Modifier = Modifier,
    imageBean: ImageBean? = null,
    isImageHdPreview: Boolean = false,
    itemActions: FileItemActions,
) {
    val fileBean = uiModel.fileBean
    val image = fileBean.fileIco
    var name by rememberFileDisplayName(fileBean)
    val hdUrl = imageBean?.url
    val isHdLoaded = isImageHdPreview && !hdUrl.isNullOrEmpty()
    val cacheKey = fileBean.fileId.ifEmpty { fileBean.pickCode.ifEmpty { name } }
    val isStar = fileBean.isStar
    val isTop = fileBean.isPinned
    val isVideo = fileBean.isVideo == 1
    val playLong = fileBean.playLongString
    val playProgress = if (fileBean.playLong > 0 && fileBean.currentPlayTime > 0) {
        (fileBean.currentPlayTime.toFloat() / fileBean.playLong.toFloat()).coerceIn(0f, 1f)
    } else 0f

    // 开启高清模式且 photoThumb 非空且未缓存过 ImageBean 时发起请求；
    // 将 fileBean.photoThumb 纳入 Key，确保此前请求失败（imageBean 仍为 null）并在下拉刷新获取新缩略图后能重新触发请求
    if (isImageHdPreview && fileBean.photoThumb.isNotEmpty() && imageBean == null) {
        LaunchedEffect(fileBean.pickCode, fileBean.photoThumb) {
            itemActions.onLoadImage?.invoke(fileBean)
        }
    }

    // 优先读取缓存的宽高比，未缓存时默认 1.0f (正方形)
    var aspectRatio by remember(cacheKey) {
        mutableFloatStateOf(aspectRatioCache[cacheKey] ?: 1.0f)
    }

    // 高亮由条目层订阅共享高亮状态计算——高亮变更仅重组可见条目，不触发全表重建
    val highlightedFileId = LocalHighlightedFileId.current.value
    val isHighlighted = fileBean.uniqueId == highlightedFileId && !uiModel.isSelected

    BaseVerticalCellCard(
        modifier = modifier,
        isSelected = uiModel.isSelected,
        isHighlighted = isHighlighted,
        onClick = {
            XLog.d("ImageCellItem [点击] name=${fileBean.name}")
            itemActions.onItemClick.invoke(fileBean)
        },
        onLongClick = {
            XLog.d("ImageCellItem [长按] name=${fileBean.name}")
            itemActions.onItemLongClick.invoke(fileBean)
        },
        mediaContent = {
            // 顶部贴边大图预览区域
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspectRatio.coerceIn(0.65f, 1.5f))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center
            ) {
                if (fileBean.photoThumb.isEmpty()) {
                    // 无缩略图：居中显示文件图标
                    Image(
                        painter = painterResource(image),
                        contentDescription = "File Icon",
                        modifier = Modifier
                            .padding(24.dp)
                            .fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                } else {
                    val context = LocalContext.current
                    val coilCacheKey = if (isHdLoaded) fileBean.pickCode else fileBean.fileId
                    val targetUrl = if (isHdLoaded) hdUrl else fileBean.photoThumb

                    val imageRequestBuilder = ImageRequest.Builder(context)
                        .data(targetUrl)
                        .memoryCacheKey(coilCacheKey)
                        .diskCacheKey(coilCacheKey)
                        .error(R.drawable.ic_image_broken)
                        .crossfade(false) // 关闭淡入淡出动画，避免快速滑动时图片闪烁

                    // 极致平滑占位：优先高清图内存，次优缩略图内存（未命中时 Coil 内部自动回退至静态图标）
                    val memoryCache = context.imageLoader.memoryCache
                    val hasHdInMemory = isHdLoaded && fileBean.pickCode.isNotEmpty() &&
                            memoryCache?.get(MemoryCache.Key(fileBean.pickCode)) != null

                    val placeholderKey = if (hasHdInMemory) fileBean.pickCode else fileBean.fileId
                    if (placeholderKey.isNotEmpty()) {
                        imageRequestBuilder.placeholderMemoryCacheKey(placeholderKey)
                    }
                    // 兜底占位图标
                    imageRequestBuilder.placeholder(image)

                    AsyncImage(
                        model = imageRequestBuilder.build(),
                        contentDescription = "File Thumbnail",
                        onSuccess = { successState ->
                            // 缩略图或高清图加载成功时，若名称处于过期提示状态则立即恢复为真实文件名
                            if (name != fileBean.name) {
                                name = fileBean.name
                            }
                            XLog.d("ImageCellItem [图片加载成功] name=${fileBean.name}, isLoaded=$isHdLoaded, targetUrl=$targetUrl, source=${successState.result.dataSource}")
                            val drawable = successState.result.drawable
                            if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
                                val newRatio =
                                    drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight.toFloat()
                                if (aspectRatioCache[cacheKey] == null) {
                                    aspectRatioCache.put(cacheKey, newRatio)
                                    aspectRatio = newRatio
                                }
                            }
                        },

                        onError = { errorState ->
                            name = "图片加载失败"
                            XLog.e(
                                "ImageCellItem [图片加载失败] name=${fileBean.name}, isLoaded=$isHdLoaded, url=$targetUrl, error=${errorState.result.throwable.message}"
                            )
                        },
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }

                // 1. 置顶与收藏星标微徽章（左上角半透明黑底胶囊，水平并排）
                if (isTop || isStar) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.5.dp)
                    ) {
                        if (isTop) {
                            Box(
                                modifier = Modifier
                                    .background(
                                        Color.Black.copy(alpha = 0.65f),
                                        MaterialTheme.shapes.extraSmall
                                    )
                                    .padding(2.5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PushPin,
                                    contentDescription = "Pinned",
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                        if (isStar) {
                            Box(
                                modifier = Modifier
                                    .background(
                                        Color.Black.copy(alpha = 0.65f),
                                        MaterialTheme.shapes.extraSmall
                                    )
                                    .padding(2.5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Star,
                                    contentDescription = "Starred",
                                    tint = ExpressiveSemantic.starBadgeGold,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                }

                // 2. 视频时长半透明胶囊（右下角）
                if (isVideo && playLong.isNotEmpty()) {
                    val bottomPadding = if (playProgress > 0f) 6.dp else 4.dp
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 4.dp, bottom = bottomPadding)
                            .background(Color.Black.copy(alpha = 0.68f), MaterialTheme.shapes.extraSmall)
                            .padding(horizontal = 4.dp, vertical = 1.5.dp)
                    ) {
                        Text(
                            text = playLong.trim(),
                            color = Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // 3. 视频播放进度条（底部 3.5dp 平直高对比进度条）
                // M3E 迁移豁免：LinearWavyProgressIndicator 容器高度被组件内部固定为 10dp（WaveHeight token），
                // 3.5dp 微进度条使用 Wavy 会裁切波形，保持平直条。见 docs/m3-expressive-migration-plan.md
                if (isVideo && playProgress > 0f) {
                    LinearProgressIndicator(
                        progress = { playProgress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(3.5.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.Black.copy(alpha = 0.65f),
                        strokeCap = StrokeCap.Butt
                    )
                }
            }
        },
        textContent = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                // 1. 文件名（最多 2 行展示）
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                // 2. 属性元数据（文件大小、进度比例与创建时间）
                BaseCellMetadata(
                    metaList = listOf(
                        fileBean.playLongRatio.trim(),
                        fileBean.sizeString.trim(),
                        fileBean.createTimeString.trim()
                    )
                )
            }
        }
    )
}


