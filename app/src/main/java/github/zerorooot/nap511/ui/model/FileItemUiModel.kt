package github.zerorooot.nap511.ui.model

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import github.zerorooot.nap511.data.model.FileBean

/**
 * 当前高亮（最近点击）文件 id 的共享状态：由文件屏以 State 形态下发、条目层读取计算高亮。
 * 高亮不进列表数据模型——避免点击触发全表 FileItemUiModel 重建与屏级重组；
 * 取值变更时仅读取它的可见条目重组。
 */
val LocalHighlightedFileId = compositionLocalOf<State<String?>> { mutableStateOf(null) }

/**
 * 文件列表项专属表现层模型（严格不可变）
 * 聚合纯净的文件元数据与瞬态交互状态，保证 Compose 编译器识别为强稳定
 */
@Immutable
data class FileItemUiModel(
    val fileBean: FileBean,
    val isSelected: Boolean = false
)
