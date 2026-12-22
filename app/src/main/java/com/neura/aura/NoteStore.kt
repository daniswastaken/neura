package com.neura.aura

import android.content.Context
import android.content.SharedPreferences

enum class NoteKind {
    TODO,
    NOT_TODO;

    companion object {
        fun fromName(name: String): NoteKind =
            entries.firstOrNull { it.name == name } ?: TODO
    }
}

data class NoteItem(
    val id: Long,
    val text: String,
    val kind: NoteKind,
    val checked: Boolean
)

/**
 * Pure-Kotlin line codec (zero JSON/library overhead, safe escaping, JVM-testable).
 */
object NoteCodec {
    private const val SEP = '\t'

    fun encode(items: List<NoteItem>): String {
        val sb = StringBuilder(items.size * 48)
        for (item in items) {
            sb.append(item.id)
                .append(SEP)
                .append(item.kind.name)
                .append(SEP)
                .append(if (item.checked) '1' else '0')
                .append(SEP)
                .append(escape(item.text))
                .append('\n')
        }
        return sb.toString()
    }

    fun decode(raw: String): List<NoteItem> {
        if (raw.isBlank()) return emptyList()
        val result = ArrayList<NoteItem>()
        for (line in raw.lineSequence()) {
            if (line.isBlank()) continue
            val parts = line.split(SEP, limit = 4)
            if (parts.size < 4) continue
            val id = parts[0].toLongOrNull() ?: continue
            val kind = NoteKind.fromName(parts[1])
            val checked = parts[2] == "1"
            val text = unescape(parts[3]).trim()
            if (text.isNotEmpty()) {
                result.add(NoteItem(id = id, text = text, kind = kind, checked = checked))
            }
        }
        return result
    }

    private fun escape(text: String): String = text
        .replace("\\", "\\\\")
        .replace("\t", "\\t")
        .replace("\n", "\\n")
        .replace("\r", "")

    private fun unescape(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length) {
                when (text[i + 1]) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    '\\' -> sb.append('\\')
                    else -> sb.append(text[i + 1])
                }
                i += 2
            } else {
                sb.append(c)
                i += 1
            }
        }
        return sb.toString()
    }
}

class NoteStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        if (!prefs.getBoolean(KEY_INITIALIZED, false)) {
            val starters = listOf(
                NoteItem(1L, "Finish deep work block before noon", NoteKind.TODO, false),
                NoteItem(2L, "20 min walk without phone", NoteKind.TODO, false),
                NoteItem(3L, "No short-form feeds after 10 PM", NoteKind.NOT_TODO, false),
                NoteItem(4L, "Don't unlock phone during focus", NoteKind.NOT_TODO, false)
            )
            saveAll(starters, nextId = 5L)
            prefs.edit().putBoolean(KEY_INITIALIZED, true).apply()
        }
    }

    fun getItems(kind: NoteKind): List<NoteItem> =
        loadAll().filter { it.kind == kind }

    fun add(text: String, kind: NoteKind): NoteItem? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val list = loadAll().toMutableList()
        val id = prefs.getLong(KEY_NEXT_ID, 1L)
        val item = NoteItem(id = id, text = trimmed, kind = kind, checked = false)
        list.add(0, item)
        saveAll(list, nextId = id + 1L)
        return item
    }

    fun toggle(id: Long) {
        val list = loadAll().map { if (it.id == id) it.copy(checked = !it.checked) else it }
        saveAll(list, nextId = prefs.getLong(KEY_NEXT_ID, 1L))
    }

    fun delete(id: Long) {
        val list = loadAll().filterNot { it.id == id }
        saveAll(list, nextId = prefs.getLong(KEY_NEXT_ID, 1L))
    }

    private fun loadAll(): List<NoteItem> =
        NoteCodec.decode(prefs.getString(KEY_ITEMS, "") ?: "")

    private fun saveAll(items: List<NoteItem>, nextId: Long) {
        prefs.edit()
            .putString(KEY_ITEMS, NoteCodec.encode(items))
            .putLong(KEY_NEXT_ID, nextId)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "neura_notes"
        private const val KEY_INITIALIZED = "initialized"
        private const val KEY_ITEMS = "items"
        private const val KEY_NEXT_ID = "next_id"
    }
}
