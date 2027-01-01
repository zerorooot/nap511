@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package github.zerorooot.nap511.ui.screen.viewer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.ImageRequest
import coil.size.Scale
import coil.size.Size
import com.elvishew.xlog.XLog
import com.smarttoolfactory.zoom.enhancedZoom
import com.smarttoolfactory.zoom.rememberEnhancedZoomState
import github.zerorooot.nap511.R
import github.zerorooot.nap511.data.model.FileBean
import github.zerorooot.nap511.data.model.ImageBean
import github.zerorooot.nap511.ui.system.SystemBarsVisibility
import kotlin.math.absoluteValue

@Composable
fun MyPhotoScreen(
    photoList: List<FileBean>,
    currentIndex: Int,
    cid: String,
    imageCache: Map<String, ImageBean>,
    onLoadImage: (fileBean: FileBean) -> Unit,
    onNav: () -> Unit
) {
    LaunchedEffect(Unit) {
        XLog.d("MyPhotoScreen enter: totalPhotos=${photoList.size}, currentIndex=$currentIndex, cid=$cid")
    }

    ImageBrowserScreen(
        photoList = photoList,
        imageCache = imageCache,
        currentIndex = currentIndex,
        onLoadImage = onLoadImage,
        onBack = onNav
    )
}

/**
 * 大图预览
 */
@Composable
private fun ImageBrowserScreen(
    photoList: List<FileBean>,
    imageCache: Map<String, ImageBean>,
    currentIndex: Int = 0,
    onLoadImage: (fileBean: FileBean) -> Unit,
    onBack: () -> Unit = {}
) {
    val rememberPagerState = rememberPagerState(
        initialPage = currentIndex,
        pageCount = { photoList.size }
    )

    var controlsVisible by remember { mutableStateOf(false) }

    fun onToggleControl() {
        controlsVisible = !controlsVisible
    }

    // 声明式绑定相册大图预览页面的系统栏显隐
    SystemBarsVisibility(visible = controlsVisible)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        HorizontalPager(
            state = rememberPagerState,
            pageSpacing = 16.dp, // 图片间增加间距，避免紧贴
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val currentFileBean = photoList[page]
            val pageImage = currentFileBean.pickCode.let { imageCache[it] } ?: ImageBean()

            LaunchedEffect(page) {
                XLog.d("ImageBrowserScreen LaunchedEffect(page=$page): fileBean=${currentFileBean.name}, cachedImageBean=$pageImage")
                onLoadImage(currentFileBean)
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        // 计算当前页面距离视口中心的偏移比例 [0f, 1f]
                        val pageOffset = (
                                (rememberPagerState.currentPage - page) +
                                        rememberPagerState.currentPageOffsetFraction
                                ).absoluteValue.coerceIn(0f, 1f)

                        // 缩放过渡：未居中页面缩小至 70%
                        val scale = lerp(1f, 0.7f, pageOffset)
                        scaleX = scale
                        scaleY = scale

                        // 透明度过渡：未居中页面淡出至 50%
                        alpha = lerp(1f, 0.5f, pageOffset)
                    }
            ) {
                FullScreenImage(
                    image = pageImage,
                    onClick = ::onToggleControl
                )
            }
        }

        // Top Bar
        AnimatedVisibility(
            visible = controlsVisible,
            enter = slideInVertically(initialOffsetY = { -it }, animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()) + fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()),
            exit = slideOutVertically(targetOffsetY = { -it }, animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            val currentFileBean = photoList.getOrNull(rememberPagerState.currentPage)
            PhotoTopBar(
                title = imageCache.getOrDefault(
                    currentFileBean?.pickCode,
                    ImageBean()
                ).fileName.ifEmpty { "" },
                onBack = onBack
            )
        }

        // Bottom Bar (Index Indicator)
        AnimatedVisibility(
            visible = controlsVisible,
            enter = slideInVertically(initialOffsetY = { it }, animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()) + fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()),
            exit = slideOutVertically(targetOffsetY = { it }, animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            PhotoBottomBar(
                currentIndex = rememberPagerState.currentPage + 1,
                totalCount = rememberPagerState.pageCount
            )
        }
    }
}

@Composable
private fun PhotoTopBar(title: String, onBack: () -> Unit) {
    Surface(
        color = Color.Black.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .safeDrawingPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .fillMaxWidth(),
            contentAlignment = Alignment.CenterStart
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White
                )
            }
            Text(
                text = title,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(start = 48.dp, end = 16.dp)
                    .fillMaxWidth(),
                textAlign = TextAlign.Start
            )
        }
    }
}

