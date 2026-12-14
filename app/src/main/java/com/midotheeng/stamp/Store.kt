package com.midotheeng.stamp

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * A chapter. Every field that can change carries the time it last changed, so two
 * devices can merge their books field by field (newest wins) instead of overwriting.
 * Stamp pictures are stored once each by id (stamps/<id>.webp); frames point at them.
 */
class Chapter(
    val id: String,
    var name: String,
    var nameT: Long,
    val words: MutableList<String>,
    var wordsT: Long,
    /** frame (slot) -> stamp picture id */
    val stamps: MutableMap<Int, String>,
    /** frame -> when it last changed (also set when a stamp is removed) */
    val slotT: MutableMap<Int, Long>,
    val created: Long,
) {
    /** Changes whenever the picture in a frame changes; used to refresh thumbnails. */
    fun version(slot: Int): Long = stamps[slot]?.hashCode()?.toLong() ?: 0L
}

class Book(
    var title: String,
    var titleT: Long,
    val chapters: MutableList<Chapter>,
    /** deleted chapter ids -> when deleted (kept so the other device deletes them too) */
    val trash: MutableMap<String, Long>,
) {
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
    var book: Book by mutableStateOf(Store.load(ctx))
        private set
    var rev by mutableIntStateOf(0)
        private set

    /** Called after every local change (sync hooks in here). */
    var onChanged: () -> Unit = {}

    fun changed() {
        Store.save(ctx, book)
        rev++
        onChanged()
    }

    /** Replace the book with a merged one coming back from sync. */
    fun replace(b: Book) {
        book = b
        Store.save(ctx, b)
        rev++
    }

    fun refresh() { rev++ }

    private fun now() = System.currentTimeMillis()

    fun chapter(id: String) = book.chapters.firstOrNull { it.id == id }

    fun setTitle(t: String) {
        book.title = t.ifBlank { "My Stamp Book" }; book.titleT = now(); changed()
    }

    fun rename(ch: Chapter, name: String) {
        if (name.isBlank()) return
        ch.name = name.trim(); ch.nameT = now(); changed()
    }

    fun setWord(ch: Chapter, slot: Int, w: String) {
        if (w.isBlank()) return
        ch.words[slot] = w.trim(); ch.wordsT = now(); changed()
    }

    fun addChapter(name: String): Chapter {
        val offset = book.totalSlots()
        val t = now()
        val ch = Chapter(
            id = "c$t",
            name = name.ifBlank { "Chapter ${book.chapters.size + 1}" }, nameT = t,
            words = MutableList(24) { Words.at(offset + it) }, wordsT = t,
            stamps = mutableMapOf(), slotT = mutableMapOf(), created = t,
        )
        book.chapters.add(ch)
        changed()
        return ch
    }

    fun addFrames(ch: Chapter, count: Int = 12) {
        val offset = book.totalSlots()
        repeat(count) { ch.words.add(Words.at(offset + it)) }
        ch.wordsT = now()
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
        if (from == to) return
        val a = ch.stamps[from] ?: return
        val b = ch.stamps[to]
        val t = now()
        ch.stamps[to] = a
        if (b != null) ch.stamps[from] = b else ch.stamps.remove(from)
        ch.slotT[from] = t
        ch.slotT[to] = t
        changed()
    }

    fun deleteChapter(ch: Chapter) {
        book.chapters.remove(ch)
        book.trash[ch.id] = now()
        changed()
    }

    fun removeStamp(ch: Chapter, slot: Int) {
        ch.stamps.remove(slot)
        ch.slotT[slot] = now()
        changed()
    }

    fun stampSaved(ch: Chapter, slot: Int, id: String) {
        ch.stamps[slot] = id
        ch.slotT[slot] = now()
        changed()
    }
}

object Store {
    private fun file(ctx: Context) = File(ctx.filesDir, "book.json")

    fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(20)

    fun blob(ctx: Context, id: String): File = File(ctx.filesDir, "stamps/$id.webp")

    fun stampFile(ctx: Context, ch: Chapter, slot: Int): File =
        blob(ctx, ch.stamps[slot] ?: "none")

    fun load(ctx: Context): Book {
        val f = file(ctx)
        if (f.exists()) {
            try {
                val o = JSONObject(f.readText())
                return if (o.optInt("v", 1) >= 2) fromJson(o) else migrate(ctx, o)
            } catch (_: Exception) { /* fall through to a fresh book */ }
        }
        val t = System.currentTimeMillis()
        return Book(
            "My Stamp Book", 0L,
            mutableListOf(
                Chapter("c1", "Chapter 1", 0L, MutableList(24) { Words.at(it) }, 0L,
                    mutableMapOf(), mutableMapOf(), t)
            ),
            mutableMapOf(),
        )
    }

    /** Books from the first versions kept files as stamps/<chapter>/<slot>.webp. */
    private fun migrate(ctx: Context, o: JSONObject): Book {
        val chs = o.getJSONArray("chapters")
        val list = mutableListOf<Chapter>()
        val t = System.currentTimeMillis()
        for (i in 0 until chs.length()) {
            val c = chs.getJSONObject(i)
            val id = c.getString("id")
            val w = c.getJSONArray("words")
            val s = c.getJSONObject("stamps")
            val stamps = mutableMapOf<Int, String>()
            val slotT = mutableMapOf<Int, Long>()
            s.keys().forEach { k ->
                val old = File(ctx.filesDir, "stamps/$id/$k.webp")
                if (old.exists()) {
                    val nid = newId()
                    blob(ctx, nid).parentFile?.mkdirs()
                    old.renameTo(blob(ctx, nid))
                    stamps[k.toInt()] = nid
                    slotT[k.toInt()] = s.getLong(k)
                }
            }
            File(ctx.filesDir, "stamps/$id").delete()
            list.add(Chapter(id, c.getString("name"), t, MutableList(w.length()) { w.getString(it) }, t,
                stamps, slotT, t + i))
        }
        val b = Book(o.optString("title", "My Stamp Book"), t, list, mutableMapOf())
        save(ctx, b)
        return b
    }

