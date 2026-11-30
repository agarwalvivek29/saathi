package com.saathi.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SaathiService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newCachedThreadPool()
    private lateinit var wm: WindowManager
    private lateinit var layer: Layer
    private lateinit var bubble: Bubble

    @Volatile private var gen = 0                 // bumps to cancel the running loop
    @Volatile private var lastEventAt = 0L
    @Volatile private var awaitingUser = false
    @Volatile private var lastNext: String? = null
    @Volatile private var player: MediaPlayer? = null
    @Volatile private var speaking: CountDownLatch? = null
    private var snap: Snapshot? = null
    private var autoSteps = 0

    private val secretRe = Regex("(?i)\\b(pin|otp|password|passcode|cvv|mpin|upi pin)\\b")

    override fun onServiceConnected() {
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val d = resources.displayMetrics.density
        layer = Layer(this)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
        wm.addView(layer, lp)
        val blp = Bubble.params(d)
        bubble = Bubble(this, wm, blp, ::onBubbleTap, ::onBubbleLong)
        wm.addView(bubble, blp)
        getSharedPreferences("saathi", MODE_PRIVATE).getString("server", null)?.let { Net.base = it }
        // Rehearsal hook: adb shell am broadcast -a com.saathi.SAY -p com.saathi.app --es text "..."
        registerReceiver(object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, i: Intent) {
                val text = i.getStringExtra("text") ?: return
                val g = ++gen
                stopAudio(); awaitingUser = false
                val newTask = i.getBooleanExtra("new", lastNext == null || lastNext == "done")
                worker.execute { turn(g, "user_spoke", null, null, newTask, text) }
            }
        }, android.content.IntentFilter("com.saathi.SAY"), RECEIVER_EXPORTED)
    }

    override fun onDestroy() {
        instance = null
        try { wm.removeView(layer); wm.removeView(bubble) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName) return
        lastEventAt = SystemClock.uptimeMillis()
        if (awaitingUser && (e.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
                e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)) {
            awaitingUser = false
            val g = gen
            ui { layer.highlight = null; layer.invalidate() }
            worker.execute { if (g == gen) { waitSettle(); if (g == gen) turn(g, "user_acted", null, null, false) } }
        }
    }

    // ---------- bubble ----------
    private fun onBubbleTap() {
        if (bubble.state == BubbleState.LISTENING) { Recorder.stopNow(); return }  // second tap = "I'm done talking"
        val g = ++gen
        stopAudio()
        awaitingUser = false
        val newTask = lastNext == null || lastNext == "done"
        worker.execute { listen(g, newTask) }
    }

    private fun onBubbleLong() {
        ++gen
        Recorder.stopNow(); stopAudio(); awaitingUser = false; lastNext = null
        ui { layer.highlight = null; layer.caption = "Nayi shuruaat. Button dabaiye aur boliye."; layer.heard = ""; layer.mode = ""; layer.invalidate() }
        bubble.state = BubbleState.IDLE
        clearLater(gen, 4000)
    }

    // ---------- loop ----------
    private fun listen(g: Int, newTask: Boolean) {
        if (!MicService.running) { show("Pehle Saathi app kholkar 'Start Saathi' dabaiye.", ""); return }
        bubble.state = BubbleState.LISTENING
        ui { layer.highlight = null; layer.caption = "Boliye, main sun raha hoon…"; layer.heard = ""; layer.invalidate() }
        Net.event("listen_start")
        val wav = try { Recorder.record() } catch (e: Exception) { Log.e(TAG, "rec", e); null }
        if (g != gen) return
        if (wav == null) { bubble.state = BubbleState.IDLE; show("Kuch sunai nahi diya. Button dabakar phir boliye.", ""); return }
        turn(g, "user_spoke", wav, null, newTask)
    }

    private fun turn(g: Int, event: String, wav: ByteArray?, results: JSONArray?, newTask: Boolean, text: String? = null) {
        bubble.state = BubbleState.THINKING
        if (event == "user_spoke") autoSteps = 0
        var root = appRoot()
        for (i in 0 until 6) { if (root != null && root.childCount > 0) break; SystemClock.sleep(300); root = appRoot() }
        val s = Tree.snapshot(root, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        if (root == null || s.nodes.isEmpty()) {
            val r = Rect()
            Net.event("unreadable", "windows" to windows.joinToString(" | ") {
                it.getBoundsInScreen(r); "type=${it.type} active=${it.isActive} focused=${it.isFocused} root=${it.root?.packageName} kids=${it.root?.childCount} $r"
            }, "active_root" to rootInActiveWindow?.packageName?.toString())
        }
        snap = s
        val req = JSONObject().put("event", event).put("new_task", newTask)
            .put("screen", JSONObject().put("package", s.pkg).put("tree", s.text))
        if (wav != null) req.put("audio_b64", Base64.encodeToString(wav, Base64.NO_WRAP))
        if (text != null) req.put("text", text)
        if (results != null) req.put("results", results)
        val res = try { Net.post("/turn", req) } catch (e: Exception) {
            Log.e(TAG, "turn", e)
            if (g == gen) { bubble.state = BubbleState.IDLE; show("Server se baat nahi ho paayi. (${e.message?.take(60)})", "") }
            return
        }
        if (g != gen) return
        handle(g, res, s)
    }

    private fun handle(g: Int, res: JSONObject, s: Snapshot) {
        val say = res.optString("say")
        val next = res.optString("next", "done")
        lastNext = next
        val heard = res.optString("heard")
        ui {
            layer.caption = say
            if (heard.isNotEmpty()) layer.heard = heard
            layer.mode = res.optString("mode", layer.mode)
            layer.invalidate()
        }
        bubble.state = BubbleState.SPEAKING
        val spoke = CountDownLatch(1)
        speaking = spoke
        val audio = res.optString("audio_url")
        if (audio.isNotEmpty()) play(audio, spoke) else spoke.countDown()

        val actions = res.optJSONArray("actions") ?: JSONArray()
        val results = JSONArray()
        if (actions.length() > 0) SystemClock.sleep(450)
        for (i in 0 until actions.length()) {
            if (g != gen) return
            val a = actions.getJSONObject(i)
            val r = try { act(a, s) } catch (e: Exception) { "error: ${e.message}" }
            results.put(JSONObject().put("action", a).put("result", r))
            SystemClock.sleep(if (a.optString("type") == "type") 250 else 500)
        }
        spoke.await(25, TimeUnit.SECONDS)
        if (g != gen) return
        when (next) {
            "continue" -> {
                if (++autoSteps > 25) { bubble.state = BubbleState.IDLE; return }
                waitSettle()
                if (g == gen) turn(g, "step", null, results, false)
            }
            "wait_user" -> { bubble.state = BubbleState.WAITING; lastEventAt = SystemClock.uptimeMillis(); SystemClock.sleep(300); awaitingUser = true }
            "listen" -> listen(g, false)
            else -> {
                bubble.state = BubbleState.IDLE
                clearLater(g, 6000)
            }
        }
    }

    /** The foreground app's window. rootInActiveWindow is often null when overlays are on screen. */
    private fun appRoot(): AccessibilityNodeInfo? {
        rootInActiveWindow?.let { if (it.packageName?.toString() != packageName) return it }
        val r = Rect()
        val apps = windows.filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
        val w = apps.firstOrNull { it.isActive || it.isFocused }
            ?: apps.maxByOrNull { it.getBoundsInScreen(r); r.width() * r.height() }
        return w?.root
    }

    // ---------- actions ----------
    private fun act(a: JSONObject, s: Snapshot): String {
        val type = a.optString("type")
        val node = if (a.has("id")) s.nodes[a.optInt("id")] else null
        node?.refresh()
        return when (type) {
            "highlight" -> {
                val n = node ?: return "no such id"
                val r = Rect(); n.getBoundsInScreen(r)
                ui { layer.highlight = r; layer.invalidate() }
                "ok"
            }
            "tap" -> {
                val n = node ?: return "no such id"
                val r = Rect(); n.getBoundsInScreen(r)
                ui { layer.highlight = null; layer.tap(r.exactCenterX(), r.exactCenterY()) }
                var c: AccessibilityNodeInfo? = n
                var depth = 0
                while (c != null && !c.isClickable && depth < 6) { c = c.parent; depth++ }
                if (c != null && c.isClickable && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) "ok"
                else if (gestureTap(r.exactCenterX(), r.exactCenterY())) "ok (gesture)" else "failed"
            }
            "type" -> {
                val n = node ?: return "no such id"
                val label = listOfNotNull(n.hintText, n.text, n.contentDescription, n.viewIdResourceName).joinToString(" ")
                if (n.isPassword || secretRe.containsMatchIn(label)) return "refused: secret field, the user must type it"
                val target = if (n.isEditable) n else findEditable(n) ?: return "not editable"
                val r = Rect(); target.getBoundsInScreen(r)
                ui { layer.highlight = null; layer.tap(r.exactCenterX(), r.exactCenterY()) }
                target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                val text = a.optString("text")
                var ok = true
                var i = 0
                while (i < text.length) {   // type progressively: looks natural and triggers autocomplete
                    i = minOf(text.length, i + 2)
                    ok = setText(target, text.substring(0, i))
                    SystemClock.sleep(45)
                }
                if (text.isEmpty()) ok = setText(target, "")
                if (ok) "ok" else "failed"
            }
            "scroll" -> {
                val down = a.optString("dir", "down") != "up"
                val n = node?.let { findScrollable(it) } ?: largestScrollable(s)
                val actionId = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                if (n != null && n.performAction(actionId)) "ok" else {
                    val h = resources.displayMetrics.heightPixels; val w = resources.displayMetrics.widthPixels
                    if (swipe(w / 2f, h * (if (down) 0.72f else 0.32f), w / 2f, h * (if (down) 0.32f else 0.72f))) "ok (swipe)" else "failed"
                }
            }
            "open_app" -> {
                val i = packageManager.getLaunchIntentForPackage(a.optString("package")) ?: return "app not installed"
                startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)); "ok"
            }
            "open_url" -> {
                val i = Intent(Intent.ACTION_VIEW, Uri.parse(a.optString("url"))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                i.setPackage("com.android.chrome")
                startActivity(i); "ok"
            }
            "back" -> if (performGlobalAction(GLOBAL_ACTION_BACK)) "ok" else "failed"
            "home" -> if (performGlobalAction(GLOBAL_ACTION_HOME)) "ok" else "failed"
            else -> "unknown action"
        }
    }

    private fun setText(n: AccessibilityNodeInfo, t: String): Boolean {
        val b = Bundle(); b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, t)
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    }

    private fun findEditable(n: AccessibilityNodeInfo, depth: Int = 0): AccessibilityNodeInfo? {
        if (n.isEditable) return n
        if (depth > 4) return null
        for (i in 0 until n.childCount) n.getChild(i)?.let { c -> findEditable(c, depth + 1)?.let { return it } }
        return null
    }

    private fun findScrollable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var c: AccessibilityNodeInfo? = n
        var d = 0
        while (c != null && d < 8) { if (c.isScrollable) return c; c = c.parent; d++ }
        return null
    }

    private fun largestScrollable(s: Snapshot): AccessibilityNodeInfo? {
        val r = Rect()
        return s.nodes.values.filter { it.isScrollable }.maxByOrNull { it.getBoundsInScreen(r); r.width() * r.height() }
    }

    private fun gestureTap(x: Float, y: Float) = gesture(Path().apply { moveTo(x, y) }, 60)
    private fun swipe(x1: Float, y1: Float, x2: Float, y2: Float) = gesture(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, 350)

    private fun gesture(p: Path, ms: Long): Boolean {
        val latch = CountDownLatch(1)
        var ok = false
        main.post {
            dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, ms)).build(),
                object : GestureResultCallback() {
                    override fun onCompleted(g: GestureDescription?) { ok = true; latch.countDown() }
                    override fun onCancelled(g: GestureDescription?) { latch.countDown() }
                }, null)
        }
        latch.await(3, TimeUnit.SECONDS)
        return ok
    }

    private fun waitSettle(minMs: Long = 700, quietMs: Long = 800, maxMs: Long = 4500) {
        val start = SystemClock.uptimeMillis()
        SystemClock.sleep(minMs)
        while (SystemClock.uptimeMillis() - start < maxMs) {
            if (SystemClock.uptimeMillis() - lastEventAt > quietMs) return
            SystemClock.sleep(120)
        }
    }

    // ---------- audio / ui ----------
    private fun play(path: String, done: CountDownLatch) {
        main.post {
            try {
                val mp = MediaPlayer()
                player = mp
                mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                mp.setDataSource(Net.base + path)
                mp.setOnPreparedListener { it.start(); Net.event("play_start", "audio" to path.substringAfterLast('/')) }
                mp.setOnCompletionListener { it.release(); if (player === it) player = null; done.countDown() }
                mp.setOnErrorListener { m, _, _ -> m.release(); done.countDown(); true }
                mp.prepareAsync()
            } catch (e: Exception) { done.countDown() }
        }
    }

    private fun stopAudio() { speaking?.countDown(); main.post { try { player?.stop(); player?.release() } catch (_: Exception) {}; player = null } }

    private fun show(caption: String, heard: String) {
        ui { layer.caption = caption; layer.heard = heard; layer.invalidate() }
        if (bubble.state == BubbleState.IDLE) clearLater(gen, 6000)
    }

    /** Hide caption + highlight after a pause, unless a newer interaction has started. */
    private fun clearLater(g: Int, ms: Long) = main.postDelayed({
        if (g == gen && bubble.state == BubbleState.IDLE) {
            layer.highlight = null; layer.caption = ""; layer.heard = ""; layer.mode = ""; layer.invalidate()
        }
    }, ms)
    private fun ui(f: () -> Unit) = main.post(f)

    companion object {
        const val TAG = "Saathi"
        @Volatile var instance: SaathiService? = null
    }
}
