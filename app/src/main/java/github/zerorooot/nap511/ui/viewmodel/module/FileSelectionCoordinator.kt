package github.zerorooot.nap511.ui.viewmodel.module

import com.elvishew.xlog.XLog
import github.zerorooot.nap511.data.model.FileBean
import github.zerorooot.nap511.data.model.uniqueId
import github.zerorooot.nap511.ui.viewmodel.store.FileUiStateHolder

/**
 * 文件多选状态机（内聚性拆分：自 [FileBrowserModule] 抽出）。
 *
 * 封装选择集合（selectedFileIds）与多选模式（isLongClickState）及联动 appBarTitle 的全部状态迁移；
 * 所有方法经 [FileUiStateHolder] 操作内容态，仅依赖 stateHolder——与文件浏览/分页/导航职责解耦。
 * [FileBrowserModule] 保留同名公开方法委托本类，FileViewModel/UI 调用链不变。
 */
class FileSelectionCoordinator(
    private val stateHolder: FileUiStateHolder,
) {

    fun selectToUp() {
        stateHolder.updateContentState {
            val firstSelectedIndex = fileBeanList.indexOfFirst { it.uniqueId in selectedFileIds }
            if (firstSelectedIndex == -1) return@updateContentState this

            val newlySelected = fileBeanList.take(firstSelectedIndex + 1).map { it.uniqueId }
            val newSelectedIds = selectedFileIds + newlySelected
            copy(
                selectedFileIds = newSelectedIds,
                appBarTitle = newSelectedIds.size.toString()
            )
        }
    }

    fun selectToDown() {
        stateHolder.updateContentState {
            val firstSelectedIndex = fileBeanList.indexOfFirst { it.uniqueId in selectedFileIds }
            if (firstSelectedIndex == -1) return@updateContentState this

            val newlySelected = fileBeanList.drop(firstSelectedIndex).map { it.uniqueId }
            val newSelectedIds = selectedFileIds + newlySelected
            copy(
                selectedFileIds = newSelectedIds,
                appBarTitle = newSelectedIds.size.toString()
            )
        }
    }

    fun selectReverse() {
        stateHolder.updateContentState {
            val allIds = fileBeanList.map { it.uniqueId }.toSet()
            val newSelectedIds = allIds - selectedFileIds
            val count = newSelectedIds.size
            copy(
                selectedFileIds = newSelectedIds,
                appBarTitle = count.toString()
            )
        }
    }

    fun select(fileBean: FileBean) {
        toggleSelect(fileBean)
    }

    fun select(index: Int) {
        stateHolder.currentContentState.fileBeanList.getOrNull(index)?.let { select(it) }
    }

    fun toggleSelect(fileBean: FileBean) {
        stateHolder.updateContentState {
            val uid = fileBean.uniqueId
            val newSelectedIds = if (uid in selectedFileIds) {
                selectedFileIds - uid
            } else {
                selectedFileIds + uid
            }
            val count = newSelectedIds.size
            copy(
                selectedFileIds = newSelectedIds,
                appBarTitle = count.toString()
            )
        }
    }

    fun toggleSelect(index: Int) {
        stateHolder.currentContentState.fileBeanList.getOrNull(index)?.let { toggleSelect(it) }
    }

    fun startMultiSelect(fileBean: FileBean) {
        stateHolder.updateContentState {
            val newSelectedIds = selectedFileIds + fileBean.uniqueId
            copy(
                isLongClickState = true,
                selectedFileIds = newSelectedIds,
                appBarTitle = newSelectedIds.size.toString()
            )
        }
    }

    fun startMultiSelect(index: Int) {
        stateHolder.currentContentState.fileBeanList.getOrNull(index)?.let { startMultiSelect(it) }
    }

    fun toggleSelectAll() {
        stateHolder.updateContentState {
            val isAll =
                fileBeanList.isNotEmpty() && fileBeanList.all { it.uniqueId in selectedFileIds }
            val newSelectedIds = if (isAll) emptySet() else fileBeanList.map { it.uniqueId }.toSet()
            val count = newSelectedIds.size
            copy(
                selectedFileIds = newSelectedIds,
                appBarTitle = count.toString(),
                isLongClickState = true // 保留多选状态机，便于继续点选
            )
        }
        XLog.d("toggleSelectAll: 切换全选状态，当前选中数: ${stateHolder.currentContentState.appBarTitle}")
    }

    fun clearSelection() {
        stateHolder.updateContentState {
            copy(
                selectedFileIds = emptySet(),
                isLongClickState = false,
                appBarTitle = source.appName
            )
        }
    }

    fun recoverFromLongPress() {
        clearSelection()
    }
}