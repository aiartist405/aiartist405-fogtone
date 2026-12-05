package com.fogtone.launcher

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.random.Random

/**
 * Velvet's brain and memory.
 *  - Everything is stored in one file in Fogtone's private storage (other apps can't read it).
 *  - Text comes from OpenRouter's free adult-capable models (your own free key).
 *  - Pictures come from AI Horde (free, volunteer-run; slower).
 * Rules that always apply: every character is a fictional adult; no minors; no real people.
 */
class VelvetEngine(private val ctx: Context, private val prefs: SharedPreferences) {

    val dir = File(ctx.filesDir, "velvet").apply { mkdirs() }
    private val file = File(dir, "world.json")
    private val io = Executors.newSingleThreadExecutor()
    /** Feed and chat pictures (a few at once), kept separate from profile pictures so they never wait behind them. */
    private val imgIo = Executors.newFixedThreadPool(3)
    private val avatarIo = Executors.newFixedThreadPool(2)
    private var lastPicError = 0L
    private val ui = Handler(Looper.getMainLooper())
    var onChange: (() -> Unit)? = null
    var onError: ((String) -> Unit)? = null

    var root: JSONObject = load()
        private set

    // ── storage ───────────────────────────────────────────────────────

    private fun load(): JSONObject = try {
        JSONObject(file.readText())
    } catch (e: Exception) {
        JSONObject()
    }.also { r ->
        if (!r.has("posts")) r.put("posts", JSONArray())
        if (!r.has("threads")) r.put("threads", JSONObject())
        if (!r.has("chars")) r.put("chars", JSONObject())
        if (!r.has("wallet")) r.put("wallet", JSONObject().put("bal", 1000).put("unl", false).put("hist", JSONArray()))
        if (!r.has("meta")) r.put("meta", JSONObject())
    }

    @Synchronized fun save() {
        try { val tmp = File(dir, "world.tmp"); tmp.writeText(root.toString()); tmp.renameTo(file) } catch (_: Exception) {}
    }

    private fun changed() { save(); ui.post { onChange?.invoke() } }

    val posts: JSONArray get() = root.getJSONArray("posts")
    fun thread(id: String): JSONArray = root.getJSONObject("threads").optJSONArray(id) ?: JSONArray().also { root.getJSONObject("threads").put(id, it) }
    fun charState(id: String): JSONObject = root.getJSONObject("chars").optJSONObject(id) ?: JSONObject().also { root.getJSONObject("chars").put(id, it) }
    val wallet: JSONObject get() = root.getJSONObject("wallet")
    private val meta: JSONObject get() = root.getJSONObject("meta")

    fun reset() {
        dir.listFiles()?.forEach { it.delete() }
        root = load()
        changed()
    }

    // ── keys and settings (kept on this phone)

    var orKey: String
        get() = prefs.getString("vel_or_key", "") ?: ""
        set(v) = prefs.edit().putString("vel_or_key", v.trim()).apply()
    var hordeKey: String
        get() = prefs.getString("vel_horde_key", "") ?: ""
        set(v) = prefs.edit().putString("vel_horde_key", v.trim()).apply()
    /** Venice API key: paid pictures (about 1p each), fast and good quality. Blank = free AI Horde. */
    var veniceKey: String
        get() = prefs.getString("vel_venice_key", "") ?: ""
        set(v) = prefs.edit().putString("vel_venice_key", v.trim()).apply()

    private fun makePicture(prompt: String, negative: String, seed: Long?, out: File): Horde.Result =
        if (veniceKey.isNotBlank()) VenicePics.generate(veniceKey, prompt, negative, seed, out) else Horde.generate(hordeKey, "$prompt ### $negative", seed, out)

    var model: String
        get() = (prefs.getString("vel_model", DEFAULT_MODEL) ?: DEFAULT_MODEL).let { if (it == "cognitivecomputations/dolphin-mistral-24b-venice-edition:free") DEFAULT_MODEL else it }
        set(v) = prefs.edit().putString("vel_model", v.trim().ifBlank { DEFAULT_MODEL }).apply()
    var pictures: Boolean
        get() = prefs.getBoolean("vel_pics", true)
        set(v) = prefs.edit().putBoolean("vel_pics", v).apply()

