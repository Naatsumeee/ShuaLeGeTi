package com.examhelper.shua.ui.import_

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import com.examhelper.shua.data.db.ImportJob
import com.examhelper.shua.data.importjob.*
import com.examhelper.shua.data.ocr.*
import com.examhelper.shua.data.storage.OcrCache
import kotlinx.coroutines.*
import java.io.File
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextDecoration
import kotlinx.coroutines.sync.withLock

@Composable fun AdvancedOptions(pdf:Boolean,s:ImportViewModel.UiState,vm:ImportViewModel) {
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        TextButton({ open = !open }) { Text(if (open) "收起高级选项" else "高级选项 ▾") }
        if (!open) return@Column
        if (s.ocrEngine != "mlkit") TierPicker(s.ocrTier, vm::setOcrTier, true)
        if (pdf) {
            Text("PDF 识别方式", style = MaterialTheme.typography.titleSmall)
            listOf("智能判断", "强制 OCR（跳过缓存）", "仅提取文字层（可能遗漏扫描页）").forEachIndexed { i, label ->
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { vm.options(i, s.checkFirst) },
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(s.pdfMode == i, null, Modifier.padding(end = 10.dp))
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        ReviewOption("是否复核OCR结果", "解析前先检查原文，仅本次生效", s.checkFirst) {
            vm.options(s.pdfMode, it)
        }
        if ((pdf || s.pendingImageBatchDir != null) && s.pdfMode != 2 && !s.checkFirst) {
            ReviewOption("边识别边解析", "仅 AI 解析生效，提前发送的分段可能计费", s.overlapAi) {
                vm.options(s.pdfMode, false, it)
            }
        }
    }
}

@Composable private fun ReviewOption(title: String, hint: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { change(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, change)
    }
}

@Composable fun DetailText(info:String) {
    var open by remember { mutableStateOf(false) }
    TextButton({open=!open}) { Text(if(open)"收起运行信息" else "详细运行信息 ▾") }
    if(open) Text(info,style=MaterialTheme.typography.bodySmall)
}

@Composable
fun PendingReview(job: ImportJob, vm: ImportViewModel, close: () -> Unit, discard: () -> Unit) {
    val context = LocalContext.current
    val store = remember(job.id) { ReviewStore(context, job.id) }
    val notes by produceState<Map<Int, String>?>(null, job.id) {
        value = withContext(Dispatchers.IO) { runCatching { store.notes() }.getOrDefault(emptyMap()) }
    }
    val report = notes
    if (report.isNullOrEmpty()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            TextButton(close) { Text("返回") }
            if (report == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else {
                Text("复核文件已失效，请重新导入")
                OutlinedButton(discard) { Text("舍弃") }
            }
        }
        return
    }
    ReviewBody(job, store, report, close, { vm.restart(job) }, discard)
}

// After parsing, offer corrections only for files whose owner opted into inspection.
@Composable fun ReviewCard(job: ImportJob, vm: ImportViewModel) {
    if (job.stage != "DONE") return
    val ctx = LocalContext.current
    val store = remember(job.id) { ReviewStore(ctx, job.id) }
    val notes by produceState<Map<Int, String>>(emptyMap(), job.updatedAt) {
        value = withContext(Dispatchers.IO) {
            runCatching { if (store.reviewRequested) store.notes() else emptyMap() }.getOrDefault(emptyMap())
        }
    }
    if (notes.isEmpty()) return
    var show by remember { mutableStateOf(false) }
    TextButton({ show = true }) { Text("校对原文 · " + job.sourceName, maxLines = 1) }
    if (show) Dialog({}, DialogProperties(usePlatformDefaultWidth=false, dismissOnClickOutside=false, dismissOnBackPress=false)) {
        ReviewBody(job, store, notes, { show=false }, { show=false; vm.restart(job) })
    }
}

private fun ReviewStore.image(job:ImportJob,n:Int,hd:Boolean):Bitmap {
    val meta=requireNotNull(ImportPipelineWorker.loadMeta(ctx,id))
    val uri=meta.imageBatchDir?.let { dir -> File(dir).listFiles()?.filter { it.isFile }?.sortedBy { it.name }?.getOrNull(n-1)?.let(Uri::fromFile) }
        ?:meta.stagedSourcePath?.let(::File)?.takeIf { it.exists() }?.let(Uri::fromFile)
        ?:Uri.parse(requireNotNull(meta.sourceUri))
    val width=if(hd) 2200 else 1400
    if(job.sourceName.contains(".pdf",true)) {
        requireNotNull(ctx.contentResolver.openFileDescriptor(uri,"r")).use { fd ->
            PdfRenderer(fd).use { renderer ->
                renderer.openPage(n-1).use { page ->
                    val scale=minOf(width.toFloat()/page.width,kotlin.math.sqrt(6000000f/page.width/page.height),8192f/page.height)
                    val b=Bitmap.createBitmap((scale*page.width).toInt().coerceAtLeast(1),(scale*page.height).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                    b.eraseColor(android.graphics.Color.WHITE)
                    page.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    return b
                }
            }
        }
    }
    val opt=BitmapFactory.Options().apply { inJustDecodeBounds=true }
    ctx.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it,null,opt) }
    opt.inJustDecodeBounds=false
    opt.inSampleSize=1
    while(opt.outWidth.toLong()*opt.outHeight/opt.inSampleSize/opt.inSampleSize>6000000 || opt.outWidth/opt.inSampleSize>width*2) opt.inSampleSize*=2
    return requireNotNull(ctx.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it,null,opt) })
}

