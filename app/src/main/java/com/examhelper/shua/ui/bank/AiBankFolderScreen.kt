package com.examhelper.shua.ui.bank

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.examhelper.shua.ShuaApp
import com.examhelper.shua.data.db.QuestionBank
import com.examhelper.shua.ui.sound.Haptics
import com.examhelper.shua.ui.theme.ChipTone
import com.examhelper.shua.ui.theme.CompactTopBar
import com.examhelper.shua.ui.theme.GlassIconButton
import com.examhelper.shua.ui.theme.GlassSurface
import com.examhelper.shua.ui.theme.MonoText
import com.examhelper.shua.ui.theme.PaperCard
import com.examhelper.shua.ui.theme.SectionLabel
import com.examhelper.shua.ui.theme.SemanticChip
import com.examhelper.shua.ui.theme.safeBottomPadding
import com.examhelper.shua.ui.theme.safeTopPadding
import com.examhelper.shua.ui.theme.serifTitle
import com.examhelper.shua.ui.theme.shuaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 「AI出题」两级文件夹浏览器：
 * - category == null：一级文件夹页，按知识库名展示二级文件夹与正在进行的出题任务；
 * - category != null：二级文件夹页，展示该知识库各批次生成的独立题库，点击直接进普通题库详情页，
 *   右侧菜单支持「移动到主页 / 不显示在主页（二次确认）」「置顶」「编辑名称」「删除」。
 */
