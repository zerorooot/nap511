package github.zerorooot.nap511.terminal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

/**
 * 单个虚拟按键配置模型 (Accessory Key Model)
 *
 * @param label 按键显示文本（如 "CTRL", "↹", "←"）
 * @param onClick 按键点击或连发触发时的回调
 * @param isAccent 是否为强调色特殊按键（如 CTRL, ALT, 菜单等）
 * @param isActive 是否处于锁定/高亮激活状态（如 CTRL/ALT 开启时）
 * @param autoRepeat 是否支持长按连续触发（如左右方向键持续移动光标）
 * @param initialDelayMillis 长按连击前静默等待时间
 * @param repeatIntervalMillis 连击触发间隔
 */
@Immutable
data class AccessoryKeyItem(
    val label: String,
    val onClick: () -> Unit,
    val isAccent: Boolean = false,
    val isActive: Boolean = false,
    val autoRepeat: Boolean = false,
    val initialDelayMillis: Long = 350L,
    val repeatIntervalMillis: Long = 50L
)

/**
 * 终端辅助按键行为聚合类 (Accessory Actions Data Clump Solution)
 * 将 16 个分散的回调统一聚拢为单一动作对象，实现高内聚、低耦合
 */
@Immutable
data class TerminalAccessoryActions(
    val onTab: () -> Unit = {},
    val onCtrlToggle: () -> Unit = {},
    val onSlash: () -> Unit = {},
    val onDash: () -> Unit = {},
    val onHome: () -> Unit = {},
    val onArrowUp: () -> Unit = {},
    val onEnd: () -> Unit = {},
    val onPageUp: () -> Unit = {},
    val onMenu: () -> Unit = {},
    val onAltToggle: () -> Unit = {},
    val onPipe: () -> Unit = {},
    val onStar: () -> Unit = {},
    val onArrowLeft: () -> Unit = {},
    val onArrowDown: () -> Unit = {},
    val onArrowRight: () -> Unit = {},
    val onPageDown: () -> Unit = {}
)

/**
 * 终端默认按键排布构造工厂
 */
object TerminalAccessoryDefaults {

    /**
     * 构造标准的终端双排 16 键布局配置
     * 第一排 (8 键): ↹ (Tab)、CTRL、/、-、HOME、↑、END、PAUP
     * 第二排 (8 键): ≡、ALT、|、*、←、↓、→、PGDN
     */
    fun defaultKeyRows(
        actions: TerminalAccessoryActions,
        isCtrlActive: Boolean = false,
        isAltActive: Boolean = false
    ): List<List<AccessoryKeyItem>> {
        val row1 = listOf(
            AccessoryKeyItem(label = "↹", onClick = actions.onTab),
            AccessoryKeyItem(label = "|", onClick = actions.onPipe),
            AccessoryKeyItem(label = "/", onClick = actions.onSlash),
            AccessoryKeyItem(label = "-", onClick = actions.onDash),
            AccessoryKeyItem(label = "HOME", onClick = actions.onHome),
            AccessoryKeyItem(label = "↑", onClick = actions.onArrowUp),
            AccessoryKeyItem(label = "END", onClick = actions.onEnd),
            AccessoryKeyItem(label = "PAUP", onClick = actions.onPageUp)
        )

        val row2 = listOf(
            AccessoryKeyItem(label = "≡", onClick = actions.onMenu, isAccent = true),
            AccessoryKeyItem(label = "CTRL", onClick = actions.onCtrlToggle, isAccent = true, isActive = isCtrlActive),
            AccessoryKeyItem(label = "ALT", onClick = actions.onAltToggle, isAccent = true, isActive = isAltActive),
            AccessoryKeyItem(label = "*", onClick = actions.onStar),
            // 左右方向键开启 autoRepeat，支持按住连按持续移动光标
            AccessoryKeyItem(label = "←", onClick = actions.onArrowLeft, autoRepeat = true),
            AccessoryKeyItem(label = "↓", onClick = actions.onArrowDown),
            AccessoryKeyItem(label = "→", onClick = actions.onArrowRight, autoRepeat = true),
            AccessoryKeyItem(label = "PGDN", onClick = actions.onPageDown)
        )

        return listOf(row1, row2)
    }
}