@Composable
private fun PhotoBottomBar(currentIndex: Int, totalCount: Int) {
    Surface(
        color = Color.Black.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .padding(bottom = 16.dp, top = 16.dp)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "$currentIndex / $totalCount",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Normal
            )
        }
    }
}

/**
 * 全屏图片查看
 */
@Composable
private fun FullScreenImage(image: ImageBean, onClick: () -> Unit) {
    var isLoading by remember { mutableStateOf(true) }
    // 解码目标尺寸提示：Coil 按屏幕尺寸做 in-sample 降采样——12MP 照片原图内禀解码
    // 约 48MB/张， pager 三页同屏即超 140MB；降采样后单页仅数 MB
    // 用窗口容器实际尺寸（px）而非 Configuration.screenWidthDp：后者反映显示维度，
    // 分屏/小窗/letterbox 下与真实窗口不符；containerSize 已是像素值，无需密度换算
    val containerSize = LocalWindowInfo.current.containerSize
    val decodeWidthPx = containerSize.width
    val decodeHeightPx = containerSize.height
    val decodeSize = Size(decodeWidthPx, decodeHeightPx)
    // 实际解码内禀尺寸（加载成功后可得），供缩放边界计算派生
    var intrinsicImageSize by remember { mutableStateOf<IntSize?>(null) }

    val imageData = image.url.ifEmpty { null }
    val cacheKey = image.pickCode.ifEmpty { null }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            // 点击手势挂在外层容器：imageData 为空（不组合 AsyncImage）期间点击屏幕
            // 仍可切换控制栏显隐，与原有行为保持一致
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onClick() }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        // ImageBean 未就位（url 为空）时不发起 Coil 请求：Coil 2.x 对 null data 直接抛
        // NullRequestDataException 并生成携带 .error() 断图占位的 ErrorResult，导致
        // 「默认图一直是 error 图片」；无数据期间保持纯黑背景 + LoadingIndicator 占位。
        if (imageData != null) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(imageData)
                    .memoryCacheKey(cacheKey)
                    .diskCacheKey(cacheKey)
                    .size(decodeSize)
                    .error(R.drawable.ic_image_broken)
                    .crossfade(true)
                    .scale(Scale.FIT)
                    .build(),
                contentDescription = image.fileName,
                contentScale = ContentScale.Fit,
                onState = { state ->
                    // 仅在 Coil 请求真正在途时显示加载指示器；null 数据不再参与判定，
                    // 避免 imageData 为空时 isLoading 恒真、转圈永不结束
                    isLoading = state is AsyncImagePainter.State.Loading
                    when (state) {
                        is AsyncImagePainter.State.Success -> {
                            val drawable = state.result.drawable
                            if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
                                intrinsicImageSize = IntSize(drawable.intrinsicWidth, drawable.intrinsicHeight)
                            }
                            XLog.d("MyPhotoScreen [图片加载成功] name=${image.fileName}, imageData=$imageData, source=${state.result.dataSource}")
                        }

                        is AsyncImagePainter.State.Error -> {
                            XLog.e(
                                "MyPhotoScreen [图片加载失败] name=${image.fileName}, ImageBean=$image",
                                state.result.throwable
                            )
                        }

                        else -> {}
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .enhancedZoom(
                        clip = true,
                        enhancedZoomState = rememberEnhancedZoomState(
                            minZoom = 0.8f,
                            maxZoom = 5f,
                            // 缩放边界按图片实际内禀尺寸派生（原硬编码 1080x1920 与真实比例不符，
                            // limitPan/moveToBounds 边界计算错误）；加载完成前沿解码目标尺寸兜底
                            imageSize = intrinsicImageSize ?: IntSize(decodeWidthPx, decodeHeightPx),
                            limitPan = true,
                            moveToBounds = true
                        ),
                        enabled = { zoom, _, _ ->
                            zoom > 1f
                        }
                    )
            )
        }

        if (isLoading) {
            LoadingIndicator(
                color = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.size(48.dp)
            )
        }
    }
}

@Preview
@Composable
fun ImageBrowserScreenPreview() {
    val images = mutableListOf<ImageBean>()
    for (i in 1..5) {
        images.add(ImageBean("url", "Image $i.jpg"))
    }
}