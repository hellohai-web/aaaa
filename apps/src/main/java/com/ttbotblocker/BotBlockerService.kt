package com.ttbotblocker

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.random.Random

class BotBlockerService : AccessibilityService() {

    private enum class Stage { LIST, PROFILE, MENU, CONFIRM, RETURN, LIST_CHECK }

    companion object {
        private const val TAG = "TTBB"
        // TikTok global + versi Asia (Malaysia guna trill)
        private val TIKTOK = setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")
        private val MORE_DESCS = setOf("more", "more options", "lagi", "pilihan", "options", "menu")
        private val BLOCK_WORDS = listOf("block", "sekat")
        private const val POLL_MS = 200L          // semak skrin tiap 200ms bila tengah tunggu butang keluar
        private const val STUCK_MS = 7000L        // skip akaun kalau satu langkah tersangkut lebih lama
        private const val CONFIRM_WAIT_MS = 500L  // bagi dialog confirm sempat keluar
        private const val END_SCROLLS = 5         // berapa kali scroll tak berubah = hujung senarai
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var panel: LinearLayout? = null
    private var panelLp: WindowManager.LayoutParams? = null
    private var statusView: TextView? = null
    private var startBtn: Button? = null
    private var modeBtn: Button? = null
    private val speedBtns = mutableMapOf<Speed, Button>()

    private var running = false
    private var speed = Speed.NORMAL
    private var useList = false
    private var stage = Stage.LIST
    private var stageStart = 0L
    private var backTries = 0
    private var nextDelay = POLL_MS
    private var restUntil = 0L
    private var sinceRest = 0
    private var target: String? = null
    private var blocked = 0
    private var failedScrolls = 0
    private var lastSig = ""
    private val done = HashSet<String>()
    private val pending = HashSet<String>()   // mod list: username yang belum di-block

    // ---------- lifecycle ----------
    override fun onServiceConnected() {
        super.onServiceConnected()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val p = getSharedPreferences("cfg", MODE_PRIVATE)
        speed = Speed.values().getOrElse(p.getInt("speed", 1)) { Speed.NORMAL }
        useList = p.getBoolean("useList", false)
        buildPanel()
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null || e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        when {
            pkg in TIKTOK -> { panel?.visibility = View.VISIBLE; if (!running) refreshMode() }
            pkg == packageName || pkg.contains("systemui") || pkg.contains("inputmethod") -> Unit
            else -> { stopRun("Berhenti (keluar TikTok)"); panel?.visibility = View.GONE }
        }
    }

    override fun onInterrupt() { stopRun("Interrupted") }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        panel?.let { runCatching { wm.removeView(it) } }
        super.onDestroy()
    }

