package com.midotheeng.stamp

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class Chapter(
    val id: String,
    var name: String,
    val words: MutableList<String>,
    /** slot index -> time the stamp was saved (also busts the thumbnail cache) */
    val stamps: MutableMap<Int, Long>,
)

class Book(var title: String, val chapters: MutableList<Chapter>) {
    /** Stamps are numbered through the whole book, like the paper notebook. */
    fun firstNumber(ch: Chapter): Int {
        var n = 1
        for (c in chapters) {
            if (c.id == ch.id) return n
            n += c.words.size
        }
        return n
    }
    fun totalSlots() = chapters.sumOf { it.words.size }
    fun totalStamps() = chapters.sumOf { it.stamps.size }
}

/** Holds the book and a revision counter so Compose redraws after every change. */
class AppState(private val ctx: Context) {
    val book: Book = Store.load(ctx)
    var rev by mutableIntStateOf(0)
        private set

    fun changed() {
        Store.save(ctx, book)
        rev++
    }

    fun chapter(id: String) = book.chapters.firstOrNull { it.id == id }

    fun addChapter(name: String): Chapter {
        val offset = book.totalSlots()
        val ch = Chapter(
            id = "c" + System.currentTimeMillis(),
            name = name.ifBlank { "Chapter ${book.chapters.size + 1}" },
            words = MutableList(24) { Words.at(offset + it) },
            stamps = mutableMapOf(),
        )
        book.chapters.add(ch)
        changed()
        return ch
    }

    fun addFrames(ch: Chapter, count: Int = 12) {
        val offset = book.totalSlots()
        repeat(count) { ch.words.add(Words.at(offset + it)) }
        changed()
    }

    /** First empty frame; adds 12 more frames if the chapter is full. */
    fun nextEmpty(ch: Chapter): Int {
        val free = (0 until ch.words.size).firstOrNull { !ch.stamps.containsKey(it) }
        if (free != null) return free
        val at = ch.words.size
        addFrames(ch)
        return at
    }

    /** Move a stamp to another frame; if that frame has one, they swap places. */
    fun moveStamp(ch: Chapter, from: Int, to: Int) {
        if (from == to || !ch.stamps.containsKey(from)) return
        val a = Store.stampFile(ctx, ch.id, from)
        val b = Store.stampFile(ctx, ch.id, to)
        val tmp = File(a.parentFile, "move.tmp")
        val hadB = ch.stamps.containsKey(to)
        a.renameTo(tmp)
        if (hadB) b.renameTo(a)
        tmp.renameTo(b)
        val now = System.currentTimeMillis()
        ch.stamps.remove(from)
        ch.stamps[to] = now
        if (hadB) ch.stamps[from] = now + 1
        changed()
    }

    fun deleteChapter(ch: Chapter) {
        File(ctx.filesDir, "stamps/${ch.id}").deleteRecursively()
        book.chapters.remove(ch)
        changed()
    }

    fun removeStamp(ch: Chapter, slot: Int) {
        Store.stampFile(ctx, ch.id, slot).delete()
        ch.stamps.remove(slot)
        changed()
    }

    fun stampSaved(ch: Chapter, slot: Int) {
        ch.stamps[slot] = System.currentTimeMillis()
        changed()
    }
}

object Store {
    private fun file(ctx: Context) = File(ctx.filesDir, "book.json")

    fun stampFile(ctx: Context, chapterId: String, slot: Int): File =
        File(ctx.filesDir, "stamps/$chapterId/$slot.webp")

    fun load(ctx: Context): Book {
        val f = file(ctx)
        if (f.exists()) {
            try {
                val o = JSONObject(f.readText())
                val chs = o.getJSONArray("chapters")
                val list = mutableListOf<Chapter>()
                for (i in 0 until chs.length()) {
                    val c = chs.getJSONObject(i)
                    val w = c.getJSONArray("words")
                    val s = c.getJSONObject("stamps")
                    val stamps = mutableMapOf<Int, Long>()
                    s.keys().forEach { k -> stamps[k.toInt()] = s.getLong(k) }
                    list.add(
                        Chapter(
                            c.getString("id"), c.getString("name"),
                            MutableList(w.length()) { w.getString(it) }, stamps,
                        )
                    )
                }
                return Book(o.optString("title", "My Stamp Book"), list)
            } catch (_: Exception) { /* fall through to a fresh book */ }
        }
        return Book(
            "My Stamp Book",
            mutableListOf(Chapter("c1", "Chapter 1", MutableList(24) { Words.at(it) }, mutableMapOf())),
        )
    }

    fun save(ctx: Context, book: Book) {
        val o = JSONObject()
        o.put("title", book.title)
        val arr = JSONArray()
        for (c in book.chapters) {
            val s = JSONObject()
            c.stamps.forEach { (k, v) -> s.put(k.toString(), v) }
            arr.put(
                JSONObject()
                    .put("id", c.id).put("name", c.name)
                    .put("words", JSONArray(c.words)).put("stamps", s)
            )
        }
        o.put("chapters", arr)
        val tmp = File(ctx.filesDir, "book.json.tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(file(ctx))
    }
}
