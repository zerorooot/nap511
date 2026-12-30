package github.zerorooot.nap511.terminal.viewmodel

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import github.zerorooot.nap511.terminal.engine.TerminalLineEditor

/**
 * Readline / Linux 风格快捷键处理器（自 [TerminalViewModel] 抽出）。
 *
 * 处理器体经 `with(vm)` 在 [TerminalViewModel] 接收者上执行——inputState/ghostText 等
 * 快照态与 resetModifiers/commandExecutor 等方法的裸引用直接解析到 VM，迁移零重写。
 * VM 保留同名公开方法委托本类，TerminalScreen 调用链不变；编辑辅助（insertCharacter/
 * moveCursorX）、clearScreen、getAllTerminalText、handleTabPress 属通用输入而非快捷键，留 VM。
 */
class TerminalReadlineKeys(
    private val vm: TerminalViewModel,
) {

    /**
     * Ctrl+C:
     * - 执行中：取消当前运行的协程 Job 并输出 "^C"
     * - 空闲中：带 "^C" 归档当前行到历史记录，另起新提示符
     */
    fun handleCtrlC() = with(vm) {
        resetModifiers()
        dismissCompletionBar()
        historyNavigator.resetPointer()
        lastSubmittedText = ""
        if (commandExecutor.cancelExecution()) {
            appendTerminalLine(TerminalLine("^C", TerminalLineType.Output.TEXT))
        } else {
            val raw = inputState.text
            appendTerminalLine(
                TerminalLine(
                    "${contextPromptText()}\n$ $raw^C",
                    TerminalLineType.System.COMMAND
                )
            )
            inputState = TextFieldValue("")
            ghostText = ""
        }
    }

    /** Ctrl+U: 清除光标至行首 */
    fun handleCtrlU() = with(vm) {
        resetModifiers()
        inputState = TerminalLineEditor.deleteToBeginning(inputState)
        updateGhostText(inputState.text, inputState.selection.end)
    }

    /** Ctrl+K: 清除光标至行尾 */
    fun handleCtrlK() = with(vm) {
        resetModifiers()
        inputState = TerminalLineEditor.deleteToEnd(inputState)
        updateGhostText(inputState.text, inputState.selection.end)
    }

    /** Ctrl+W: 向前删除一个词 */
    fun handleCtrlW() = with(vm) {
        resetModifiers()
        inputState = TerminalLineEditor.deleteWordBackward(inputState)
        updateGhostText(inputState.text, inputState.selection.end)
    }

    /** Ctrl+L: 清屏 */
    fun handleCtrlL() = with(vm) {
        resetModifiers()
        clearScreen()
    }

    /** Ctrl+A: 光标移到行首 */
    fun handleCtrlA() = with(vm) {
        resetModifiers()
        inputState = TerminalLineEditor.moveCursorHome(inputState)
        ghostText = ""
    }

    /** Ctrl+E: 光标移到行尾 */
    fun handleCtrlE() {
        with(vm) {
            resetModifiers()
            if (ghostText.isNotEmpty() && inputState.selection.end == inputState.text.length) {
                acceptGhostText()
            } else {
                inputState = TerminalLineEditor.moveCursorEnd(inputState)
                updateGhostText(inputState.text, inputState.selection.end)
            }
        }
    }

    /** Ctrl+D: 输入为空时退出终端；输入非空时向后删除一个字符 */
    fun handleCtrlD(onExit: () -> Unit) = with(vm) {
        resetModifiers()
        if (inputState.text.isEmpty()) {
            onExit()
        } else {
            inputState = TerminalLineEditor.deleteCharacterForward(inputState)
            updateGhostText(inputState.text, inputState.selection.end)
        }
    }

    /** Ctrl+Left: 光标向左跳跃一个单词 */
    fun handleCtrlLeft() = with(vm) {
        resetModifiers()
        inputState = TerminalLineEditor.moveWordBackward(inputState)
        ghostText = ""
    }

    /** Ctrl+Right: 光标向右跳跃一个单词（若光标在行尾且存在幽灵文本，则采纳幽灵文本的下一个单词） */
    fun handleCtrlRight() {
        with(vm) {
            resetModifiers()
            if (inputState.selection.end == inputState.text.length && ghostText.isNotEmpty()) {
                acceptNextWordOfGhostText()
            } else {
                inputState = TerminalLineEditor.moveWordForward(inputState)
                updateGhostText(inputState.text, inputState.selection.end)
            }
        }
    }

    /** Alt+B: 光标后退一个单词 */
    fun handleAltB() = with(vm) {
        resetModifiers()
        inputState = TerminalLineEditor.moveWordBackward(inputState)
        ghostText = ""
    }

    /** Alt+F: 光标前进一个单词（若光标在行尾且存在幽灵文本，则采纳幽灵文本的下一个单词） */
    fun handleAltF() {
        with(vm) {
            resetModifiers()
            if (inputState.selection.end == inputState.text.length && ghostText.isNotEmpty()) {
                acceptNextWordOfGhostText()
            } else {
                inputState = TerminalLineEditor.moveWordForward(inputState)
                updateGhostText(inputState.text, inputState.selection.end)
            }
        }
    }

    /** Alt+D: 向后删除一个单词 */
    fun handleAltD() = with(vm) {
        resetModifiers()
        inputState = TerminalLineEditor.deleteWordForward(inputState)
        updateGhostText(inputState.text, inputState.selection.end)
    }

    /** Alt+Backspace: 向前删除一个单词 */
    fun handleAltBackspace() = with(vm) {
        resetModifiers()
        inputState = TerminalLineEditor.deleteWordBackward(inputState)
        updateGhostText(inputState.text, inputState.selection.end)
    }

    /** Alt+.: 提取上一条历史命令的最后一个参数并插入 */
    fun handleAltDot() = with(vm) {
        resetModifiers()
        val lastCmd = historyNavigator.lastCommand
        val lastArg = TerminalLineEditor.extractLastArgument(lastCmd)
        if (!lastArg.isNullOrEmpty()) {
            inputState = TerminalLineEditor.insertTextAtCursor(inputState, lastArg)
            updateGhostText(inputState.text, inputState.selection.end)
        }
    }

    // 历史命令漫游 (↑ / ↓)
    fun navigateHistoryUp() = with(vm) {
        val target = historyNavigator.navigateUp(inputState.text)
        if (target != null) {
            inputState = TextFieldValue(target, selection = TextRange(target.length))
            ghostText = ""
        }
    }

    fun navigateHistoryDown() = with(vm) {
        val target = historyNavigator.navigateDown()
        if (target != null) {
            inputState = TextFieldValue(target, selection = TextRange(target.length))
            ghostText = ""
        }
    }
}