    fun toJson(book: Book): JSONObject {
        val o = JSONObject()
        o.put("v", 2)
        o.put("title", book.title).put("titleT", book.titleT)
        val arr = JSONArray()
        for (c in book.chapters) {
            val s = JSONObject()
            c.stamps.forEach { (k, v) -> s.put(k.toString(), v) }
            val st = JSONObject()
            c.slotT.forEach { (k, v) -> st.put(k.toString(), v) }
            arr.put(
                JSONObject()
                    .put("id", c.id).put("name", c.name).put("nameT", c.nameT)
                    .put("words", JSONArray(c.words)).put("wordsT", c.wordsT)
                    .put("stamps", s).put("slotT", st).put("created", c.created)
            )
        }
        o.put("chapters", arr)
        val tr = JSONObject()
        book.trash.forEach { (k, v) -> tr.put(k, v) }
        o.put("trash", tr)
        return o
    }

    fun fromJson(o: JSONObject): Book {
        val chs = o.getJSONArray("chapters")
        val list = mutableListOf<Chapter>()
        for (i in 0 until chs.length()) {
            val c = chs.getJSONObject(i)
            val w = c.getJSONArray("words")
            val s = c.getJSONObject("stamps")
            val st = c.optJSONObject("slotT") ?: JSONObject()
            val stamps = mutableMapOf<Int, String>()
            s.keys().forEach { k -> stamps[k.toInt()] = s.getString(k) }
            val slotT = mutableMapOf<Int, Long>()
            st.keys().forEach { k -> slotT[k.toInt()] = st.getLong(k) }
            list.add(
                Chapter(
                    c.getString("id"), c.getString("name"), c.optLong("nameT"),
                    MutableList(w.length()) { w.getString(it) }, c.optLong("wordsT"),
                    stamps, slotT, c.optLong("created"),
                )
            )
        }
        val trash = mutableMapOf<String, Long>()
        o.optJSONObject("trash")?.let { tr -> tr.keys().forEach { trash[it] = tr.getLong(it) } }
        return Book(o.optString("title", "My Stamp Book"), o.optLong("titleT"), list, trash)
    }

    fun save(ctx: Context, book: Book) {
        val tmp = File(ctx.filesDir, "book.json.tmp")
        tmp.writeText(toJson(book).toString())
        tmp.renameTo(file(ctx))
    }

    /**
     * Merge two books: union of chapters, newest value wins for every field and frame.
     * [keepAll] (first sync of a device): a stamp that lost its frame to the other device
     * is moved to the next empty frame instead of being dropped.
     */
    fun merge(a: Book, b: Book, keepAll: Boolean = false): Book {
        val trash = HashMap(a.trash)
        b.trash.forEach { (k, v) -> trash[k] = maxOf(v, trash[k] ?: 0L) }
        val byId = LinkedHashMap<String, Chapter>()
        for (c in a.chapters + b.chapters) {
            if (c.id in trash) continue
            val o = byId[c.id]
            byId[c.id] = if (o == null) copy(c) else mergeChapter(o, c, keepAll)
        }
        val chapters = byId.values.sortedBy { it.created }.toMutableList()
        val title = if (a.titleT >= b.titleT) a.title to a.titleT else b.title to b.titleT
        return Book(title.first, title.second, chapters, trash)
    }

    private fun copy(c: Chapter) = Chapter(
        c.id, c.name, c.nameT, c.words.toMutableList(), c.wordsT,
        c.stamps.toMutableMap(), c.slotT.toMutableMap(), c.created,
    )

    private fun mergeChapter(x: Chapter, y: Chapter, keepAll: Boolean): Chapter {
        val name = if (x.nameT >= y.nameT) x.name to x.nameT else y.name to y.nameT
        val words = if (x.wordsT >= y.wordsT) x.words to x.wordsT else y.words to y.wordsT
        val stamps = mutableMapOf<Int, String>()
        val slotT = mutableMapOf<Int, Long>()
        for (k in x.slotT.keys + y.slotT.keys + x.stamps.keys + y.stamps.keys) {
            val tx = x.slotT[k] ?: 0L
            val ty = y.slotT[k] ?: 0L
            val win = if (tx >= ty) x else y
            slotT[k] = maxOf(tx, ty)
            win.stamps[k]?.let { stamps[k] = it }
        }
        val w = words.first.toMutableList()
        if (keepAll) {
            val t = System.currentTimeMillis()
            for (id in (x.stamps.values + y.stamps.values).distinct()) {
                if (id in stamps.values) continue
                var k = 0
                while (stamps.containsKey(k)) k++
                stamps[k] = id
                slotT[k] = t
            }
        }
        val need = (stamps.keys.maxOrNull() ?: -1) + 1
        while (w.size < need) w.add(Words.at(w.size))
        return Chapter(x.id, name.first, name.second, w, words.second, stamps, slotT, minOf(x.created, y.created))
    }
}