@Composable private fun ReviewBody(job:ImportJob,store:ReviewStore,notes:Map<Int,String>,close:()->Unit,continueJob:()->Unit, discard: (() -> Unit)? = null) {
    var parseMode by remember { mutableStateOf<String?>(null) }
    val scope=rememberCoroutineScope()
    var pages by remember { mutableStateOf<Map<Int,String>>(emptyMap()) }
    val edits=remember { mutableStateMapOf<Int,String>() }
    val candidates=remember { mutableStateMapOf<Int,String>() }
    var n by remember { mutableStateOf<Int?>(null) }
    var filter by remember { mutableIntStateOf(0) }
    var selection by remember { mutableStateOf(setOf<Int>()) }
    var showRange by remember { mutableStateOf(false) }
    var range by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var method by remember { mutableStateOf(false) }
    var prompt by remember { mutableStateOf("") }
    var submit by remember { mutableStateOf<()->Unit>({}) }
    fun work(block:suspend ()->Unit) {
        if(busy)return
        busy=true
        error=""
        scope.launch {
            try { block() } catch(e:CancellationException){throw e}
            catch(e:Exception){error=e.message ?: "操作失败，请检查原文件"}
            finally { busy=false }
        }
    }
    var source by remember { mutableStateOf("") }
    var restored by remember { mutableStateOf(false) }
    val lock=remember { kotlinx.coroutines.sync.Mutex() }
    fun snapshot()=ReviewDraft(source,edits.toMap(),candidates.toMap())
    suspend fun persist(draft:ReviewDraft) = withContext(Dispatchers.IO) {
        lock.withLock { if(draft.source.isNotEmpty()) draft.save(store.dir) }
    }
    fun leave()=work { persist(snapshot()); close() }
    LaunchedEffect(Unit) { work {
        parseMode = withContext(Dispatchers.IO) { ImportPipelineWorker.loadMeta(store.ctx, job.id)?.parseMode }
        if (parseMode == null) error = "任务配置已失效，请重新导入"
        val (data,key,draft)=withContext(Dispatchers.IO) {
            val raw=store.raw.readText()
            val hash=OcrCache.fingerprint(raw.toByteArray())
            Triple(PageRules.split(raw),hash,ReviewDraft.load(store.dir,hash))
        }
        pages=data
        if(draft!=null) {
            edits.putAll(draft.edits)
            candidates.putAll(draft.candidates)
            restored=true
        }
        source=key
    } }
    LaunchedEffect(source,busy) {
        if(source.isNotEmpty() && !busy) snapshotFlow { snapshot() }.collect { draft ->
            delay(400)
            try { persist(draft) } catch(e:java.io.IOException) { error="草稿保存失败，请检查存储空间" }
        }
    }
    fun recognize(type:Int) = work {
        val targets=n?.let { setOf(it) } ?: selection
        require(targets.isNotEmpty())
        val results=withContext(Dispatchers.IO) {
            val rapid=ImportPipelineWorker.loadMeta(store.ctx,job.id)?.ocrEngine=="rapidocr"
            val engine:OcrProvider=if(rapid != (type==3)) RapidOcrEngine(store.ctx,1) else MlKitOcrEngine()
            try {
                targets.associateWith { page ->
                    ensureActive()
                    val src=store.image(job,page,type==1)
                    try {
                        val input=if(type==2) enhanced(src,false) else src
                        try {
                            val text=engine.recognize(input,true).text
                            require(text.isNotBlank()) { "第 $page 页未识别到文字，保留原文" }
                            text
                        } finally { if(input!==src)input.recycle() }
                    } finally {src.recycle()}
                }
            } finally {engine.close()}
        }
        candidates.putAll(results)
        n=targets.firstOrNull()
    }
    var local by remember { mutableStateOf<Pair<Int, ReviewRegion>?>(null) }
    fun readRegion(page: Int, region: ReviewRegion, alternate: Boolean) = work {
        val before = edits[page] ?: pages[page].orEmpty()
        val line = region.line.orEmpty()
        val candidate = withContext(Dispatchers.IO) {
            val src = store.image(job,page,true)
            try {
                val pad = ((region.bottom-region.top)*src.height*.12f).toInt().coerceIn(2,12)
                val left = ((region.left*src.width).toInt()-pad).coerceAtLeast(0)
                val top = ((region.top*src.height).toInt()-pad).coerceAtLeast(0)
                val right = ((region.right*src.width).toInt()+pad).coerceAtMost(src.width)
                val bottom = ((region.bottom*src.height).toInt()+pad).coerceAtMost(src.height)
                require(right>left && bottom>top) { "区域坐标无效，请对照原图手动修改" }
                val patch = Bitmap.createBitmap(src,left,top,right-left,bottom-top)
                try {
                    val rapid = ImportPipelineWorker.loadMeta(store.ctx,job.id)?.ocrEngine != "mlkit"
                    val engine: OcrProvider = if (rapid != alternate) RapidOcrEngine(store.ctx,1) else MlKitOcrEngine()
                    try {
                        if (engine is RapidOcrEngine && line.isNotBlank() && patch.width >= patch.height &&
                            patch.width <= patch.height * 48) engine.readLine(patch)?.text.orEmpty()
                        else engine.recognize(patch,true).text
                    } finally { engine.close() }
                } finally { if (patch !== src) patch.recycle() }
            } finally { src.recycle() }
        }.trim()
        require(candidate.isNotBlank()) { "此处未识别到文字，已保留原文" }
        val replacement = ReviewRegion.replaceUnique(before,line,candidate)
        val canApply = replacement != null && replacement != before
        val risk = if (LocalLineRepair.critical(line,candidate)) "关键文字、符号或单位有差异，请核对原图。\n" else ""
        prompt = risk + "当前行\n" + line.ifBlank { "未定位到唯一文字行" } + "\n\n局部重读\n" + candidate +
            when {
                replacement == null -> "\n\n无法安全定位，请参考结果手动修改。"
                !canApply -> "\n\n与当前内容一致。"
                else -> "\n\n仅替换这一行，其他内容保持不变。"
            }
        submit = {
            if (canApply && before == (edits[page] ?: pages[page].orEmpty())) {
                if (replacement == pages[page]) edits.remove(page) else edits[page] = requireNotNull(replacement)
            }
            prompt = ""
        }
    }
    fun confirm()=work {
        val pair=withContext(Dispatchers.IO) {
            val raw=store.raw.readText()
            val marks=PageRules.marker.findAll(raw).toList()
            val text=if(edits.isEmpty())raw else if(marks.isEmpty()) edits[1] ?: raw else
                marks.mapIndexed { i,m ->
                    val k=m.groupValues[1].toInt()
                    edits[k]?.let { "[[PG:$k]]\n$it\n" } ?: raw.substring(m.range.first,marks.getOrNull(i+1)?.range?.first ?: raw.length)
                }.joinToString("")
            val map=if(text==raw) emptyMap() else store.mapping(text)
            val ai=ImportPipelineWorker.loadMeta(store.ctx,job.id)?.parseMode=="ai"
            val affected=if(ai && job.stage!="REVIEW") store.plan(text).filterIndexed { index,_ -> index !in map.values }.flatMap { part ->
                PageRules.marker.findAll(part.text).map { it.groupValues[1] }.toList()
            }.distinct() else emptyList()
            val span=if(affected.isEmpty())"" else " 涉及页码 "+affected.take(10).joinToString("、")+(if(affected.size>10)" 等。" else "。")
            val msg=if(job.stage=="REVIEW" && ai && store.overlapAi)
                "将复用已完成且内容与模型配置一致的分段。改动过的分段可能再次产生 AI 费用，继续解析？"
            else if(job.stage=="REVIEW") "确认检查完成，按原设置开始解析？" else if(ai) {
                val total=store.plan(text).size
                "预计重新解析 "+(total-map.size)+" / $total 段，复用 "+map.size+" 段。"+span+"可能产生额外 AI 费用。"
            } else "重新执行离线解析？"
            Triple(text,map,msg)
        }
        prompt=pair.third
        submit={
            prompt=""
            work {
                withContext(Dispatchers.IO) {
                    lock.withLock {
                        store.prepare(pair.first,pair.second)
                        File(store.dir,"draft.json").delete()
                    }
                }
                source=""
                continueJob()
            }
        }
    }
    androidx.activity.compose.BackHandler {
        if (!busy) { if (n != null) n = null else leave() }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().imePadding().padding(14.dp)) {
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                TextButton({if(n==null)leave() else n=null},enabled=!busy){Text(if(n==null)"关闭" else "返回")}
                Text(n?.let { "第 $it 页" } ?: "识别质量报告",Modifier.weight(1f))
            }
            if (discard != null && n == null) {
                Text(job.sourceName, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                val summary = remember(notes) {
                    val pattern = Regex("""(\d+\.\d+) 秒""")
                    val times = notes.values.mapNotNull { pattern.find(it)?.groupValues?.get(1)?.toDoubleOrNull() }
                    buildString {
                        append("共 ${notes.size} 页 · 已优化 ${notes.values.count { '+' in it.substringBefore('|') }} 页")
                        append(" · 严重异常 ${notes.values.count(PageRules::pauseDispatch)} 页")
                        if (times.isNotEmpty()) append(" · 平均 %.2f 秒/页 · 最慢 %.2f 秒".format(times.average(), times.max()))
                    }
                }
                Text(summary, Modifier.horizontalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error,maxLines=3)
            val page=n
            if(page==null) {
                if(restored) Text("已恢复本机校对草稿",style=MaterialTheme.typography.bodySmall)
                if(candidates.isNotEmpty()) {
                    val eligible=remember(pages,candidates.toMap(),edits.toMap()) { snapshot().eligible(pages) }
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton({ n=candidates.keys.minOrNull() }){ Text("待比较 "+candidates.size+" 页") }
                        TextButton({
                            prompt="采用 "+eligible.size+" 页新结果？已手改、带配图、关键内容有差异或结构异常的页面会保留待比较。"
                            submit={
                                eligible.forEach { (k,t) ->
                                    if(t!=pages[k]) edits[k]=t
                                    candidates.remove(k)
                                }
                                prompt=""
                            }
                        },enabled=!busy && eligible.isNotEmpty()){ Text("批量采用 "+eligible.size+" 页") }
                        TextButton({
                            prompt="放弃所有待比较的新结果？手动修改将保留。"
                            submit={ candidates.clear();prompt="" }
                        },enabled=!busy){ Text("全部保留当前内容") }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    listOf("全部","待检查","严重异常","已优化","重点核对").forEachIndexed { i,t ->
                        FilterChip(filter==i,{filter=i},{Text(t)})
                    }
                }
                if(showRange) Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    OutlinedTextField(range,{range=it},Modifier.weight(1f),singleLine=true,label={Text("页码，如 1,3-5")})
                    TextButton({
                        val ranges=range.replace('，',',').split(',').map { it.trim().split('-') }
                        selection=notes.keys.filter { k -> ranges.any { k in (it.first().toIntOrNull() ?: -1)..(it.last().toIntOrNull() ?: -1) } }.toSet()
                    }){Text("选择")}
                }
                val bad=notes.filterValues { !it.startsWith('|') && !it.startsWith('+') && !it.startsWith("已校对") }.keys
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({showRange=!showRange}){Text(if(showRange)"收起页码" else "按页码选")}
                    TextButton({selection=bad},enabled=bad.isNotEmpty()){Text("全选异常")}
                    if(selection.isNotEmpty()) TextButton({selection=emptySet()}){Text("清空")}
                    Button({method=true},enabled=!busy && selection.isNotEmpty()){Text("重识别 ("+selection.size+")")}
                }
                val visiblePages = notes.keys.filter { k -> when(filter){
                        1->k in bad
                        2->PageRules.pauseDispatch(notes.getValue(k))
                        3->'+' in notes.getValue(k).substringBefore('|')
                        4->PageRules.requiresReview(notes.getValue(k)) && !PageRules.pauseDispatch(notes.getValue(k))
                        else->true
                    } }
                if(visiblePages.isEmpty()) Text("没有符合筛选条件的页面",Modifier.padding(16.dp))
                LazyColumn(Modifier.weight(1f)) {
                    items(visiblePages,key={it}) { k ->
                        val info=notes.getValue(k)
                        val reason=info.substringBefore('|').replace("+","").removePrefix("!")
                        val status=when {
                            PageRules.pauseDispatch(info)->"严重异常"
                            PageRules.requiresReview(info)->"重点核对"
                            k in bad -> "待检查"
                            info.startsWith('+')->"已优化"
                            info.startsWith("已校对")->"已校对"
                            else->"正常"
                        }
                        val accent=if(PageRules.pauseDispatch(info)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                        Row(Modifier.fillMaxWidth().clickable { n=k }.padding(vertical=5.dp),
                            verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(k in selection,{selection=if(it)selection+k else selection-k})
                            Column(Modifier.weight(1f)) {
                                Row {
                                    Text("第 $k 页 · "+(pages[k]?.length ?: 0)+" 字"+when(k){in candidates->" · 待比较";in edits->" · 已修改";else->""},
                                        Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                                    Text(status,color=accent,style=MaterialTheme.typography.labelMedium)
                                }
                                Text(info.substringAfter('|',""),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                if(reason.isNotBlank() && reason!=status) Text(reason,style=MaterialTheme.typography.bodySmall,color=accent)
                            }
                        }
                    }
                }
            } else key(page) {
                val original=pages[page].orEmpty()
                val value=edits[page] ?: original
                val pic:@Composable (Modifier)->Unit={mod->
                    Original(store,job,page,mod,!busy && page !in candidates) { local = page to it }
                }
                val editor:@Composable (Modifier)->Unit={mod->
                    Column(mod.verticalScroll(rememberScrollState())) {
                        Text(notes[page].orEmpty().replace("|","  ").replace("+","").trimStart('!'))
                        OutlinedTextField(value,{ t ->
                            val tokens=Regex("""\[\[(?:PG|IMG):[^]]+]]""")
                            fun tags(s:String)=tokens.findAll(s).map { it.value }.toList()
                            if(tags(t)==tags(original)) {
                                if(t==original)edits.remove(page) else edits[page]=t
                                candidates.remove(page)
                            } else error="请保留配图及页码标记"
                        },Modifier.fillMaxWidth(),label={Text("识别原文 · 可编辑")},enabled=!busy,maxLines=12)
                        TextButton({edits.remove(page);candidates.remove(page)}, enabled=!busy && page in edits){Text("恢复原文")}
                        candidates[page]?.let { new ->
                            val start=value.commonPrefixWith(new).length
                            val end=value.drop(start).commonSuffixWith(new.drop(start)).length
                            fun diff(text:String,old:Boolean)=buildAnnotatedString {
                                append(text)
                                if(start<text.length-end) addStyle(SpanStyle(
                                    background=if(old) androidx.compose.ui.graphics.Color(0x40EF5350) else androidx.compose.ui.graphics.Color(0x4066BB6A),
                                    textDecoration=if(old) TextDecoration.LineThrough else TextDecoration.Underline
                                ),start,text.length-end)
                            }
                            if(value==new) Text("新结果与当前内容一致") else {
                                if (LocalLineRepair.critical(value,new))
                                    Text("关键数字、符号、否定词或答案有差异，请对照原图。", color=MaterialTheme.colorScheme.error)
                                Text("当前差异")
                                Text(diff(value,true).subSequence(start,value.length-end))
                                Text("新结果")
                                Text(diff(new,false))
                            }
                            Row {
                                TextButton({candidates.remove(page)}){Text("保留原文")}
                                TextButton({
                                    if(new==original) edits.remove(page) else edits[page]=new
                                    candidates.remove(page)
                                },enabled=!original.contains("[[IMG:") && !new.contains("[[")){Text("采用新结果")}
                            }
                            if(original.contains("[[IMG:")) Text("此页有配图，请参照新结果手动修改并保留配图标记。")
                        }
                    }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    if(maxWidth>=680.dp) Row { pic(Modifier.weight(1f).fillMaxHeight());editor(Modifier.weight(1f)) }
                    else Column { pic(Modifier.weight(1f).fillMaxWidth());editor(Modifier.weight(1f)) }
                }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({n=page-1},enabled=!busy && page-1 in notes){Text("上一页")}
                    Button({method=true},enabled=!busy){Text("重新识别")}
                    TextButton({n=page+1},enabled=!busy && page+1 in notes){Text("下一页")}
                }
            }
            if (discard != null || edits.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (discard != null) OutlinedButton(discard, Modifier.weight(1f).heightIn(min = 48.dp), enabled = !busy) {
                        Text("舍弃")
                    }
                    Button({ confirm() }, Modifier.weight(1.8f).heightIn(min = 48.dp),
                        enabled = !busy && pages.isNotEmpty() && candidates.isEmpty() && parseMode != null) {
                        Text(when {
                            discard == null -> "重新解析"
                            parseMode == null -> "继续解析"
                            parseMode == "ai" -> "继续AI解析"
                            else -> "继续离线解析"
                        })
                    }
                }
            }
        }
    }
    local?.let { (page, region) ->
        AlertDialog({ local=null }, title={Text("只重读红框区域")}, text={
            Column {
                Text("在本机识别。先比较新旧文字，确认后再修改草稿。")
                TextButton({local=null;readRegion(page,region,false)}) { Text("高清重读") }
                TextButton({local=null;readRegion(page,region,true)}) { Text("换用备用引擎") }
            }
        },confirmButton={TextButton({local=null}) { Text("取消") }})
    }
    if(method) AlertDialog({method=false},title={Text("重新识别")},text={
        Column { listOf("标准识别","高清识别","增强对比度","切换引擎").forEachIndexed { i,t ->
            TextButton({method=false;recognize(i)}){ Text(t) }
        } }
    },confirmButton={TextButton({method=false}){Text("取消")}})
    if(prompt.isNotEmpty()) AlertDialog({prompt=""},text={Text(prompt,Modifier.verticalScroll(rememberScrollState()))},confirmButton={Button(submit){Text("确认")}},dismissButton={TextButton({prompt=""}){Text("取消")}})
}

