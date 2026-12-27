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

@Composable fun AdvancedOptions(pdf:Boolean,s:ImportViewModel.UiState,vm:ImportViewModel) {
    var open by remember { mutableStateOf(false) }
    Column {
        TextButton({open=!open}) { Text(if(open)"收起高级选项" else "高级选项 ▾") }
        if(open) {
            if(pdf) listOf("智能判断","强制 OCR（跳过缓存）","仅提取文字层（可能遗漏扫描页）").forEachIndexed { i,label ->
                Row(Modifier.fillMaxWidth().clickable { vm.options(i,s.checkFirst) },verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(s.pdfMode==i,{vm.options(i,s.checkFirst)})
                    Text(label)
                }
            }
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                Text("解析前检查识别结果",Modifier.weight(1f))
                Switch(s.checkFirst,{vm.options(s.pdfMode,it)})
            }
            Text("严重异常会暂停该文件，其他文件继续处理。",style=MaterialTheme.typography.bodySmall)
            if (!s.checkFirst && s.pdfMode!=2) {
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    Text("识别时同步 AI 解析（实验）",Modifier.weight(1f))
                    Switch(s.overlapAi,{ vm.options(s.pdfMode,false,it) })
                }
                Text("仅对 AI 解析生效。长文档已完成的分段会提前发送给所选模型，暂停或取消前可能已产生费用。",style=MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable fun DetailText(info:String) {
    var open by remember { mutableStateOf(false) }
    TextButton({open=!open}) { Text(if(open)"收起运行信息" else "详细运行信息 ▾") }
    if(open) Text(info,style=MaterialTheme.typography.bodySmall)
}

@Composable fun ReviewCard(job:ImportJob,vm:ImportViewModel) {
    val ctx=LocalContext.current
    val store=remember(job.id){ReviewStore(ctx,job.id)}
    val notes by produceState<Map<Int,String>>(emptyMap(),job.updatedAt){
        value=withContext(Dispatchers.IO){runCatching { store.notes() }.getOrDefault(emptyMap())}
    }
    if(notes.isEmpty()) {
        if(job.stage=="REVIEW") Text("复核文件已失效，请重新导入")
        return
    }
    var show by remember { mutableStateOf(false) }
    val issues=notes.filterValues { !it.startsWith('|') && !it.startsWith('+') && !it.startsWith("已校对") }
    Card(onClick={show=true},modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(job.sourceName, maxLines=1)
            Text("识别 "+notes.size+" 页 · 优化 "+notes.values.count { it.startsWith('+') }+" 页 · 待检查 "+issues.size+" 页")
            issues.entries.take(3).forEach { (n,t)-> Text("第 $n 页 · "+t.substringBefore('|').replace("+","").trimStart('!'),style=MaterialTheme.typography.bodySmall) }
            Text(if(job.stage=="REVIEW")"检查原文并继续解析 ›" else "查看质量报告与校对 ›",color=MaterialTheme.colorScheme.primary)
        }
    }
    if(show) Dialog({},DialogProperties(usePlatformDefaultWidth=false,dismissOnClickOutside=false,dismissOnBackPress=false)) {
        ReviewBody(job,store,notes,{show=false},{show=false;vm.restart(job)})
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

@Composable private fun ReviewBody(job:ImportJob,store:ReviewStore,notes:Map<Int,String>,close:()->Unit,continueJob:()->Unit) {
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
    LaunchedEffect(Unit) { work { pages=withContext(Dispatchers.IO){store.pages()} } }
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
            val msg=if(job.stage=="REVIEW") "确认检查完成，按原设置开始解析？" else if(ai) {
                val total=store.plan(text).size
                "预计重新解析 "+(total-map.size)+" / $total 段，复用 "+map.size+" 段。"+span+"可能产生额外 AI 费用。"
            } else "重新执行离线解析？"
            Triple(text,map,msg)
        }
        prompt=pair.third
        submit={
            prompt=""
            work {
                withContext(Dispatchers.IO) {store.prepare(pair.first,pair.second)}
                continueJob()
            }
        }
    }
    androidx.activity.compose.BackHandler(!busy) { if(n!=null)n=null else close() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().imePadding().padding(14.dp)) {
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                TextButton({if(n==null)close() else n=null},enabled=!busy){Text(if(n==null)"关闭" else "返回")}
                Text(n?.let { "第 $it 页" } ?: "识别质量报告",Modifier.weight(1f))
                if(job.stage=="REVIEW" || edits.isNotEmpty()) Button({confirm()},enabled=!busy && pages.isNotEmpty() && candidates.isEmpty()){
                    Text(if(job.stage=="REVIEW")"继续解析" else "重新解析")
                }
            }
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error,maxLines=3)
            val page=n
            if(page==null) {
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    listOf("全部","待检查","严重异常","已优化").forEachIndexed { i,t ->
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
                        2->notes[k]!!.startsWith('!')
                        3->notes[k]!!.startsWith('+')
                        else->true
                    } }
                if(visiblePages.isEmpty()) Text("没有符合筛选条件的页面",Modifier.padding(16.dp))
                LazyColumn(Modifier.weight(1f)) {
                    items(visiblePages,key={it}) { k ->
                        val info=notes.getValue(k)
                        val reason=info.substringBefore('|').replace("+","").removePrefix("!")
                        val status=when {
                            info.startsWith('!')->"严重异常"
                            k in bad -> "待检查"
                            info.startsWith('+')->"已优化"
                            info.startsWith("已校对")->"已校对"
                            else->"正常"
                        }
                        val accent=if(k in bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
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
                val pic:@Composable (Modifier)->Unit={mod-> Original(store,job,page,mod)}
                val editor:@Composable (Modifier)->Unit={mod->
                    Column(mod.verticalScroll(rememberScrollState())) {
                        Text(notes[page].orEmpty().replace("|","  ").replace("+","").trimStart('!'))
                        OutlinedTextField(value,{ t ->
                            val tokens=Regex("""\[\[(?:PG|IMG):[^]]+]]""")
                            fun tags(s:String)=tokens.findAll(s).map { it.value }.toList()
                            if(tags(t)==tags(original)) {
                                if(t==original)edits.remove(page) else edits[page]=t
                            } else error="请保留配图及页码标记"
                        },Modifier.fillMaxWidth(),label={Text("识别原文 · 可编辑")},enabled=!busy,maxLines=12)
                        TextButton({edits.remove(page)}){Text("恢复原文")}
                        candidates[page]?.let { new ->
                            Text("新结果")
                            Text(new)
                            Row {
                                TextButton({candidates.remove(page)}){Text("保留原文")}
                                TextButton({
                                    edits[page]=new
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
                    TextButton({n=page-1},enabled=page-1 in notes){Text("上一页")}
                    Button({method=true},enabled=!busy){Text("重新识别")}
                    TextButton({n=page+1},enabled=page+1 in notes){Text("下一页")}
                }
            }
        }
    }
    if(method) AlertDialog({method=false},title={Text("重新识别")},text={
        Column { listOf("标准识别","高清识别","增强对比度","切换引擎").forEachIndexed { i,t ->
            TextButton({method=false;recognize(i)}){ Text(t) }
        } }
    },confirmButton={TextButton({method=false}){Text("取消")}})
    if(prompt.isNotEmpty()) AlertDialog({prompt=""},text={Text(prompt)},confirmButton={Button(submit){Text("确认")}},dismissButton={TextButton({prompt=""}){Text("取消")}})
}

@Composable private fun Original(store:ReviewStore,job:ImportJob,page:Int,mod:Modifier) {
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
    Box(mod.then(Modifier.graphicsLayer { clip=true })) {
        if(unavailable.isNotEmpty()) TextButton({picker.launch(arrayOf("*/*"))}) { Text("$unavailable · 重新选择") }
        bitmap?.let { b ->
            Image(b.asImageBitmap(),"原始页面",Modifier.fillMaxSize().pointerInput(Unit){
                detectTransformGestures { _,delta,factor,_ ->
                    zoom=(zoom*factor).coerceIn(1f,6f)
                    pan=if(zoom==1f) Offset.Zero else Offset((pan.x+delta.x).coerceIn(-size.width*(zoom-1)/2,size.width*(zoom-1)/2),(pan.y+delta.y).coerceIn(-size.height*(zoom-1)/2,size.height*(zoom-1)/2))
                }
            }.graphicsLayer { scaleX=zoom;scaleY=zoom;translationX=pan.x;translationY=pan.y })
        }
    }
}