    fun requestsToday(): Int {
        val day = (System.currentTimeMillis() / 86_400_000L).toInt()
        return if (meta.optInt("reqDay") == day) meta.optInt("reqN") else 0
    }
    private fun countRequest() {
        val day = (System.currentTimeMillis() / 86_400_000L).toInt()
        if (meta.optInt("reqDay") != day) { meta.put("reqDay", day); meta.put("reqN", 0) }
        meta.put("reqN", meta.optInt("reqN") + 1)
    }

    // ── wallet

    val unlimited get() = wallet.optBoolean("unl")
    val balance get() = wallet.optInt("bal")
    fun setUnlimited(on: Boolean) { wallet.put("unl", on); changed() }

    private fun ledger(amount: Int, who: String, note: String) {
        val h = wallet.getJSONArray("hist")
        h.put(JSONObject().put("t", now()).put("amt", amount).put("who", who).put("note", note))
        while (h.length() > 200) h.remove(0)
    }

    /** You send credits to someone. False if you can't afford it. */
    fun sendCredits(charId: String, amount: Int): Boolean {
        if (amount <= 0) return false
        if (!unlimited && balance < amount) return false
        if (!unlimited) wallet.put("bal", balance - amount)
        val st = charState(charId); st.put("dev", st.optInt("dev") + amount)
        ledger(-amount, charId, "Tribute")
        thread(charId).put(msg("me", "", credits = -amount))
        changed()
        reply(charId, justPaid = amount)
        return true
    }

    private fun receiveCredits(charId: String, amount: Int, note: String) {
        if (amount <= 0) return
        wallet.put("bal", balance + amount)
        ledger(amount, charId, note)
    }

    // ── helpers

    private fun now() = System.currentTimeMillis()
    private fun newId() = java.lang.Long.toString(now(), 36) + Random.nextInt(1000, 9999)

    private fun msg(from: String, text: String, img: String? = null, vid: String? = null, once: Boolean = false, credits: Int = 0) =
        JSONObject().put("id", newId()).put("from", from).put("text", text).put("t", now())
            .put("img", img ?: "").put("vid", vid ?: "").put("once", once).put("seen", false).put("cr", credits)

    fun person(id: String) = VelvetCast.byId(id)

    // ── your actions

    fun post(text: String, media: Uri?, isVideo: Boolean) {
        io.execute {
            val f = media?.let { copyIn(it, if (isVideo) "mp4" else "jpg") }
            ui.post {
                val p = JSONObject().put("id", newId()).put("by", "me").put("text", text).put("t", now())
                    .put("img", if (!isVideo) f ?: "" else "").put("vid", if (isVideo) f ?: "" else "")
                    .put("likes", JSONArray()).put("comments", JSONArray()).put("answered", false)
                posts.put(p)
                changed()
                // People react over the next minute or two.
                ui.postDelayed({ tick(force = true, reactTo = p.getString("id")) }, Random.nextLong(25_000, 70_000))
            }
        }
    }

    fun like(postId: String) {
        val p = findPost(postId) ?: return
        p.put("liked", !p.optBoolean("liked")); changed()
    }

    fun comment(postId: String, text: String) {
        val p = findPost(postId) ?: return
        p.getJSONArray("comments").put(JSONObject().put("by", "me").put("text", text).put("t", now()))
        p.put("answered", false)
        changed()
        ui.postDelayed({ tick(force = true, reactTo = postId) }, Random.nextLong(20_000, 60_000))
    }

    fun findPost(id: String): JSONObject? { for (i in 0 until posts.length()) if (posts.getJSONObject(i).optString("id") == id) return posts.getJSONObject(i); return null }

    fun sendMessage(charId: String, text: String, media: Uri?, isVideo: Boolean, once: Boolean) {
        io.execute {
            val f = media?.let { copyIn(it, if (isVideo) "mp4" else "jpg") }
            ui.post {
                thread(charId).put(msg("me", text, img = if (!isVideo) f else null, vid = if (isVideo) f else null, once = once))
                changed()
                ui.postDelayed({ reply(charId) }, Random.nextLong(1_500, 5_000))
            }
        }
    }

