package github.zerorooot.nap511.ui.screen

import android.content.Intent
import github.zerorooot.nap511.util.sharedGson
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.util.Consumer
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import com.google.gson.Gson
import github.zerorooot.nap511.data.model.AvatarBean
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.ui.navigation.NavEvent
import github.zerorooot.nap511.ui.navigation.Route
import github.zerorooot.nap511.ui.model.SettingUiState
import github.zerorooot.nap511.ui.navigation.AppNavHost
import github.zerorooot.nap511.ui.system.ProvideSystemBars
import github.zerorooot.nap511.ui.screen.file.CreateDialogs
import github.zerorooot.nap511.ui.components.item.AppDrawer
import github.zerorooot.nap511.ui.components.item.DrawerMenuItems
import github.zerorooot.nap511.ui.viewmodel.AudioViewModel
import github.zerorooot.nap511.ui.viewmodel.FileViewModel
import github.zerorooot.nap511.ui.viewmodel.OfflineFileViewModel
import kotlinx.coroutines.launch

/** 头像 JSON 解析专用 Gson 单例（线程安全，构造较重，勿在派生块内重复新建） */
private val avatarGson = sharedGson

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    intent: Intent,
    settingUiState: SettingUiState,
) {
    val fileViewModel: FileViewModel = viewModel()

    // Audio/OfflineFile VM 懒持有者：owner 在主界面组合上下文显式捕获绑定——若 lazy 首次
    // 求值发生在路由子树，viewModel() 会读取已漂移的 LocalViewModelStoreOwner（owner 变
    // NavEntry，路由 pop 即销毁重建播放器状态），holder 捕获主界面 store 后求值位置无关。
    // OfflineFile VM 仅离线相关路由打开时才求值构造，不占首帧前预算
    val viewModelStoreOwner = checkNotNull(LocalViewModelStoreOwner.current) {
        "MainScreen 需要 ViewModelStoreOwner"
    }
    val audioViewModelHolder = remember(viewModelStoreOwner) {
        lazy { ViewModelProvider.create(viewModelStoreOwner)[AudioViewModel::class.java] }
    }
    val offlineFileViewModelHolder = remember(viewModelStoreOwner) {
        lazy { ViewModelProvider.create(viewModelStoreOwner)[OfflineFileViewModel::class.java] }
    }

    LaunchedEffect(settingUiState.positionAfterAt, settingUiState.automaticSubtitle) {
        val audio = audioViewModelHolder.value
        audio.positionAfterAt = settingUiState.positionAfterAt
        audio.automaticSubtitle = settingUiState.automaticSubtitle
    }

    val context = LocalContext.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    var navGesturesEnabled by remember { mutableStateOf(true) }

    // 使用 State 结合 Provider lambda 传递，防止数据更新时倒灌导致 MainScreen 顶级全量重组
    val remainingSpaceState = fileViewModel.remainingSpace.collectAsStateWithLifecycle()
    val avatarJsonState = fileViewModel.avatarJsonFlow
        .collectAsStateWithLifecycle(initialValue = "{}")
    val avatarBeanState = remember {
        derivedStateOf {
            try {
                // Gson 实例较重且线程安全，提为顶层单例，避免每次派生重算都新建
                avatarGson.fromJson(avatarJsonState.value, AvatarBean::class.java) ?: AvatarBean()
            } catch (_: Exception) {
                AvatarBean()
            }
        }
    }

    // ==========================================
    // 导航与路由管理 (Jetpack Navigation 3)
    // ==========================================
    // 1. 初始化 Nav3 返回栈，默认以 Route.MyFile（我的文件）为栈底起始路由
    val backStack: NavBackStack<NavKey> = rememberNavBackStack(
        if (UserSessionManager.cookie.isBlank()) Route.Login else Route.MyFile
    )

    val currentRoute = backStack.lastOrNull() as? Route ?: Route.MyFile


    val menuItems = remember(settingUiState.logEnabled) {
        DrawerMenuItems.buildMenuItems(settingUiState.logEnabled)
    }

    /**
     * 统一路由导航跳转
     * 自动处理抽屉状态、登录鉴权栈重置以及已有路由的回退复用
     */
    fun navigateTo(route: Route) {
        // 1. 若侧边栏打开，自动收起抽屉并恢复手势
        if (drawerState.isOpen) {
            scope.launch { drawerState.close() }
        }
        navGesturesEnabled = true

        // 2. 如果目标页面就是当前栈顶页面，不进行重复跳转
        if (backStack.lastOrNull() == route) return

        // 3. 登录页特殊处理：清空返回栈，确保未授权状态下无法退回已授权页面；如果是从设置页面进来的，则不用管
        if (route == Route.Login && !backStack.contains(Route.AdvancedSettings)) {
            backStack.clear()
            backStack.add(Route.Login)
            return
        }

        // 4. 从登录页登录成功并跳转其他页面时，清除登录路由
        if (backStack.contains(Route.Login)) {
            backStack.clear()
            backStack.add(route)
            return
        }

        // 5. 核心逻辑：若目标路由已在栈中（如 MyFile 在栈底），弹出其上方所有页面；若不在则压入栈顶
        val index = backStack.indexOf(route)
        if (index >= 0) {
            while (backStack.size > index + 1) {
                backStack.removeLastOrNull()
            }
        } else {
            // 从高级设置导航到终端时，移除高级设置路由，使返回时不返回高级设置，而是返回其上级页面
            if (route == Route.Terminal && backStack.lastOrNull() == Route.AdvancedSettings) {
                backStack.removeLastOrNull()
            }
            backStack.add(route)
        }
    }

    /**
     * 路由返回出栈
     * @return true 表示成功出栈，false 表示当前已处于栈底
     */
    fun popBack(): Boolean {
        return if (backStack.size > 1) {
            backStack.removeLastOrNull()
            true
        } else {
            false
        }
    }


    LaunchedEffect(Unit) {
        // 订阅导航事件（Cookie 失效等运行期跳转），生命周期跟随本 Effect，退出组合自动取消
        launch {
            fileViewModel.navigationEvent.collect { event ->
                when (event) {
                    is NavEvent.NavigateToScreen -> navigateTo(event.route)
                }
            }
        }

        // 未登录判定改为返回值驱动：不依赖 SharedFlow 订阅时序，loadCacheFile 返回 false 时直接跳转登录页
        if (!fileViewModel.loadCacheFile()) {
            navigateTo(Route.Login)
        }

        fileViewModel.handleOfflineTask()
        fileViewModel.getRemainingSpace()
        fileViewModel.handleDeepLink(intent)
    }

    DisposableEffect(context) {
        val activity = context as? ComponentActivity
        val listener = Consumer<Intent> { newIntent ->
            activity?.intent = newIntent
            fileViewModel.handleDeepLink(newIntent)
        }

        activity?.addOnNewIntentListener(listener)
        onDispose {
            activity?.removeOnNewIntentListener(listener)
        }
    }

    BackHandler(drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }

    BackHandler(drawerState.isClosed && backStack.size > 1) {
        popBack()
    }

    val isDrawerActive = drawerState.targetValue == DrawerValue.Open || drawerState.isOpen
    val activeRoutes = remember(backStack.size) { backStack.filterIsInstance<Route>().toSet() }

    ProvideSystemBars(
        currentRoute = currentRoute,
        isDrawerActive = isDrawerActive,
        activeRoutes = activeRoutes
    ) {
        AppDrawer(
            drawerState = drawerState,
            gesturesEnabled = navGesturesEnabled,
            remainingSpaceProvider = { remainingSpaceState.value },
            avatarBeanProvider = { avatarBeanState.value },
            menuItems = menuItems,
            currentRoute = currentRoute,
            onMenuItemClick = { route ->
                navigateTo(route)
            }
        ) {
            AppNavHost(
                backStack = backStack,
                onNavigate = { navigateTo(it) },
                onPopBack = { popBack() },
                avatarBeanProvider = { avatarBeanState.value },
                fileViewModel = fileViewModel,
                offlineFileViewModel = offlineFileViewModelHolder,
                audioViewModel = audioViewModelHolder,
                uiState = settingUiState,
                isDrawerOpen = { drawerState.isOpen },
                onOpenDrawer = { scope.launch { drawerState.open() } },
                onCloseDrawer = { scope.launch { drawerState.close() } },
                onSetGesturesEnabled = { navGesturesEnabled = it }
            )
        }
    }

    CreateDialogs(fileViewModel, settingUiState) {
        navigateTo(it)
    }
}
