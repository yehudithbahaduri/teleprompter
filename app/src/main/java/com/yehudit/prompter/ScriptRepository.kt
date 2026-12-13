package com.yehudit.prompter

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Script(val id: Long, val title: String, val body: String, val updatedAt: Long)

/** שמירת תסריטים בקובץ JSON פרטי של האפליקציה (נשמר גם כשמתקינים גרסה חדשה מעל). */
class ScriptRepository(context: Context) {
    private val file = AtomicFile(File(context.applicationContext.filesDir, "scripts.json"))

    @Synchronized
    fun all(): List<Script> = load().sortedByDescending { it.updatedAt }

    @Synchronized
    fun get(id: Long): Script? = load().firstOrNull { it.id == id }

    @Synchronized
    fun save(id: Long?, title: String, body: String): Script {
        val list = load().toMutableList()
        val now = System.currentTimeMillis()
        val finalTitle = title.trim().ifEmpty { deriveTitle(body) }
        val index = if (id == null) -1 else list.indexOfFirst { it.id == id }
        val script = if (index >= 0) {
            list[index].copy(title = finalTitle, body = body, updatedAt = now).also { list[index] = it }
        } else {
            val newId = maxOf(now, (list.maxOfOrNull { it.id } ?: 0L) + 1)
            Script(newId, finalTitle, body, now).also { list.add(it) }
        }
        write(list)
        return script
    }

    @Synchronized
    fun delete(id: Long) {
        write(load().filterNot { it.id == id })
    }

    private fun load(): List<Script> {
        if (!file.baseFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(String(file.readFully(), Charsets.UTF_8))
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Script(o.getLong("id"), o.optString("title"), o.optString("body"), o.optLong("updatedAt"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun write(list: List<Script>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("title", it.title).put("body", it.body).put("updatedAt", it.updatedAt))
        }
        val out = file.startWrite()
        try {
            out.write(arr.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    companion object {
        fun deriveTitle(body: String): String {
            val first = body.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return ""
            return if (first.length > 40) first.take(40) + "…" else first
        }
    }
}