/**
 * 数据驱动的模型驱动虚拟悬浮工具栏 (Model-Driven Terminal Accessory Bar)
 *
 * @param rows 按行组织的按键配置列表，支持任意多排、任意数量按键，具备极高复用度
 * @param modifier 外部修饰符
 */
@Composable
fun TerminalAccessoryBar(
    rows: List<List<AccessoryKeyItem>>,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = TerminalColors.AccessoryBarBackground,
        tonalElevation = 4.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .padding(horizontal = 4.dp, vertical = 3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            rows.forEach { keyRow ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    keyRow.forEach { keyItem ->
                        AccessoryKey(
                            item = keyItem,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

/**
 * 聚合 Actions 便捷重载方法
 */
@Composable
fun TerminalAccessoryBar(
    modifier: Modifier = Modifier,
    actions: TerminalAccessoryActions,
    isCtrlActive: Boolean = false,
    isAltActive: Boolean = false,
) {
    val rows = remember(actions, isCtrlActive, isAltActive) {
        TerminalAccessoryDefaults.defaultKeyRows(actions, isCtrlActive, isAltActive)
    }
    TerminalAccessoryBar(rows = rows, modifier = modifier)
}


/**
 * 单个按键 UI 渲染组件
 */
@Composable
private fun AccessoryKey(
    item: AccessoryKeyItem,
    modifier: Modifier = Modifier
) {
    var isPressed by remember { mutableStateOf(false) }

    val bgColor = when {
        item.isActive -> TerminalColors.KeyActive       // 激活状态：突出高亮青色
        isPressed -> TerminalColors.KeyPressed         // 按下/连按中即时视觉反馈
        item.isAccent -> TerminalColors.KeyAccent       // 特殊功能键
        else -> TerminalColors.KeyDefault              // 普通符号键
    }
    val textColor = when {
        item.isActive -> TerminalColors.KeyTextActive   // 激活高反差深色字体
        isPressed -> TerminalColors.KeyTextPressed     // 连按中绿色高亮文本
        item.isAccent -> TerminalColors.KeyTextAccent   // 强调色文本
        else -> TerminalColors.KeyTextDefault          // 常规白色文本
    }

    val clickModifier = if (item.autoRepeat) {
        Modifier.repeatingClickable(
            initialDelayMillis = item.initialDelayMillis,
            repeatIntervalMillis = item.repeatIntervalMillis,
            onPressedChange = { isPressed = it },
            onClick = item.onClick
        )
    } else {
        Modifier.clickable(onClick = item.onClick)
    }

    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .then(clickModifier),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = item.label,
            color = textColor,
            fontSize = if (item.label.length > 3) 10.sp else 12.sp,
            fontWeight = if (item.isActive || isPressed) FontWeight.Bold else FontWeight.Medium,
            fontFamily = FontFamily.Monospace
        )
    }
}

/**
 * 支持单次点击与长按连续触发 (Auto-Repeat) 的高复用 Modifier 扩展
 *
 * 特性：
 * 1. 单次点击立即响应，零延迟；
 * 2. 按住不松开时，在 initialDelayMillis 静默期后，按照 repeatIntervalMillis 循环持续触发；
 * 3. 手指松开、滑出或手势取消时，自动立即停止连按协程并复位按下状态。
 *
 * @param enabled 是否启用手势监听
 * @param initialDelayMillis 长按开始连按前的初始等待延迟（默认 350ms）
 * @param repeatIntervalMillis 连按循环的时间间隔（默认 50ms，约每秒 20 次）
 * @param onPressedChange 按下/抬起状态回调，用于 UI 视觉高亮
 * @param onClick 单击及每次连按触发时的回调
 */
fun Modifier.repeatingClickable(
    enabled: Boolean = true,
    initialDelayMillis: Long = 350L,
    repeatIntervalMillis: Long = 50L,
    onPressedChange: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit
): Modifier = this then RepeatingClickableElement(
    enabled = enabled,
    initialDelayMillis = initialDelayMillis,
    repeatIntervalMillis = repeatIntervalMillis,
    onPressedChange = onPressedChange,
    onClick = onClick
)

/**
 * [repeatingClickable] 的 ModifierNodeElement：替代旧版 composed 实现，
 * 消除每个按键实例的子组合（subcomposition）开销，节点随 Modifier 链复用。
 */
private data class RepeatingClickableElement(
    val enabled: Boolean,
    val initialDelayMillis: Long,
    val repeatIntervalMillis: Long,
    val onPressedChange: ((Boolean) -> Unit)?,
    val onClick: () -> Unit
) : ModifierNodeElement<RepeatingClickableNode>() {

    override fun create(): RepeatingClickableNode =
        // 注意：首次组合只走 create() 不走 update()，回调必须在构造时同步初始化，
        // 否则 onClick 永远停留在默认空 lambda（点击无效的根因）
        RepeatingClickableNode(
            enabled = enabled,
            onPressedChange = onPressedChange,
            onClick = onClick,
            initialDelayMillis = initialDelayMillis,
            repeatIntervalMillis = repeatIntervalMillis
        )

    override fun update(node: RepeatingClickableNode) {
        node.enabled = enabled
        node.onPressedChange = onPressedChange
        node.onClick = onClick
        // 对齐旧 composed 版行为：按压期间 enabled 变 false 时旧版会随 modifier 移除而 detach 节点停连发，
        // 新版节点仍在链上，需显式收尾（否则连发会持续到抬起）
        if (!enabled) node.stopRepeat()
    }
}

/**
 * 连按节点：按下瞬间触发一次，静默期后按间隔循环连发，抬起/取消/离屏时停止。
 *
 * 行为对齐 detectTapGestures(onPress = ...) 版本：
 * - 按下即触发（零延迟），不等待 touchSlop；
 * - 连发期间手指移动不中断（tryAwaitRelease 语义）；
 * - 抬起、手势取消或节点回收时统一收尾（取消连发 + onPressedChange(false)）。
 *
 * 使用约束：
 * - 本节点不消费指针事件（与 detectTapGestures 不同）：当前附件栏处于不可滚动容器内无影响；
 *   若将来移入可滚动/可拖拽容器，按压可能与父级手势冲突，届时需改为消费 down 事件。
 * - 多指触摸时第二根手指按下会重启连发循环（与旧版 detectTapGestures 行为一致，非回归）。
 */
private class RepeatingClickableNode(
    var enabled: Boolean,
    var onPressedChange: ((Boolean) -> Unit)?,
    var onClick: () -> Unit,
    private val initialDelayMillis: Long,
    private val repeatIntervalMillis: Long
    // 注：本版本 PointerInputModifierNode 并不继承 Modifier.Node，
    // 显式组合 Modifier.Node 以获取 coroutineScope / onReset / onDetach 生命周期
) : PointerInputModifierNode, Modifier.Node() {

    private var repeatJob: Job? = null
    private var pressed = false

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize
    ) {
        if (!enabled) return
        // 只在 Main pass 处理：Initial/Final pass 会重复收到同一次按下，导致单击多次触发（跳跃根因）。
        if (pass != PointerEventPass.Main) return
        // Compose 1.13：事件相位枚举已更名为 PointerEventType（Press/Release 对应旧版 Down/Up；
        // 取消事件同样以 Release 相位下发且 change.pressed 为 false，统一在 Release 分支收尾）
        when (pointerEvent.type) {
            PointerEventType.Press ->
                if (pointerEvent.changes.any { it.changedToDownIgnoreConsumed() }) {
                    onPressedChange?.invoke(true)
                    onClick()
                    pressed = true
                    repeatJob?.cancel()
                    repeatJob = coroutineScope.launch {
                        delay(initialDelayMillis.milliseconds)
                        while (isActive) {
                            onClick()
                            delay(repeatIntervalMillis.milliseconds)
                        }
                    }
                }

            PointerEventType.Release ->
                if (pressed && pointerEvent.changes.any { it.changedToUpIgnoreConsumed() }) {
                    stopRepeat()
                }

            else -> Unit
        }
    }

    override fun onReset() = stopRepeat()

    override fun onDetach() = stopRepeat()

    override fun onCancelPointerInput() = stopRepeat()

    /** 停止连发并复位按下状态（element.update 在 enabled 转 false 时也会调用） */
    fun stopRepeat() {
        repeatJob?.cancel()
        repeatJob = null
        if (pressed) {
            pressed = false
            onPressedChange?.invoke(false)
        }
    }
}