    fun markSeen(charId: String, msgId: String) {
        val t = thread(charId)
        for (i in 0 until t.length()) { val m = t.getJSONObject(i); if (m.optString("id") == msgId) { m.put("seen", true); if (m.optBoolean("once") && m.optString("from") != "me") { File(m.optString("img")).delete(); m.put("img", "") } } }
        changed()
    }

    fun markRead(charId: String) { charState(charId).put("un", 0); save() }

    private fun copyIn(uri: Uri, ext: String): String? = try {
        val out = File(dir, "u_${newId()}.$ext")
        ctx.contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { i.copyTo(it) } }
        out.absolutePath
    } catch (e: Exception) { null }

    // ── the AI: OpenRouter

    private fun ask(system: String, history: List<Pair<String, String>>, maxTokens: Int = 700): String? {
        val key = orKey
        if (key.isBlank()) { ui.post { onError?.invoke("Add your free OpenRouter key in Velvet's settings") }; return null }
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        for ((role, content) in history) msgs.put(JSONObject().put("role", role).put("content", content))
        val body = JSONObject().put("model", model)
            .put("messages", msgs).put("temperature", 0.95).put("max_tokens", maxTokens)
        return try {
            countRequest()
            val c = URL("https://openrouter.ai/api/v1/chat/completions").openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 90000
            c.setRequestProperty("Authorization", "Bearer $key")
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("X-Title", "Velvet")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            c.disconnect()
            if (code !in 200..299) {
                val m = try { JSONObject(text).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
                val gone = code == 404 || (m ?: "").contains("free", true) || (m ?: "").contains("not available", true) || (m ?: "").contains("No endpoints", true)
                ui.post {
                    onError?.invoke(when {
                        code == 429 -> "Today's free messages are used up (resets at 1am). Adding \$10 of credit on OpenRouter once raises the limit to 1,000 a day."
                        code == 402 -> "This model needs a little OpenRouter credit (about 0.1p a message). Add credit on openrouter.ai, or pick a free model in Wallet → Settings."
                        gone -> "That model isn't available any more. Pick another in Wallet → Settings → Choose model."
                        else -> "OpenRouter: ${m ?: "error $code"}"
                    })
                }
                null
            } else JSONObject(text).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
        } catch (e: Exception) {
            ui.post { onError?.invoke("Couldn't reach OpenRouter") }; null
        }
    }

    class ModelInfo(val id: String, val name: String, val free: Boolean, val inPrice: Double, val outPrice: Double)

    /** OpenRouter's current models (free list changes often, so it's always fetched fresh). */
    fun listModels(done: (List<ModelInfo>?) -> Unit) {
        io.execute {
            val list = try {
                val c = URL("https://openrouter.ai/api/v1/models").openConnection() as HttpURLConnection
                c.connectTimeout = 15000; c.readTimeout = 30000
                val a = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).getJSONArray("data")
                c.disconnect()
                (0 until a.length()).mapNotNull { i ->
                    val m = a.getJSONObject(i)
                    val pr = m.optJSONObject("pricing")
                    val inP = pr?.optString("prompt")?.toDoubleOrNull() ?: -1.0
                    val outP = pr?.optString("completion")?.toDoubleOrNull() ?: -1.0
                    val text = m.optJSONObject("architecture")?.optString("output_modalities")?.contains("text") ?: true
                    if (!text) null else ModelInfo(m.getString("id"), m.optString("name", m.getString("id")), m.getString("id").endsWith(":free") || (inP == 0.0 && outP == 0.0), inP, outP)
                }
            } catch (e: Exception) { null }
            ui.post { done(list) }
        }
    }

    private fun jsonIn(s: String?): JSONObject? {
        if (s == null) return null
        val a = s.indexOf('{'); val b = s.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        return try { JSONObject(s.substring(a, b + 1)) } catch (e: Exception) { null }
    }

    private val WORLD = """You write for VELVET, a private adults-only social network in a fictional world. Every character is a fictional consenting adult aged 18 or over (their ages are given). Never depict, mention or imply anyone under 18, school settings, or childlike traits, and never involve real, identifiable people. Mature and explicit adult themes between consenting adults are allowed. The only real person is the user, @you. Write in British English. Characters keep their own voices, histories and relationships, and refer back to earlier events. Credits are a pretend in-app currency with no real-world value."""

    private fun describe(p: VelvetCast.Person): String {
        val st = charState(p.id)
        return "@${p.id} — ${p.name}, ${p.age}, ${p.label}. Style: ${p.style}. ${if (p.chatOnly) "Keeps explicit content to private chats; timeline posts are teasing only." else "Posts openly, including mature content."} Bio: ${p.bio} Voice: ${p.voice}. Expected tribute: ${p.tribute} credits; credits received from @you so far: ${st.optInt("dev")}."
    }

    // ── the world moving on its own

    @Volatile private var ticking = false

    /** Runs a batch of feed activity if it's been a while (or now, if forced). */
    fun tick(force: Boolean = false, reactTo: String? = null) {
        val last = meta.optLong("lastTick")
        if (!force && now() - last < 90 * 60_000L && posts.length() > 0) return
        if (ticking) return
        ticking = true
        try { doTick(reactTo) } catch (e: Exception) { ticking = false }
    }

    private fun doTick(reactTo: String?) {
        val all = VelvetCast.people
        val timeline = all.filter { !it.chatOnly }
        val chosen = (timeline.shuffled().take(5) + all.filter { it.chatOnly }.shuffled().take(1)).distinct()
        // Recent feed for context, and anything of yours still waiting for reactions.
        val recent = StringBuilder()
        val n = posts.length()
        for (i in maxOf(0, n - 12) until n) {
            val p = posts.getJSONObject(i)
            recent.append("[${p.getString("id")}] @${p.optString("by")}: ${p.optString("text").take(160)}")
            if (p.optString("img").isNotEmpty()) recent.append(" (photo)")
            if (p.optString("vid").isNotEmpty()) recent.append(" (video)")
            val cm = p.optJSONArray("comments")
            if (cm != null && cm.length() > 0) recent.append(" | latest comment @${cm.getJSONObject(cm.length() - 1).optString("by")}: ${cm.getJSONObject(cm.length() - 1).optString("text").take(80)}")
            recent.append("\n")
        }
        val waiting = (0 until n).map { posts.getJSONObject(it) }.filter { it.optString("by") == "me" && !it.optBoolean("answered") }.map { it.getString("id") }
        val focus = (listOfNotNull(reactTo) + waiting).distinct()
        val devoted = all.filter { charState(it.id).optInt("dev") >= maxOf(1, it.tribute) }.map { it.id }

        val sys = WORLD + "\n\nCharacters active right now:\n" + chosen.joinToString("\n") { describe(it) } +
            "\n\nReply with JSON only, in this shape:\n" +
            """{"posts":[{"by":"handle","text":"post text","photo":"visual description of a photo attached to the post, or null"}],"comments":[{"by":"handle","post":"post id","text":"comment"}],"likes":[{"by":"handle","post":"post id"}],"dms":[{"by":"handle","text":"a private message to @you"}]}""" +
            "\nWrite 3–5 new posts from different active characters about their lives (mix of everyday, flirty, dominant and some mature), several comments and likes on recent posts (characters react to each other), " +
            (if (focus.isNotEmpty()) "and make sure posts ${focus.joinToString()} from @you get 2–4 in-character comments (dominant characters may tease, mock or give orders). " else "") +
            "Add 0–2 dms: only from chat-only characters or from: ${devoted.joinToString().ifBlank { "nobody yet" }}. At least half of the new posts MUST have a photo (selfies, outfits, nights out, gym, mirror pics, scenery from their day). Photo descriptions describe only what is visible, in one sentence, no text in images."
        val userMsg = "Recent feed:\n${recent.ifEmpty { "(empty — this is the very start of Velvet)" }}"
        io.execute {
            val raw = ask(sys, listOf("user" to userMsg), 1400)
            ui.post {
                try { applyTick(jsonIn(raw), focus) } catch (_: Exception) {}
                ticking = false
            }
        }
    }

    private fun applyTick(out: JSONObject?, focus: List<String>) {
        if (out == null) return
        val baseT = now()
        out.optJSONArray("posts")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val by = o.optString("by").removePrefix("@")
                val p = person(by) ?: continue
                val post = JSONObject().put("id", newId()).put("by", by).put("text", o.optString("text")).put("t", baseT - Random.nextLong(0, 50 * 60_000L))
                    .put("img", "").put("vid", "").put("likes", JSONArray()).put("comments", JSONArray())
                posts.put(post)
                val desc = o.optString("photo")
                val wantPhoto = (desc.isNotBlank() && desc != "null") || Random.nextFloat() < 0.4f
                if (wantPhoto && pictures) {
                    val d = if (desc.isNotBlank() && desc != "null") desc else "casual selfie that goes with this post: ${o.optString("text").take(120)}"
                    post.put("imgPending", true)
                    picture(p, d, onFail = { post.put("imgPending", false); changed() }) { f -> post.put("img", f); post.put("imgPending", false); changed() }
                }
            }
        }
        out.optJSONArray("comments")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val by = o.optString("by").removePrefix("@"); if (person(by) == null) continue
                val p = findPost(o.optString("post")) ?: continue
                p.getJSONArray("comments").put(JSONObject().put("by", by).put("text", o.optString("text")).put("t", baseT - Random.nextLong(0, 20 * 60_000L)))
            }
        }
        out.optJSONArray("likes")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val by = o.optString("by").removePrefix("@"); if (person(by) == null) continue
                val p = findPost(o.optString("post")) ?: continue
                val l = p.getJSONArray("likes"); var has = false
                for (j in 0 until l.length()) if (l.optString(j) == by) has = true
                if (!has) l.put(by)
            }
        }
        out.optJSONArray("dms")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val by = o.optString("by").removePrefix("@"); if (person(by) == null) continue
                thread(by).put(msg(by, o.optString("text")))
                charState(by).put("un", charState(by).optInt("un") + 1)
            }
        }
        for (id in focus) findPost(id)?.put("answered", true)
        // Keep the feed a sensible size.
        while (posts.length() > 300) { val old = posts.getJSONObject(0); File(old.optString("img")).takeIf { it.path.isNotEmpty() && it.name.startsWith("g_") }?.delete(); posts.remove(0) }
        meta.put("lastTick", now())
        changed()
    }

    // ── private chats

    fun reply(charId: String, justPaid: Int = 0) {
        val p = person(charId) ?: return
        val st = charState(charId)
        // Dominant people who haven't had their tribute sometimes leave you on "seen".
        if (p.isDom && justPaid == 0 && st.optInt("dev") < p.tribute && Random.nextFloat() < 0.35f) {
            st.put("seenOnly", now()); changed(); return
        }
        doReply(p, justPaid)
    }

    private fun doReply(p: VelvetCast.Person, justPaid: Int) {
        val st = charState(p.id)
        st.put("typing", true); onChange?.invoke()
        val dev = st.optInt("dev")
        val engagement = when {
            p.tribute == 0 -> "You talk freely even without tribute, though generous tribute makes you warmer and more attentive."
            dev < p.tribute -> "@you hasn't met your expected tribute yet ($dev of ${p.tribute}). Be cooler and shorter, and make them pay before giving more attention."
            dev < p.tribute * 3 -> "@you has paid tribute. Engage properly and stay in charge."
            else -> "@you has been very generous ($dev credits). Be highly engaged, more personal, more involved and initiate more."
        }
        val credits = when {
            p.isSub -> "You are submissive. When @you dominates you well or gives you orders you enjoy, pay them credits via pay_user (usually 20–300, more for intense moments). You never demand tribute."
            p.isMan -> "You are dominant. You set @you tasks or ask for pictures. When @you completes a task or sends what you asked for, reward them via pay_user (usually 50–400). You don't take tribute."
            else -> "You are dominant. You can demand tribute via tribute_request (a number of credits) when it suits you. You never pay @you."
        }
        val sys = WORLD + "\n\nYou are " + describe(p) + "\nYou're chatting privately with @you on Velvet, Snapchat-style. Stay fully in character. Keep replies chat-length (1–4 short messages' worth). " +
            engagement + " " + credits +
            " @you's balance: ${if (unlimited) "unlimited" else "$balance credits"}." +
            "\nYou can't actually see photos or videos @you sends; react to their caption and to the fact they sent one, in character." +
            "\nReply with JSON only: {\"reply\":\"your message\",\"photo\":null or \"one-sentence visual description of a photo you send\",\"view_once\":true or false,\"pay_user\":0,\"tribute_request\":0}"
        val hist = ArrayList<Pair<String, String>>()
        val t = thread(p.id)
        for (i in maxOf(0, t.length() - 24) until t.length()) {
            val m = t.getJSONObject(i)
            val mine = m.optString("from") == "me"
            val sb = StringBuilder(m.optString("text"))
            val cr = m.optInt("cr")
            if (cr < 0) sb.append(" [sent you ${-cr} credits]")
            if (cr > 0) sb.append(" [you sent @you $cr credits]")
            if (m.optString("img").isNotEmpty() || (m.optBoolean("once") && m.optBoolean("seen"))) sb.append(if (mine) " [sent a photo]" else " [you sent a photo]")
            if (m.optString("vid").isNotEmpty()) sb.append(if (mine) " [sent a video]" else " [you sent a video]")
            if (m.optInt("ask") > 0) sb.append(" [you asked for ${m.optInt("ask")} credits tribute]")
            val content = sb.toString().trim().ifEmpty { "…" }
            hist += (if (mine) "user" else "assistant") to content
        }
        if (hist.isEmpty() || hist.last().first != "user") hist += "user" to (if (justPaid > 0) "[sent you $justPaid credits]" else "[opens your chat]")
        io.execute {
            val raw = ask(sys, hist, 500)
            ui.post { try { applyReply(p, raw) } catch (_: Exception) { st.put("typing", false); changed() } }
        }
    }

    private fun applyReply(p: VelvetCast.Person, raw: String?) {
        val st = charState(p.id)
        st.put("typing", false)
        val o = jsonIn(raw)
        val text = o?.optString("reply")?.takeIf { it.isNotBlank() } ?: raw?.takeIf { it.isNotBlank() && o == null }
        if (text == null) { changed(); return }
        val m = msg(p.id, text.trim())
        val pay = o?.optInt("pay_user") ?: 0
        if (pay > 0 && (p.isSub || p.isMan)) { val amt = pay.coerceAtMost(600); m.put("cr", amt); receiveCredits(p.id, amt, if (p.isSub) "Tribute to you" else "Task reward") }
        val askFor = o?.optInt("tribute_request") ?: 0
        if (askFor > 0 && !p.isSub && !p.isMan) m.put("ask", askFor.coerceAtMost(5000))
        thread(p.id).put(m)
        st.put("un", st.optInt("un") + 1)
        val desc = o?.optString("photo")
        if (!desc.isNullOrBlank() && desc != "null") {
            m.put("once", o.optBoolean("view_once", p.chatOnly)); m.put("imgPending", true)
            picture(p, desc, onFail = { m.put("imgPending", false); m.put("once", false); changed() }) { f -> m.put("img", f); m.put("imgPending", false); changed() }
        }
        changed()
    }

    // ── pictures: AI Horde

    /** Words that must never appear in a picture request. */
    private val BLOCK = Regex("\\b(child|children|kid|kids|minor|minors|underage|teen|teens|teenage|teenager|schoolgirl|schoolboy|school uniform|young girl|young boy|little girl|little boy|loli|lolita|preteen|infant|toddler|baby face)\\b", RegexOption.IGNORE_CASE)

    fun picture(p: VelvetCast.Person, desc: String, avatar: Boolean = false, onFail: (() -> Unit)? = null, done: (String) -> Unit) {
        if (!pictures) { onFail?.invoke(); return }
        if (BLOCK.containsMatchIn(desc) || BLOCK.containsMatchIn(p.look)) { onFail?.invoke(); return }
        (if (avatar) avatarIo else imgIo).execute {
            val who = "${p.look}, ${p.age} year old adult ${p.label}"
            val scene = if (avatar) "head and shoulders portrait, looking at camera" else desc
            val prompt = "realistic smartphone photo, $who, $scene, natural lighting, detailed skin, sharp focus"
            val negative = "child, teen, underage, young-looking, cartoon, anime, drawing, text, watermark, logo, deformed, extra fingers, blurry"
            val r = makePicture(prompt, negative, if (avatar) p.id.hashCode().toLong() and 0x7fffffff else null, File(dir, "g_${newId()}.webp"))
            ui.post {
                if (r.file != null) done(r.file.absolutePath)
                else {
                    onFail?.invoke()
                    if (r.error != null && System.currentTimeMillis() - lastPicError > 10 * 60_000L) {
                        lastPicError = System.currentTimeMillis(); onError?.invoke("Pictures: ${r.error}")
                    }
                }
            }
        }
    }

    /** Makes one picture now and says how it went. */
    fun testPicture() {
        val p = VelvetCast.people.first()
        ui.post { onError?.invoke(if (veniceKey.isNotBlank()) "Making a test picture with Venice…" else "Asking AI Horde for a test picture… this can take a few minutes") }
        val started = System.currentTimeMillis()
        imgIo.execute {
            val r = makePicture("realistic smartphone photo, ${p.look}, ${p.age} year old adult woman, sitting in a café, natural light", "child, teen, cartoon, text, watermark", null, File(dir, "g_${newId()}.webp"))
            ui.post {
                if (r.file != null) {
                    val secs = (System.currentTimeMillis() - started) / 1000
                    onError?.invoke("Pictures work (took ${secs}s). New posts will include photos.")
                    // Use it as a post so you can see it.
                    posts.put(JSONObject().put("id", newId()).put("by", p.id).put("text", "Coffee first. Then you.").put("t", now())
                        .put("img", r.file.absolutePath).put("vid", "").put("likes", JSONArray()).put("comments", JSONArray()))
                    changed()
                } else onError?.invoke("Pictures didn't work: ${r.error ?: "the picture service refused it"}")
            }
        }
    }

    /** Profile pictures for everyone, made slowly in the background, once. */
    fun ensureAvatars() {
        if (!pictures) return
        for (p in VelvetCast.people) {
            val st = charState(p.id)
            if (st.optString("av").isNotEmpty() && File(st.optString("av")).exists()) continue
            if (st.optBoolean("avPending")) continue
            st.put("avPending", true)
            picture(p, "", avatar = true, onFail = { st.put("avPending", false) }) { f -> st.put("av", f); st.put("avPending", false); changed() }
        }
        save()
    }

    fun clearPendingAvatars() { for (p in VelvetCast.people) charState(p.id).put("avPending", false) }

    companion object {
        /** Venice Uncensored. Its free version was retired in July 2026; this is the (very cheap) paid one. */
        const val DEFAULT_MODEL = "cognitivecomputations/dolphin-mistral-24b-venice-edition"
    }
}

