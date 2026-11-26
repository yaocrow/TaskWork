package com.taskwork.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.CreamBackground
import com.taskwork.core.ui.theme.CreamCard
import com.taskwork.core.ui.theme.InkPrimary
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.SakuraPinkSoft
import com.taskwork.core.ui.theme.SoftOutline
import com.taskwork.data.prompts.PromptTemplate
import com.taskwork.data.prompts.PromptTemplateRules

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PromptTemplateSheet(
    templates: List<PromptTemplate>,
    onDismiss: () -> Unit,
    onInsert: (PromptTemplate) -> Unit,
    onCreate: (String, String) -> Unit,
    onUpdate: (String, String, String) -> Unit,
    onDelete: (String, String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by rememberSaveable { mutableStateOf("") }
    var editorTarget by remember { mutableStateOf<PromptTemplate?>(null) }
    var editorIsNew by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<PromptTemplate?>(null) }

    val filtered = remember(templates, query) {
        val needle = query.trim()
        if (needle.isEmpty()) templates
        else templates.filter {
            it.title.contains(needle, ignoreCase = true) ||
                it.prompt.contains(needle, ignoreCase = true)
        }
    }
    val builtIns = filtered.filter { it.builtIn }
    val custom = filtered.filterNot { it.builtIn }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CreamBackground,
        contentColor = InkPrimary,
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 8.dp)
                    .size(width = 44.dp, height = 5.dp)
                    .clip(CircleShape)
                    .background(SoftOutline)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "常用指令",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = InkPrimary
                    )
                    Text(
                        "点一下插入输入框，不会自动发送",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "关闭常用指令", tint = InkSecondary)
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(80) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                placeholder = { Text("搜索名称或内容") },
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = null, tint = InkSecondary)
                },
                trailingIcon = if (query.isNotBlank()) {
                    {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "清空搜索", tint = InkSecondary)
                        }
                    }
                } else {
                    null
                }
            )
            Spacer(Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (builtIns.isNotEmpty()) {
                    item(key = "builtin-header") {
                        SectionLabel("内置指令", "${builtIns.size} 个")
                    }
                    items(builtIns, key = { it.id }) { template ->
                        TemplateRow(
                            template = template,
                            onInsert = { onInsert(template) },
                            onEdit = null,
                            onDelete = null
                        )
                    }
                }
                item(key = "custom-header") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionLabel(
                            "我的模板",
                            if (custom.isEmpty()) "还没有" else "${custom.size} 个",
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                editorTarget = PromptTemplate("", "", "", false)
                                editorIsNew = true
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("新建")
                        }
                    }
                }
                if (custom.isEmpty()) {
                    item(key = "custom-empty") {
                        Text(
                            if (query.isBlank()) {
                                "把经常重复的要求存成模板，下次点一下就能用。"
                            } else {
                                "没有匹配的自定义模板。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary,
                            modifier = Modifier.padding(vertical = 10.dp)
                        )
                    }
                } else {
                    items(custom, key = { it.id }) { template ->
                        TemplateRow(
                            template = template,
                            onInsert = { onInsert(template) },
                            onEdit = {
                                editorTarget = template
                                editorIsNew = false
                            },
                            onDelete = { deleteTarget = template }
                        )
                    }
                }
                if (builtIns.isEmpty() && custom.isEmpty() && query.isNotBlank()) {
                    item(key = "no-results") {
                        Text(
                            "没有找到「$query」相关的模板。",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary,
                            modifier = Modifier.padding(vertical = 14.dp)
                        )
                    }
                }
                item(key = "bottom-space") {
                    Spacer(Modifier.height(8.dp))
                }
            }
            OutlinedButton(
                onClick = {
                    editorTarget = PromptTemplate("", "", "", false)
                    editorIsNew = true
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("新建自定义模板")
            }
        }
    }

    editorTarget?.let { target ->
        PromptTemplateEditorDialog(
            initial = target,
            isNew = editorIsNew,
            onDismiss = { editorTarget = null },
            onSave = { title, prompt ->
                if (editorIsNew) onCreate(title, prompt)
                else onUpdate(target.id, title, prompt)
                editorTarget = null
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除模板") },
            text = { Text("「${target.title}」会从我的模板中移除，已插入输入框的内容不受影响。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(target.id, target.title)
                        deleteTarget = null
                    }
                ) {
                    Text("删除", color = CoralRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun SectionLabel(title: String, count: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = InkPrimary
        )
        Spacer(Modifier.size(6.dp))
        Text(count, style = MaterialTheme.typography.labelSmall, color = InkSecondary)
    }
}

@Composable
private fun TemplateRow(
    template: PromptTemplate,
    onInsert: () -> Unit,
    onEdit: (() -> Unit)?,
    onDelete: (() -> Unit)?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onInsert)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.Top
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    template.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (template.builtIn) {
                    Spacer(Modifier.size(6.dp))
                    Surface(
                        color = SakuraPinkSoft.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text(
                            "内置",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkSecondary,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                template.prompt.replace('\n', ' ').trim(),
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.size(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            onEdit?.let {
                IconButton(onClick = it, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = "编辑模板", tint = InkSecondary)
                }
            }
            onDelete?.let {
                IconButton(onClick = it, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "删除模板",
                        tint = CoralRed
                    )
                }
            }
            IconButton(onClick = onInsert, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = "插入「${template.title}」",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun PromptTemplateEditorDialog(
    initial: PromptTemplate,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var title by rememberSaveable(initial.id, isNew) { mutableStateOf(initial.title) }
    var prompt by rememberSaveable(initial.id, isNew) { mutableStateOf(initial.prompt) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "新建模板" else "编辑模板") },
        text = {
            Column {
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it.take(PromptTemplateRules.MAX_TITLE_CHARS)
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("名称") },
                    placeholder = { Text("例如：代码审查") },
                    supportingText = {
                        Text("${title.length}/${PromptTemplateRules.MAX_TITLE_CHARS}")
                    }
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = prompt,
                    onValueChange = {
                        prompt = it.take(PromptTemplateRules.MAX_PROMPT_CHARS)
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 150.dp),
                    minLines = 5,
                    maxLines = 9,
                    label = { Text("指令内容") },
                    placeholder = { Text("描述你希望模型怎么处理内容") },
                    supportingText = {
                        Text("${prompt.length}/${PromptTemplateRules.MAX_PROMPT_CHARS}")
                    },
                    isError = error != null
                )
                error?.let {
                    Text(
                        it,
                        color = CoralRed,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                Text(
                    "模板只插入输入框，不会自动发送。",
                    color = InkSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val validated = PromptTemplateRules.validate(title, prompt)
                    when (validated) {
                        is PromptTemplateRules.Result.Invalid -> error = validated.message
                        is PromptTemplateRules.Result.Valid -> onSave(validated.title, validated.prompt)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text(if (isNew) "保存" else "更新")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
        containerColor = CreamCard
    )
}
