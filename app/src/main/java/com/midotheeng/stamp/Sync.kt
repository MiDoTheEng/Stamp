package com.midotheeng.stamp

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One AppState and one Sync for the whole app process. */
object Holder {
    private var s: AppState? = null
    private var y: Sync? = null
    fun state(ctx: Context): AppState = s ?: AppState(ctx.applicationContext).also { s = it }
    fun sync(ctx: Context): Sync = y ?: Sync(ctx.applicationContext, state(ctx)).also { st ->
        y = st
        state(ctx).onChanged = { st.schedule() }
    }
}

/**
 * Syncs the book through a private GitHub repo:
 *   book.json           – chapters, words, which picture is in which frame (merged field by field)
 *   stamps/<id>.webp    – each stamp picture, uploaded once
 * Runs only while the app is open: on start, a few seconds after a change, and on leaving.
 */
class Sync(private val ctx: Context, private val state: AppState) {
    private val prefs = ctx.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mutex = Mutex()
    private var pending: Job? = null

    var repo: String
        get() = prefs.getString("repo", "MiDoTheEng/stamp-book") ?: ""
        set(v) { prefs.edit().putString("repo", v.trim().removePrefix("https://github.com/").trim('/')).apply() }
    var token: String
        get() = prefs.getString("token", "") ?: ""
        set(v) { prefs.edit().putString("token", v.trim()).apply() }
    private var lastSync: Long
        get() = prefs.getLong("last", 0L)
        set(v) { prefs.edit().putLong("last", v).apply() }

    var status by mutableStateOf(initialStatus())
        private set
    var busy by mutableStateOf(false)
        private set
    var ok by mutableStateOf(true)
        private set

    val configured get() = token.isNotBlank() && repo.contains("/")

    private fun initialStatus() =
        if (prefs.getString("token", "").isNullOrBlank()) "Sync is off"
        else if (prefs.getLong("last", 0L) == 0L) "Not synced yet"
        else "Synced ${time(prefs.getLong("last", 0L))}"