    // ---------- overlay popup ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun smallBtn(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 11f
        minHeight = 0; minimumHeight = 0; minWidth = 0; minimumWidth = 0
        setPadding(dp(10), dp(4), dp(10), dp(4))
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34))
            .apply { setMargins(dp(2), dp(4), dp(2), 0) }
    }

    private fun buildPanel() {
        val prefs = getSharedPreferences("cfg", MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.argb(235, 28, 28, 28)); cornerRadius = dp(14).toFloat()
            }
        }
        statusView = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 12f; text = "Idle - pilih speed, tekan Start"
            maxWidth = dp(280)
        }
        val speedRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        Speed.values().forEach { s ->
            val b = smallBtn(s.label) {
                speed = s
                prefs.edit().putInt("speed", s.ordinal).apply()
                refreshSpeedBtns()
            }
            speedBtns[s] = b; speedRow.addView(b)
        }
        val ctrlRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        startBtn = smallBtn("Start") { if (running) stopRun("Stopped") else startRun() }
        modeBtn = smallBtn("") {
            if (!running) {
                useList = !useList
                prefs.edit().putBoolean("useList", useList).apply()
                refreshMode()
            }
        }
        ctrlRow.addView(startBtn); ctrlRow.addView(modeBtn)
        val ctrlRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        ctrlRow2.addView(smallBtn("Reset progress") {
            if (!running) { Targets.clearDone(this); setStatus("Progress list direset"); refreshMode() }
        })
        ctrlRow2.addView(smallBtn("Log") {
            dump(rootInActiveWindow, 0); setStatus("Tree dumped ke Logcat (tag TTBB)")
        })
        root.addView(statusView); root.addView(speedRow); root.addView(ctrlRow); root.addView(ctrlRow2)
        refreshSpeedBtns(); refreshMode()

        val lp = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = dp(8); y = dp(120) }

        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
        root.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> { sx = ev.rawX; sy = ev.rawY; ox = lp.x; oy = lp.y; true }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = ox + (ev.rawX - sx).toInt(); lp.y = oy + (ev.rawY - sy).toInt()
                    wm.updateViewLayout(root, lp); true
                }
                else -> false
            }
        }
        root.visibility = View.GONE
        wm.addView(root, lp)
        panel = root; panelLp = lp
    }

    private fun refreshSpeedBtns() = speedBtns.forEach { (s, b) ->
        b.setBackgroundColor(if (s == speed) Color.rgb(254, 44, 85) else Color.rgb(90, 90, 90))
        b.setTextColor(Color.WHITE)
    }

    private fun refreshMode() {
        val n = Targets.load(this).size
        modeBtn?.text = if (useList) "Mod: List ($n)" else "Mod: Auto-detect"
        modeBtn?.setBackgroundColor(if (useList) Color.rgb(0, 140, 90) else Color.rgb(90, 90, 90))
        modeBtn?.setTextColor(Color.WHITE)
    }

    // skrin kekal hidup masa jalan supaya fon tak tidur tengah proses
    private fun keepAwake(on: Boolean) {
        val lp = panelLp ?: return
        val p = panel ?: return
        lp.flags = if (on) WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        p.keepScreenOn = on
        runCatching { wm.updateViewLayout(p, lp) }
    }

    private fun setStatus(t: String) { statusView?.text = t }

    // ---------- run loop ----------
    private fun startRun() {
        done.clear(); pending.clear()
        blocked = 0; failedScrolls = 0; target = null; sinceRest = 0; restUntil = 0L; lastSig = ""
        if (useList) {
            val all = Targets.load(this)
            if (all.isEmpty()) { setStatus("List kosong. Upload .txt kat app dulu"); return }
            pending.addAll(all)
            pending.removeAll(Targets.loadDone(this))
            if (pending.isEmpty()) { setStatus("Semua dalam list dah siap. Tekan Reset progress kalau nak ulang"); return }
        }
        setStage(Stage.LIST_CHECK)
        running = true
        keepAwake(true)
        startBtn?.text = "Stop"
        setStatus(if (useList) "Running... baki ${pending.size}" else "Running...")
        handler.post(tick)
    }

    private fun stopRun(msg: String) {
        val was = running
        running = false
        handler.removeCallbacks(tick)
        keepAwake(false)
        startBtn?.text = "Start"
        if (was || msg.startsWith("Siap")) setStatus("$msg | blocked: $blocked" + if (useList) " | baki: ${pending.size}" else "")
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            nextDelay = POLL_MS
            try { step() } catch (e: Exception) { Log.e(TAG, "step", e); setStatus("Error: ${e.message}") }
            if (running) handler.postDelayed(this, nextDelay)
        }
    }

    private fun now() = SystemClock.uptimeMillis()
    private fun elapsed() = now() - stageStart
    private fun setStage(s: Stage) { stage = s; stageStart = now(); backTries = 0 }

    /** Jeda gaya manusia lepas satu tindakan (dirandom ikut speed). Selain tu kita poll laju je. */
    private fun pace() { nextDelay = Random.nextLong(speed.minMs, speed.maxMs + 1) }

    private fun step() {
        val t = now()
        if (t < restUntil) {
            setStatus("Rehat ${(restUntil - t) / 1000 + 1}s | blocked: $blocked" + if (useList) " | baki: ${pending.size}" else "")
            nextDelay = 1000; return
        }
        val root = rootInActiveWindow ?: run { setStatus("Menunggu..."); return }
        if (root.packageName?.toString() !in TIKTOK) { setStatus("Buka TikTok > Followers"); return }

        if (stage != Stage.LIST && stage != Stage.LIST_CHECK && elapsed() > STUCK_MS) {
            setStatus("Skip @$target (tersangkut)")
            performGlobalAction(GLOBAL_ACTION_BACK)
            setStage(Stage.LIST_CHECK); pace(); return
        }
        when (stage) {
            Stage.LIST_CHECK -> listCheck(root)
            Stage.LIST -> scanList(root)
            Stage.PROFILE -> openMenu(root)
            Stage.MENU -> clickBlock(root, first = true)
            Stage.CONFIRM -> clickBlock(root, first = false)
            Stage.RETURN -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                setStage(Stage.LIST_CHECK); pace()
                if (useList && pending.isEmpty()) { stopRun("Siap semua dalam list"); return }
                if (sinceRest >= speed.restEvery) {
                    sinceRest = 0
                    restUntil = now() + speed.restSec * 1000L
                }
            }
        }
    }

    // pastikan kita memang kat senarai (banyak username kelihatan), kalau tak tekan back
    private fun listCheck(root: AccessibilityNodeInfo) {
        val names = ArrayList<Pair<String, AccessibilityNodeInfo>>()
        collect(root, names)
        if (names.size >= 3) { setStage(Stage.LIST); return }
        if (elapsed() < 1200) return                       // tunggu transisi siap dulu
        if (++backTries > 3) { setStage(Stage.LIST); return }
        performGlobalAction(GLOBAL_ACTION_BACK)
        stageStart = now(); pace()
    }

    private fun norm(s: String) = s.removePrefix("@").lowercase()

    private fun scanList(root: AccessibilityNodeInfo) {
        val names = ArrayList<Pair<String, AccessibilityNodeInfo>>()
        collect(root, names)
        val cand = names.firstOrNull { (t, _) ->
            val u = norm(t)
            u !in done && (if (useList) u in pending else BotDetector.isBot(t))
        }
        if (cand != null) {
            val u = norm(cand.first)
            done.add(u)
            if (clickNode(cand.second)) {
                target = u; failedScrolls = 0
                setStatus("Buka @$u | blocked: $blocked" + if (useList) " | baki: ${pending.size}" else "")
                setStage(Stage.PROFILE); pace()
            }
            return
        }
        // takde sasaran kat skrin: scroll macam orang, dan kesan hujung senarai
        val sig = names.joinToString(",") { it.first }
        if (sig == lastSig) failedScrolls++ else { failedScrolls = 0; lastSig = sig }
        if (failedScrolls >= END_SCROLLS) {
            stopRun(if (useList) "Siap (hujung senarai, ${pending.size} tak jumpa)" else "Siap (hujung senarai)")
            return
        }
        humanScroll(root)
        setStatus((if (failedScrolls > 0) "Tunggu load... " else "Cari... ") +
            "| blocked: $blocked" + if (useList) " | baki: ${pending.size}" else "")
    }

    // swipe sebenar dengan jarak/laju/kedudukan sikit-sikit rawak, bukan ACTION_SCROLL tepat
    private fun humanScroll(root: AccessibilityNodeInfo) {
        val sc = ArrayList<AccessibilityNodeInfo>()
        scrollables(root, sc)
        val list = sc.maxByOrNull { val r = Rect(); it.getBoundsInScreen(r); r.width().toLong() * r.height() }
        val r = Rect()
        if (list != null) list.getBoundsInScreen(r)
        else r.set(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        val h = r.height(); val w = r.width()
        var ok = false
        var dur = 0L
        if (h > 300 && w > 100) {
            val x = r.centerX() + Random.nextInt(-w / 8, w / 8 + 1)
            val startY = r.top + (h * Random.nextDouble(0.70, 0.82)).toInt()
            val endY = (startY - (h * Random.nextDouble(0.45, 0.68)).toInt()).coerceAtLeast(r.top + dp(24))
            dur = Random.nextLong(260, 520)
            val p = Path().apply {
                moveTo(x.toFloat(), startY.toFloat())
                lineTo((x + Random.nextInt(-dp(10), dp(10) + 1)).toFloat(), endY.toFloat())
            }
            val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, dur)).build()
            ok = dispatchGesture(g, null, null)
        }
        if (!ok) list?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
        nextDelay = dur + Random.nextLong(speed.minMs, speed.maxMs + 1)
    }

    private fun openMenu(root: AccessibilityNodeInfo) {
        val more = findNode(root) { label(it) in MORE_DESCS }
        if (more != null && clickNode(more)) { setStage(Stage.MENU); pace() }
    }

    private fun clickBlock(root: AccessibilityNodeInfo, first: Boolean) {
        if (!first && elapsed() < CONFIRM_WAIT_MS) return
        val all = ArrayList<AccessibilityNodeInfo>()
        collectBlock(root, all)
        // menu: ambil yang pertama. dialog confirm: ambil yang terakhir (paling atas)
        val node = if (first) all.firstOrNull() else all.lastOrNull()
        if (node != null && clickNode(node)) {
            pace()
            if (first) setStage(Stage.CONFIRM) else finishBlock()
        } else if (!first && elapsed() > 2500) {
            finishBlock()   // takde dialog confirm = dah siap
        }
    }

    private fun finishBlock() {
        blocked++; sinceRest++
        target?.let { u ->
            if (useList) { pending.remove(u); Targets.appendDone(this, u) }
        }
        setStatus("Blocked @$target | total: $blocked" + if (useList) " | baki: ${pending.size}" else "")
        setStage(Stage.RETURN)
    }

    // ---------- helpers ----------
    private fun label(n: AccessibilityNodeInfo): String =
        (n.text ?: n.contentDescription)?.toString()?.trim()?.lowercase() ?: ""

    private fun collect(n: AccessibilityNodeInfo?, out: MutableList<Pair<String, AccessibilityNodeInfo>>) {
        if (n == null) return
        val t = n.text?.toString()
        if (!t.isNullOrBlank() && n.isVisibleToUser && BotDetector.looksLikeUsername(t)) out.add(t to n)
        for (i in 0 until n.childCount) collect(n.getChild(i), out)
    }

    private fun collectBlock(n: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>) {
        if (n == null) return
        if (n.isVisibleToUser) {
            val l = label(n)
            if (l.isNotEmpty() && l.length <= 20 && BLOCK_WORDS.any { l.startsWith(it) }) out.add(n)
        }
        for (i in 0 until n.childCount) collectBlock(n.getChild(i), out)
    }

    private fun scrollables(n: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>) {
        if (n == null) return
        if (n.isVisibleToUser && n.isScrollable) out.add(n)
        for (i in 0 until n.childCount) scrollables(n.getChild(i), out)
    }

    private fun findNode(n: AccessibilityNodeInfo?, pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (n == null) return null
        if (n.isVisibleToUser && pred(n)) return n
        for (i in 0 until n.childCount) findNode(n.getChild(i), pred)?.let { return it }
        return null
    }

    private fun clickNode(n: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = n
        var hops = 0
        while (cur != null && hops < 6) {
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            cur = cur.parent; hops++
        }
        val r = Rect(); n.getBoundsInScreen(r)
        if (r.isEmpty) return false
        val p = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 60)).build()
        return dispatchGesture(g, null, null)
    }

    private fun dump(n: AccessibilityNodeInfo?, d: Int) {
        if (n == null) return
        Log.d(TAG, " ".repeat(d) + "${n.className} id=${n.viewIdResourceName} t=${n.text} d=${n.contentDescription} click=${n.isClickable}")
        for (i in 0 until n.childCount) dump(n.getChild(i), d + 1)
    }
}