@Composable
fun AiBankFolderScreen(
    category: String? = null,
    onBack: () -> Unit,
    onOpenCategory: (String) -> Unit,
    onOpenBank: (Long) -> Unit,
    onOpenSession: (String) -> Unit,
    onStartAiPractice: (Long?) -> Unit
) {
    val vm: BankListViewModel = viewModel()
    val extra = shuaColors
    val allBanks by vm.banks.collectAsState()
    val sessions by remember { ShuaApp.instance.container.aiPracticeRepo.observeAllSessions() }
        .collectAsState(initial = emptyList())
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    val aiBanks = remember(allBanks) {
        allBanks.filter { it.aiCategory != null && !it.archived }
    }
    val generatingSessions = remember(sessions, category) {
        sessions.filter { s ->
            s.status == "GENERATING" && (category == null || s.kbName == category)
        }
    }

    var renamingBank by remember { mutableStateOf<QuestionBank?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deletingBank by remember { mutableStateOf<QuestionBank?>(null) }
    var hidingFromHomeBank by remember { mutableStateOf<QuestionBank?>(null) }

    val categoryKbId = remember(aiBanks, category) {
        if (category == null) null else aiBanks.firstOrNull { it.aiCategory == category }?.aiKbId
    }

    Column(Modifier.fillMaxSize().safeTopPadding().safeBottomPadding(minBottom = 10.dp)) {
        CompactTopBar(
            title = category ?: "AI出题",
            onBack = onBack
        ) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable {
                        Haptics.tap()
                        onStartAiPractice(categoryKbId)
                    }
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (category == null) "新建出题" else "继续出题",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }

        if (category == null) {
            // 一级：按知识库分类的二级文件夹列表
            val groups = remember(aiBanks) {
                aiBanks.groupBy { it.aiCategory!! }
                    .entries
                    .sortedByDescending { (_, list) -> list.maxOfOrNull { it.updatedAt } ?: 0L }
            }

            if (groups.isEmpty() && generatingSessions.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 32.dp)
                    ) {
                        Text("还没有 AI 出题记录", style = serifTitle(18.sp, FontWeight.Medium))
                        Text(
                            "基于已有知识库或上传文档生成练习题后，会自动按知识库归类保存在这里",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = { onStartAiPractice(null) }, shape = RoundedCornerShape(14.dp)) {
                            Text("立即 AI 出题")
                        }
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (generatingSessions.isNotEmpty()) {
                        item(key = "gen_header") {
                            SectionLabel("正在生成", trailing = "${generatingSessions.size} 个任务")
                        }
                        items(generatingSessions, key = { "gen_${it.id}" }) { s ->
                            GlassSurface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                elevation = 6.dp,
                                onClick = { onOpenSession(s.id) }
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        SemanticChip("生成中", ChipTone.Amber)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            s.title,
                                            style = serifTitle(15.sp, FontWeight.Medium),
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        MonoText("${s.generatedCount}/${s.totalCount}", size = 12.sp, color = extra.terracottaDeep)
                                    }
                                    if (s.totalCount > 0 && s.generatedCount > 0) {
                                        LinearProgressIndicator(
                                            progress = { (s.generatedCount.toFloat() / s.totalCount).coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    } else {
                                        LinearProgressIndicator(Modifier.fillMaxWidth())
                                    }
                                    Text(
                                        s.progressMessage ?: "点击查看实时进度与题目预览",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (groups.isNotEmpty()) {
                        item(key = "kb_folders_header") {
                            SectionLabel("按知识库分类", trailing = "${groups.size} 个文件夹")
                        }
                        items(groups, key = { it.key }) { (catName, list) ->
                            val totalQ = list.sumOf { it.questionCount }
                            val latestAt = list.maxOfOrNull { it.updatedAt } ?: 0L
                            val onHomeCount = list.count { it.showOnHome }
                            PaperCard(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    Haptics.tap()
                                    onOpenCategory(catName)
                                }
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(13.dp))
                                            .background(extra.terracottaSoft),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Filled.Folder,
                                            contentDescription = null,
                                            tint = extra.terracotta,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                catName,
                                                style = serifTitle(16.sp, FontWeight.Medium),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (onHomeCount > 0) {
                                                Spacer(Modifier.width(6.dp))
                                                SemanticChip("${onHomeCount} 个在主页", ChipTone.Brand)
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            MonoText("${list.size} 批 · $totalQ 题")
                                            if (latestAt > 0L) {
                                                Text(" · ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                                Text(
                                                    fmt.format(Date(latestAt)),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.outline
                                                )
                                            }
                                        }
                                    }
                                    Icon(
                                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.outline,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // 二级：某个知识库下各批次生成的独立题库列表
            val batches = remember(aiBanks, category) {
                aiBanks.filter { it.aiCategory == category }
                    .sortedWith(compareByDescending<QuestionBank> { it.pinned }.thenByDescending { it.createdAt })
            }

            if (batches.isEmpty() && generatingSessions.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("该知识库暂无批次题库", style = serifTitle(17.sp, FontWeight.Medium))
                        Button(onClick = { onStartAiPractice(categoryKbId) }, shape = RoundedCornerShape(14.dp)) {
                            Text("立即生成练习题")
                        }
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(generatingSessions, key = { "gen_${it.id}" }) { s ->
                        GlassSurface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            elevation = 6.dp,
                            onClick = { onOpenSession(s.id) }
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    SemanticChip("生成中", ChipTone.Amber)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        s.title,
                                        style = serifTitle(15.sp, FontWeight.Medium),
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    MonoText("${s.generatedCount}/${s.totalCount}", size = 12.sp, color = extra.terracottaDeep)
                                }
                                Text(
                                    s.progressMessage ?: "点击查看实时预览",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    item(key = "batch_header") {
                        SectionLabel("生成批次", trailing = "${batches.size} 组 · 点击进入做题")
                    }

                    items(batches, key = { it.id }) { bank ->
                        AiBatchBankCard(
                            bank = bank,
                            timeText = fmt.format(Date(bank.createdAt)),
                            onClick = {
                                Haptics.tap()
                                onOpenBank(bank.id)
                            },
                            onMoveToHome = { vm.setShowOnHome(bank.id, true) },
                            onHideFromHome = { hidingFromHomeBank = bank },
                            onPin = { vm.setPinned(bank.id, !bank.pinned) },
                            onRename = {
                                renamingBank = bank
                                renameText = bank.name
                            },
                            onDelete = { deletingBank = bank }
                        )
                    }
                }
            }
        }
    }

    // 重命名弹窗
    renamingBank?.let { bank ->
        AlertDialog(
            onDismissRequest = { renamingBank = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text("编辑名称", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("题库名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.renameBank(bank.id, renameText)
                        renamingBank = null
                    },
                    enabled = renameText.trim().isNotEmpty()
                ) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { renamingBank = null }) { Text("取消") } }
        )
    }

    // 「不显示在主页」二次确认
    hidingFromHomeBank?.let { bank ->
        AlertDialog(
            onDismissRequest = { hidingFromHomeBank = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text("不在主页显示？", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = {
                Text(
                    "确定不在题库主页显示「${bank.name}」？题库及刷题记录不会被删除，仍可在「AI出题 → ${bank.aiCategory ?: "知识库"}」文件夹内随时查看。",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(onClick = {
                    vm.setShowOnHome(bank.id, false)
                    hidingFromHomeBank = null
                }) { Text("确认隐藏") }
            },
            dismissButton = { TextButton(onClick = { hidingFromHomeBank = null }) { Text("取消") } }
        )
    }

    // 删除确认
    deletingBank?.let { bank ->
        AlertDialog(
            onDismissRequest = { deletingBank = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text("删除题库", style = serifTitle(18.sp, FontWeight.Medium)) },
            text = {
                Text(
                    "确定删除「${bank.name}」？该批次的 ${bank.questionCount} 道题目、进度与错题记录都会被删除，不可恢复。",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteBank(bank.id)
                    deletingBank = null
                }) { Text("删除", color = extra.sage) }
            },
            dismissButton = { TextButton(onClick = { deletingBank = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun AiBatchBankCard(
    bank: QuestionBank,
    timeText: String,
    onClick: () -> Unit,
    onMoveToHome: () -> Unit,
    onHideFromHome: () -> Unit,
    onPin: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val extra = shuaColors
    var menuOpen by remember(bank.id) { mutableStateOf(false) }

    PaperCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            Modifier.padding(16.dp).height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .width(5.dp)
                    .fillMaxHeight()
                    .heightIn(min = 42.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Brush.verticalGradient(listOf(extra.amber, extra.terracotta.copy(alpha = 0.35f))))
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (bank.pinned) {
                        Icon(
                            Icons.Filled.PushPin,
                            contentDescription = "已置顶",
                            tint = extra.terracotta,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        bank.name,
                        style = serifTitle(15.sp, FontWeight.Medium),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (bank.showOnHome) {
                        Spacer(Modifier.width(6.dp))
                        SemanticChip("主页已显示", ChipTone.Brand)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MonoText("${bank.questionCount} 题")
                    Text(" · ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    Text(timeText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
            }
            Box {
                GlassIconButton(
                    icon = Icons.Filled.MoreVert,
                    contentDescription = "更多操作",
                    onClick = { menuOpen = true }
                )
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (bank.showOnHome) {
                        DropdownMenuItem(
                            text = { Text("不显示在主页") },
                            leadingIcon = { Icon(Icons.Filled.VisibilityOff, contentDescription = null) },
                            onClick = { menuOpen = false; onHideFromHome() }
                        )
                    } else {
                        DropdownMenuItem(
                            text = { Text("移动到主页") },
                            leadingIcon = { Icon(Icons.Filled.Home, contentDescription = null) },
                            onClick = { menuOpen = false; onMoveToHome() }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(if (bank.pinned) "取消置顶" else "置顶") },
                        leadingIcon = { Icon(Icons.Filled.PushPin, contentDescription = null) },
                        onClick = { menuOpen = false; onPin() }
                    )
                    DropdownMenuItem(
                        text = { Text("编辑名称") },
                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                        onClick = { menuOpen = false; onRename() }
                    )
                    DropdownMenuItem(
                        text = { Text("删除", color = extra.sage) },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = extra.sage) },
                        onClick = { menuOpen = false; onDelete() }
                    )
                }
            }
        }
    }
}