/** AI Horde: free, volunteer-run picture making. Slow but costs nothing. */
object Horde {
    private const val API = "https://aihorde.net/api/v2"
    private val REALISTIC = listOf(
        "Juggernaut XL", "AlbedoBase XL (SDXL)", "ICBINP - I Can't Believe It's Not Photography", "ICBINP XL", "Realistic Vision",
        "RealVisXL", "Deliberate", "epiCRealism", "Photon", "URPM", "Dreamshaper", "DreamShaper XL", "stable_diffusion"
    )

    class Result(val file: File?, val error: String?)

    fun generate(key: String, prompt: String, seed: Long?, out: File): Result {
        var r = attempt(key, prompt, seed, out, REALISTIC)
        // Nobody running those models right now: let any volunteer take it.
        if (r.file == null && r.error == "busy") r = attempt(key, prompt, seed, out, null)
        return if (r.error == "busy") Result(null, "no volunteers free right now; try again later") else r
    }

    private fun attempt(key: String, prompt: String, seed: Long?, out: File, models: List<String>?): Result {
        return try {
            val params = JSONObject().put("width", 512).put("height", 704).put("steps", 22).put("cfg_scale", 6).put("sampler_name", "k_euler_a").put("n", 1)
            if (seed != null) params.put("seed", seed.toString())
            val body = JSONObject().put("prompt", prompt).put("params", params).put("nsfw", true).put("censor_nsfw", false)
                .put("r2", true).put("shared", false).put("trusted_workers", false).put("slow_workers", true)
            if (models != null) body.put("models", JSONArray(models))
            val (code, sub) = call("POST", "/generate/async", key, body)
            val id = sub?.optString("id")?.takeIf { it.isNotBlank() }
                ?: return Result(null, sub?.optString("message")?.takeIf { it.isNotBlank() } ?: "picture service error $code")
            val start = System.currentTimeMillis()
            var impossibleChecks = 0
            while (true) {
                if (System.currentTimeMillis() - start > 25 * 60_000L) { call("DELETE", "/generate/status/$id", key, null); return Result(null, "took too long") }
                Thread.sleep(6000)
                val chk = call("GET", "/generate/check/$id", key, null).second ?: continue
                if (chk.optBoolean("faulted")) return Result(null, "the picture failed")
                if (chk.optBoolean("done")) break
                if (chk.has("is_possible") && !chk.optBoolean("is_possible", true)) {
                    if (++impossibleChecks >= 2) { call("DELETE", "/generate/status/$id", key, null); return Result(null, "busy") }
                }
            }
            val st = call("GET", "/generate/status/$id", key, null).second ?: return Result(null, "couldn't collect the picture")
            val g = st.optJSONArray("generations")?.optJSONObject(0) ?: return Result(null, "no picture came back")
            if (g.optBoolean("censored")) return Result(null, null)
            val url = g.optString("img")
            if (url.startsWith("http")) {
                (URL(url).openConnection() as HttpURLConnection).run {
                    connectTimeout = 15000; readTimeout = 60000
                    inputStream.use { i -> out.outputStream().use { i.copyTo(it) } }
                    disconnect()
                }
            } else if (url.isNotBlank()) {
                out.writeBytes(android.util.Base64.decode(url, android.util.Base64.DEFAULT))
            } else return Result(null, "no picture came back")
            Result(out, null)
        } catch (e: Exception) { Result(null, "couldn't reach AI Horde") }
    }