    private fun time(t: Long) = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(t))

    fun turnOff() {
        prefs.edit().remove("token").remove("last").apply()
        status = "Sync is off"; ok = true
    }

    /** Sync a little later, so a burst of changes goes up together. */
    fun schedule(delayMs: Long = 4000) {
        if (!configured) return
        pending?.cancel()
        pending = scope.launch {
            delay(delayMs)
            syncNow()
        }
    }

    fun now() = schedule(0)

    suspend fun syncNow() {
        if (!configured) return
        mutex.withLock {
            busy = true   // the spinner shows it; the text stays put so nothing jumps
            try {
                var tries = 0
                while (!once()) {
                    if (++tries >= 3) throw Exception("the book changed on another device, try again")
                }
                lastSync = System.currentTimeMillis()
                status = "Synced ${time(lastSync)}"
                // (status only changes text when something real happened or the minute changed)
                ok = true
            } catch (e: Exception) {
                status = "Sync failed: ${e.message ?: "no connection"}"
                ok = false
            } finally {
                busy = false
            }
        }
    }

    /** One round; false if someone else wrote book.json in between (then we go again). */
    private suspend fun once(): Boolean {
        // 1. read the cloud copy
        val remote = withContext(Dispatchers.IO) { getJson("book.json") }
        val remoteText = remote?.let { String(Base64.decode(it.getString("content"), Base64.DEFAULT)) }
        val sha = remote?.getString("sha")

        // 2. merge on the main thread (that's where the app edits the book)
        val firstTime = lastSync == 0L
        val merged = remoteText?.let {
            val other = Store.fromJson(JSONObject(it))
            Store.merge(state.book, other, keepAll = firstTime)
        } ?: state.book
        val mergedText = Store.toJson(merged).toString()
        if (mergedText != Store.toJson(state.book).toString()) state.replace(merged)

        // 3. pictures: upload ours that the cloud lacks, download the ones we lack
        val ids = merged.chapters.flatMap { it.stamps.values }.toSet()
        val inCloud = withContext(Dispatchers.IO) { listStamps() }
        val up = ids.filter { "$it.webp" !in inCloud && Store.blob(ctx, it).exists() }
        val down = ids.filter { !Store.blob(ctx, it).exists() && "$it.webp" in inCloud }
        up.forEachIndexed { i, id ->
            status = "Uploading stamps ${i + 1}/${up.size}…"
            withContext(Dispatchers.IO) {
                put("stamps/$id.webp", Store.blob(ctx, id).readBytes(), null, "Add stamp")
            }
        }
        down.forEachIndexed { i, id ->
            status = "Downloading stamps ${i + 1}/${down.size}…"
            withContext(Dispatchers.IO) {
                val bytes = getRaw("stamps/$id.webp")
                val f = Store.blob(ctx, id)
                f.parentFile?.mkdirs()
                val tmp = java.io.File(f.parentFile, "$id.part")
                tmp.writeBytes(bytes)
                tmp.renameTo(f)
            }
        }
        if (down.isNotEmpty()) state.refresh()

        // 4. write the merged book back if the cloud copy differs
        if (remoteText == null || Store.toJson(Store.fromJson(JSONObject(remoteText))).toString() != mergedText) {
            val code = withContext(Dispatchers.IO) {
                put("book.json", mergedText.toByteArray(), sha, "Update book")
            }
            if (code == 409 || code == 422) return false
        }
        return true
    }

    // ---------------- GitHub contents API ----------------

    private fun url(path: String) = URL("https://api.github.com/repos/$repo/contents/$path")

    private fun open(path: String, method: String, accept: String): HttpURLConnection =
        (url(path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 30000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", accept)
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "Stamp-app")
        }

    private fun fail(code: Int): Nothing = throw Exception(
        when (code) {
            401 -> "the token isn't accepted"
            403 -> "the token can't write to $repo"
            404 -> "can't find $repo (or the token can't see it)"
            else -> "GitHub error $code"
        }
    )

    /** Checks the repo and token before turning sync on. */
    suspend fun test(): String? = withContext(Dispatchers.IO) {
        try {
            val c = URL("https://api.github.com/repos/$repo").openConnection() as HttpURLConnection
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "Stamp-app")
            val code = c.responseCode
            if (code != 200) fail(code)
            val o = JSONObject(c.inputStream.bufferedReader().readText())
            val canPush = o.optJSONObject("permissions")?.optBoolean("push", true) ?: true
            if (!canPush) "The token can read $repo but not write to it (give it Contents: Read and write)"
            else null
        } catch (e: Exception) {
            e.message ?: "No connection"
        }
    }

    private fun getJson(path: String): JSONObject? {
        val c = open(path, "GET", "application/vnd.github+json")
        val code = c.responseCode
        if (code == 404) {
            // missing file is fine; a missing repo is not
            val r = URL("https://api.github.com/repos/$repo").openConnection() as HttpURLConnection
            r.setRequestProperty("Authorization", "Bearer $token")
            r.setRequestProperty("User-Agent", "Stamp-app")
            if (r.responseCode != 200) fail(r.responseCode)
            return null
        }
        if (code != 200) fail(code)
        return JSONObject(c.inputStream.bufferedReader().readText())
    }

    private fun getRaw(path: String): ByteArray {
        val c = open(path, "GET", "application/vnd.github.raw+json")
        val code = c.responseCode
        if (code != 200) fail(code)
        val out = ByteArrayOutputStream()
        c.inputStream.use { it.copyTo(out) }
        return out.toByteArray()
    }

    private fun listStamps(): Set<String> {
        val c = open("stamps", "GET", "application/vnd.github+json")
        val code = c.responseCode
        if (code == 404) return emptySet()
        if (code != 200) fail(code)
        val arr = JSONArray(c.inputStream.bufferedReader().readText())
        return (0 until arr.length()).map { arr.getJSONObject(it).getString("name") }.toSet()
    }

    /** Returns the HTTP code; 409/422 mean the file changed underneath us. */
    private fun put(path: String, bytes: ByteArray, sha: String?, message: String): Int {
        val body = JSONObject()
            .put("message", message)
            .put("content", Base64.encodeToString(bytes, Base64.NO_WRAP))
        if (sha != null) body.put("sha", sha)
        val c = open(path, "PUT", "application/vnd.github+json")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        if (code == 409 || code == 422) return code
        if (code !in 200..299) fail(code)
        return code
    }
}