@Composable private fun Original(store:ReviewStore,job:ImportJob,page:Int,mod:Modifier, canRead:Boolean, onRead:(ReviewRegion)->Unit) {
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var unavailable by remember { mutableStateOf("") }
    var generation by remember { mutableIntStateOf(0) }
    val scope=rememberCoroutineScope()
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) scope.launch {
            unavailable=withContext(Dispatchers.IO) {
                val meta=ImportPipelineWorker.loadMeta(store.ctx,job.id)
                if(meta?.ocrFingerprint.isNullOrBlank() || OcrCache.fingerprint(store.ctx,uri)!=meta?.ocrFingerprint) "无法验证为同一原文件"
                else {
                    runCatching { store.ctx.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    ImportPipelineWorker.saveMeta(store.ctx,job.id,meta!!.copy(sourceUri=uri.toString(),stagedSourcePath=null))
                    ""
                }
            }
            if(unavailable.isEmpty())generation++
        }
    }
    LaunchedEffect(generation) {
        bitmap=withContext(Dispatchers.IO){runCatching { store.image(job,page,false) }.getOrNull()}
        if(bitmap==null)unavailable="原图暂不可用"
    }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val regions by produceState(emptyList<ReviewRegion>(),page) {
        value=withContext(Dispatchers.IO) { store.regions(page) }
    }
    var focus by remember { mutableIntStateOf(-1) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    Box(mod.onSizeChanged { viewport=it }.graphicsLayer { clip=true }) {
        if(unavailable.isNotEmpty()) TextButton({picker.launch(arrayOf("*/*"))}) { Text("$unavailable · 重新选择") }
        bitmap?.let { b ->
            Image(b.asImageBitmap(),"原始页面",Modifier.fillMaxSize().pointerInput(Unit){
                detectTransformGestures { _,delta,factor,_ ->
                    zoom=(zoom*factor).coerceIn(1f,6f)
                    pan=if(zoom==1f) Offset.Zero else Offset((pan.x+delta.x).coerceIn(-size.width*(zoom-1)/2,size.width*(zoom-1)/2),(pan.y+delta.y).coerceIn(-size.height*(zoom-1)/2,size.height*(zoom-1)/2))
                }
            }.graphicsLayer { scaleX=zoom;scaleY=zoom;translationX=pan.x;translationY=pan.y }
                .drawWithContent {
                    drawContent()
                    val fit=minOf(size.width/b.width,size.height/b.height)
                    val w=fit*b.width
                    val h=fit*b.height
                    regions.forEachIndexed { index,r ->
                        drawRect(androidx.compose.ui.graphics.Color(0xFFD43C21),
                            Offset((size.width-w)/2+r.left*w,(size.height-h)/2+r.top*h),
                            androidx.compose.ui.geometry.Size((r.right-r.left)*w,(r.bottom-r.top)*h),
                            style=androidx.compose.ui.graphics.drawscope.Stroke((if(index==focus) 2.dp else 1.dp).toPx()/zoom))
                    }
                })
            regions.getOrNull(focus)?.let { region ->
                FilledTonalButton({onRead(region)}, Modifier.align(androidx.compose.ui.Alignment.BottomStart),
                    enabled=canRead) { Text("重读此处") }
            }
            if(regions.isNotEmpty() && viewport.width>0 && viewport.height>0) FilledTonalButton({
                focus=(focus+1)%regions.size
                val r=regions[focus]
                val w=viewport.width.toFloat()
                val h=viewport.height.toFloat()
                val fit=minOf(w/b.width,h/b.height)
                zoom=(w*.85f/((r.right-r.left)*b.width*fit)).coerceIn(1f,5f)
                fun shift(c:Float,dim:Float,extent:Float):Float {
                    val limit=extent*(zoom-1)/2
                    return ((.5f-c)*dim*fit*zoom).coerceIn(-limit,limit)
                }
                pan=Offset(shift((r.left+r.right)/2,b.width.toFloat(),w),shift((r.top+r.bottom)/2,b.height.toFloat(),h))
            },Modifier.align(androidx.compose.ui.Alignment.BottomEnd)) {
                Text(if(focus<0) "定位待核对区域 "+regions.size else "下一处 "+(focus+1)+"/"+regions.size)
            }
        }
    }
}
