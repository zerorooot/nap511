package github.zerorooot.nap511.ui.screen.file

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.data.model.QuotaBean
import github.zerorooot.nap511.platform.LocalToastProvider
import github.zerorooot.nap511.ui.components.bar.BaseTopAppBar
import github.zerorooot.nap511.ui.components.bar.TopAppBarActionButton
import github.zerorooot.nap511.util.ConfigKeyUtil
import github.zerorooot.nap511.util.handleText


@Composable
fun OfflineDownloadScreen(
    path: String,
    quotaBean: QuotaBean,
    url: String,
    onClick: () -> Unit,
    onAddTask: (List<String>) -> Unit
) {
    val toastProvider = LocalToastProvider.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    val containerSize = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current

    val screenWidthDp = remember { with(density) { containerSize.width.toDp() } }
    val screenHeightDp = remember { with(density) { containerSize.height.toDp() } }


    val minHeightPercentage = 0.5f // 最小高度百分比
    val maxHeightPercentage = 0.65f // 最大高度百分比

    var urlText by remember { mutableStateOf(url) }
    LaunchedEffect(url) {
        urlText = url
    }
    var urlCount by remember {
        mutableStateOf("链接")
    }

    fun handleUrl(url: String): List<String> {
        val urlList = url.handleText().toList()
        return urlList
    }

    fun onUrlTextChange(it: String) {
        urlText = it
        urlCount = if (it.isNotBlank()) {
            "当前总共${handleUrl(it).size}个链接"
        } else {
            "链接"
        }
    }
    LaunchedEffect(Unit) {
        onUrlTextChange(urlText)
    }

    val onStartDownload = {
        val urlList = handleUrl(urlText)
        if (urlList.isEmpty()) {
            toastProvider.showToast("请输入下载链接")
        } else {
            onAddTask.invoke(urlList)
            urlText = ""
            urlCount = "链接"
        }
    }

    Scaffold(
        topBar = {
            BaseTopAppBar(title = {
                Text(text = ConfigKeyUtil.OFFLINE_DOWNLOAD)
            }, navigationIcon = {
                TopAppBarActionButton(
                    imageVector = Icons.Rounded.Menu, description = "navigationIcon"
                ) {
                    onClick.invoke()
                }
            })
        }
    ) { innerPadding ->
        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 16.dp)
                    .padding(
                        top = innerPadding.calculateTopPadding(),
                        bottom = innerPadding.calculateBottomPadding()
                    ),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                UrlInputField(
                    urlText = urlText,
                    urlCount = urlCount,
                    onValueChange = ::onUrlTextChange,
                    modifier = Modifier
                        .weight(1.2f)
                        .fillMaxHeight()
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    OfflineLocationBlock(
                        path = path,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    QuotaText(quotaBean = quotaBean)
                    Spacer(modifier = Modifier.height(20.dp))
                    StartDownloadButton(
                        onClick = onStartDownload,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 16.dp)
                    .padding(
                        top = innerPadding.calculateTopPadding(),
                        bottom = innerPadding.calculateBottomPadding()
                    )
                    .imePadding(), horizontalAlignment = Alignment.CenterHorizontally
            ) {
                UrlInputField(
                    urlText = urlText,
                    urlCount = urlCount,
                    onValueChange = ::onUrlTextChange,
                    modifier = Modifier
                        //LocalConfiguration.current.screenWidthDp
                        .width((maxHeightPercentage * screenWidthDp.value).dp)
                        .heightIn(
                            min = (minHeightPercentage * screenHeightDp.value).dp,
                            max = (maxHeightPercentage * screenHeightDp.value).dp
                        )
                )
                Spacer(modifier = Modifier.height(12.dp))
                QuotaText(quotaBean = quotaBean)
                Spacer(modifier = Modifier.height(12.dp))

                OfflineLocationBlock(
                    path = path,
                    modifier = Modifier.width((maxHeightPercentage * screenWidthDp.value).dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                StartDownloadButton(onClick = onStartDownload)
            }
        }
    }
}

@Composable
private fun UrlInputField(
    urlText: String,
    urlCount: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = urlText,
        label = { Text(text = urlCount) },
        placeholder = { Text(text = "支持HTTP、HTTPS、FTP、磁力链和电驴链接，换行可添加多个") },
        onValueChange = onValueChange,
        modifier = modifier
    )
}

/**
 * 「下载至」只读字段 + 说明小字：离线下载保存到当前浏览的目录。
 * 说明用轻量样式（文件夹图标 + bodySmall 次要色），横竖屏共用。
 */
@Composable
private fun OfflineLocationBlock(
    path: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OutlinedTextField(
            value = path,
            label = { Text(text = "下载至") },
            readOnly = true,
            onValueChange = { },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "离线下载将保存到你当前浏览的目录",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun QuotaText(
    quotaBean: QuotaBean,
    modifier: Modifier = Modifier,
) {
    Text(
        text = "本月配额：剩${quotaBean.surplus}/总${quotaBean.count}个",
        modifier = modifier
    )
}

@Composable
private fun StartDownloadButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        modifier = modifier
    ) {
        Text(text = "开始离线下载")
    }
}
