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
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var panel: LinearLayout? = null
    private var statusView: TextView? = null
    private var startBtn: Button? = null
    private val speedBtns = mutableMapOf<Speed, Button>()

    private var running = false
    private var speed = Speed.NORMAL
    private var stage = Stage.LIST
    private var stageTicks = 0
    private var target: String? = null
    private var blocked = 0
    private var failedScrolls = 0
    private val done = HashSet<String>()

    // ---------- lifecycle ----------
    override fun onServiceConnected() {
        super.onServiceConnected()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        speed = Speed.values().getOrElse(getSharedPreferences("cfg", MODE_PRIVATE).getInt("speed", 1)) { Speed.NORMAL }
        buildPanel()
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null || e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        when {
            pkg in TIKTOK -> panel?.visibility = View.VISIBLE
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
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.argb(235, 28, 28, 28)); cornerRadius = dp(14).toFloat()
            }
        }
        statusView = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 12f; text = "Idle - pilih speed, tekan Start"
        }
        val speedRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        Speed.values().forEach { s ->
            val b = smallBtn(s.label) {
                speed = s
                getSharedPreferences("cfg", MODE_PRIVATE).edit().putInt("speed", s.ordinal).apply()
                refreshSpeedBtns()
            }
            speedBtns[s] = b; speedRow.addView(b)
        }
        val ctrlRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        startBtn = smallBtn("Start") { if (running) stopRun("Stopped") else startRun() }
        ctrlRow.addView(startBtn)
        ctrlRow.addView(smallBtn("Log") {
            dump(rootInActiveWindow, 0); setStatus("Tree dumped ke Logcat (tag TTBB)")
        })
        root.addView(statusView); root.addView(speedRow); root.addView(ctrlRow)
        refreshSpeedBtns()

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
        panel = root
    }

    private fun refreshSpeedBtns() = speedBtns.forEach { (s, b) ->
        b.setBackgroundColor(if (s == speed) Color.rgb(254, 44, 85) else Color.rgb(90, 90, 90))
        b.setTextColor(Color.WHITE)
    }

    private fun setStatus(t: String) { statusView?.text = t }

    // ---------- run loop ----------
    private fun startRun() {
        done.clear(); blocked = 0; failedScrolls = 0; target = null
        setStage(Stage.LIST_CHECK)
        running = true
        startBtn?.text = "Stop"
        setStatus("Running...")
        handler.post(tick)
    }

    private fun stopRun(msg: String) {
        running = false
        handler.removeCallbacks(tick)
        startBtn?.text = "Start"
        setStatus("$msg | blocked: $blocked")
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            try { step() } catch (e: Exception) { Log.e(TAG, "step", e); setStatus("Error: ${e.message}") }
            if (running) handler.postDelayed(this, Random.nextLong(speed.minMs, speed.maxMs + 1))
        }
    }

    private fun setStage(s: Stage) { stage = s; stageTicks = 0 }

    private fun step() {
        val root = rootInActiveWindow ?: run { setStatus("Menunggu..."); return }
        if (root.packageName?.toString() !in TIKTOK) { setStatus("Buka TikTok > Followers"); return }
        stageTicks++

        if (stage != Stage.LIST && stage != Stage.LIST_CHECK && stageTicks > 4) {
            setStatus("Skip @$target (tersangkut)")
            performGlobalAction(GLOBAL_ACTION_BACK)
            setStage(Stage.LIST_CHECK); return
        }
        when (stage) {
            Stage.LIST_CHECK -> listCheck(root)
            Stage.LIST -> scanList(root)
            Stage.PROFILE -> openMenu(root)
            Stage.MENU -> clickBlock(root, first = true)
            Stage.CONFIRM -> clickBlock(root, first = false)
            Stage.RETURN -> { performGlobalAction(GLOBAL_ACTION_BACK); setStage(Stage.LIST_CHECK) }
        }
    }

    // pastikan kita memang kat senarai (banyak username kelihatan), kalau tak tekan back
    private fun listCheck(root: AccessibilityNodeInfo) {
        val names = ArrayList<Pair<String, AccessibilityNodeInfo>>()
        collect(root, names)
        if (names.size >= 3 || stageTicks >= 4) setStage(Stage.LIST)
        else performGlobalAction(GLOBAL_ACTION_BACK)
    }

    private fun scanList(root: AccessibilityNodeInfo) {
        val names = ArrayList<Pair<String, AccessibilityNodeInfo>>()
        collect(root, names)
        val cand = names.firstOrNull { (t, _) ->
            val u = t.removePrefix("@").lowercase()
            u !in done && BotDetector.isBot(t)
        }
        if (cand != null) {
            val u = cand.first.removePrefix("@").lowercase()
            done.add(u)
            if (clickNode(cand.second)) {
                target = u; failedScrolls = 0
                setStatus("Buka @$u | blocked: $blocked")
                setStage(Stage.PROFILE)
            }
            return
        }
        val list = findNode(root) { it.isScrollable }
        if (list?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true) {
            failedScrolls = 0
            setStatus("Scan... | blocked: $blocked")
        } else if (++failedScrolls >= 3) {
            stopRun("Siap (hujung senarai)")
        }
    }

    private fun openMenu(root: AccessibilityNodeInfo) {
        val more = findNode(root) { label(it) in MORE_DESCS }
        if (more != null && clickNode(more)) setStage(Stage.MENU)
    }

    private fun clickBlock(root: AccessibilityNodeInfo, first: Boolean) {
        val node = findNode(root) { n ->
            val l = label(n)
            l.length <= 20 && BLOCK_WORDS.any { l.startsWith(it) }
        }
        if (node != null && clickNode(node)) {
            if (first) setStage(Stage.CONFIRM) else finishBlock()
        } else if (!first) {
            finishBlock()   // takde dialog confirm = dah siap
        }
    }

    private fun finishBlock() {
        blocked++
        setStatus("Blocked @$target | total: $blocked")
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
