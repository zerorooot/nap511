package github.zerorooot.nap511.ui.components.item

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.ui.dialog.BaseDialog

// 分组标题组件
@Composable
fun PreferenceCategoryHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp)
    )
}

// 1. 普通点击项（如：重启应用、离线下载验证）
@Composable
fun PreferenceItem(
    title: String,
    summary: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit = {},
    trailing: @Composable (() -> Unit)? = null   // 新增：尾部动作（如清除按钮），默认 null
) {
    ListItem(
        onClick = onClick,
        enabled = enabled,
        supportingContent = summary?.let { { Text(text = it) } },
        trailingContent = trailing,
    ) {
        Text(text = title)
    }
}

// 2. 开关选项（如：屏幕自动旋转、日志记录）
@Composable
fun SwitchPreferenceItem(
    title: String,
    summary: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    ListItem(
        onClick = { onCheckedChange(!checked) },
        enabled = enabled,
        supportingContent = summary?.let { { Text(text = it) } },
        trailingContent = {
            Switch(
                checked = checked,
                enabled = enabled,
                onCheckedChange = onCheckedChange
            )
        },
    ) {
        Text(text = title)
    }
}

// 3. 弹窗输入选项（如：修改 uid、password、aria2地址等）
@Composable
fun EditTextPreferenceItem(
    title: String,
    summary: String,
    value: String,
    label: String = title, // 默认使用 title 作为 输入框 label
    isNumber: Boolean = false,
    enabled: Boolean = true,
    onValueSave: (String) -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }

    ListItem(
        onClick = { showDialog = true },
        enabled = enabled,
        supportingContent = { Text(text = summary) },
    ) {
        Text(text = title)
    }

    if (showDialog) {
        BaseDialog(
            title = title,
            label = label,
            context = value,
            keyboardOptions = if (isNumber) {
                KeyboardOptions(keyboardType = KeyboardType.Number)
            } else {
                KeyboardOptions.Default
            },
            enter = { result ->
                showDialog = false // 无论确认还是取消，都关闭 Dialog
                if (result != null) {
                    onValueSave(result) // 仅在用户确认输入时保存
                }
            }
        )
    }
}

@Composable
fun ListPreferenceItem(
    title: String,
    value: String,
    entries: Array<String>,
    entryValues: Array<String>,
    enabled: Boolean = true,
    onValueSave: (String) -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }

    ListItem(
        onClick = { showDialog = true },
        enabled = enabled,
        supportingContent = { Text(text = value) },
    ) {
        Text(text = title)
    }

    if (showDialog && enabled) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(text = title) },
            text = {
                Column {
                    entries.forEachIndexed { index, entry ->
                        val entryValue = entryValues.getOrNull(index) ?: entry
                        val selected = entryValue == value
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onValueSave(entryValue)
                                    showDialog = false
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = {
                                    onValueSave(entryValue)
                                    showDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = entry)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("取消")
                }
            }
        )
    }
}