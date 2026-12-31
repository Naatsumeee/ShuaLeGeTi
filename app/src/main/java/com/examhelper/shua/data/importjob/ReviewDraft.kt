package com.examhelper.shua.data.importjob

import com.examhelper.shua.data.model.JsonCodec
import kotlinx.serialization.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

@Serializable
internal data class ReviewDraft(val source:String, val edits:Map<Int,String>, val candidates:Map<Int,String>) {
    fun save(dir:File) {
        val file=File(dir,"draft.json")
        if (edits.isEmpty() && candidates.isEmpty()) {
            file.delete()
            return
        }
        val tmp=File(dir,"draft.tmp")
        tmp.writeText(JsonCodec.json.encodeToString(this))
        Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING)
    }

    fun eligible(pages:Map<Int,String>) = candidates.filter { (k,v) ->
        k in pages && k !in edits && !pages.getValue(k).contains("[[IMG:") && !v.contains("[[") &&
            v.isNotBlank() && !com.examhelper.shua.data.ocr.LocalLineRepair.critical(pages.getValue(k), v) &&
            com.examhelper.shua.data.ocr.PageRules.structure(v).isEmpty()
    }

    companion object {
        fun load(dir:File,source:String):ReviewDraft? = runCatching {
            JsonCodec.json.decodeFromString<ReviewDraft>(File(dir,"draft.json").readText())
                .takeIf { it.source==source }
        }.getOrNull()
    }
}