    private fun call(method: String, path: String, key: String, body: JSONObject?): Pair<Int, JSONObject?> {
        val c = URL(API + path).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 15000; c.readTimeout = 30000
        c.setRequestProperty("apikey", key.ifBlank { "0000000000" })
        c.setRequestProperty("Client-Agent", "fogtone-velvet:1.0:private")
        c.setRequestProperty("Content-Type", "application/json")
        if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toString().toByteArray()) } }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        return code to (try { JSONObject(text) } catch (e: Exception) { null })
    }
}


/** Venice: paid pictures (about \$0.01 each), private, adult-capable, a few seconds each. */
object VenicePics {
    private val MODELS = listOf("lustify-v8", "lustify-v7", "lustify-sdxl")

    fun generate(key: String, prompt: String, negative: String, seed: Long?, out: File): Horde.Result {
        var last: String? = null
        for (m in MODELS) {
            for (size in listOf(768 to 1024, 1024 to 1024)) {
                val body = JSONObject().put("model", m).put("prompt", prompt.take(1400)).put("negative_prompt", negative)
                    .put("width", size.first).put("height", size.second).put("safe_mode", false).put("format", "webp")
                    .put("hide_watermark", true).put("return_binary", false)
                if (seed != null) body.put("seed", (seed % 999_999_999L).toInt())
                try {
                    val c = URL("https://api.venice.ai/api/v1/image/generate").openConnection() as HttpURLConnection
                    c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 120_000
                    c.setRequestProperty("Authorization", "Bearer $key")
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(body.toString().toByteArray()) }
                    val code = c.responseCode
                    val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
                    c.disconnect()
                    if (code in 200..299) {
                        val img = JSONObject(text).optJSONArray("images")?.optString(0)
                        if (!img.isNullOrBlank()) { out.writeBytes(android.util.Base64.decode(img, android.util.Base64.DEFAULT)); return Horde.Result(out, null) }
                        last = "no picture came back"
                    } else {
                        val msg = try { JSONObject(text).optString("error").ifBlank { JSONObject(text).optString("message") } } catch (_: Exception) { "" }
                        when (code) {
                            401 -> return Horde.Result(null, "Venice key not accepted")
                            402 -> return Horde.Result(null, "Venice balance is empty: top up at venice.ai → Settings → API")
                            429 -> return Horde.Result(null, "Venice is busy: try again shortly")
                        }
                        last = "Venice: ${msg.ifBlank { "error $code" }}"
                        if (code == 400 && msg.contains("model", true)) break // try the next model
                    }
                } catch (e: Exception) { last = "couldn't reach Venice" }
            }
        }
        return Horde.Result(null, last)
    }
}
