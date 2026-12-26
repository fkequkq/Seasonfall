package io.github.fkequkq.seasonfall

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import io.github.fkequkq.seasonfall.physics.UiBox
import kotlin.math.roundToInt

/**
 * Shows the snow above other apps and keeps it attached to their interface.
 * Geometry is read on a worker thread; simulation and drawing stay on the main thread and never wait for it.
 */
class FallService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var workerThread: HandlerThread
    private lateinit var worker: Handler
    private lateinit var followThread: HandlerThread
    private lateinit var followWorker: Handler
    private val follower = ScrollFollower()
    private lateinit var wm: WindowManager
    private lateinit var settings: Settings
    private lateinit var blacklist: Blacklist
    private lateinit var scanner: InterfaceScanner
    private var view: SnowOverlayView? = null
    private lateinit var layerParams: WindowManager.LayoutParams
    private var layerAdded = false
    private var handle: Orb.Handle? = null
    private lateinit var handleParams: WindowManager.LayoutParams
    private var handleAdded = false
    private val handleRect = Rect()
    private var hidden = false
    /** A blacklisted app is visible: no overlay, no reading, no screenshots. */
    private var blocked = false
    private var checkQueued = false
    /** The screen is on and unlocked. Off, dozing, asking for a fingerprint and the lock screen all count as closed. */
    private var open = false
    private lateinit var power: PowerManager
    private lateinit var keyguard: KeyguardManager
    private lateinit var displays: DisplayManager

    private var scanQueued = false
    private var scanDue = 0L
    private var scanRunning = false
    /** Request that arrived during a scan. */
    private var nextGap = Long.MAX_VALUE
    /** Spacing of scans caused by content changes; grows while the changes move nothing. */
    private var contentGap = SCAN_GAP
    private var lastPrint = 0
    private var lastScan = 0L
    private var scene = ""
    private var lookQueued = false
    /** Hash of the scrolling area being followed, 0 when nothing scrolls. Main thread only. */
    private var following = 0
    private var lastMovement = 0L
    private val scrollReader = ScrollReader()
    private var areas: Map<String, Int> = emptyMap()
    /** Elements of the scan that the snow is currently placed by. */
    private var landmarks = Landmarks(emptyMap())
    private var detecting = false
    private var lastReading = 0L
    /** Area and offset since the scan of [landmarks] that the snow has already been moved by. */
    private var lastArea = 0
    private var lastDx = 0f
    private var lastDy = 0f
    private val moving get() = SystemClock.uptimeMillis() - lastMovement < STILL

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF, Intent.ACTION_USER_PRESENT -> Unit
                // After the screen was off, the date may have changed too.
                else -> applySettings()
            }
            checkOpen()
        }
    }

    /** Broadcasts about the screen can be seconds late; the display itself reports at once. */
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(id: Int) { if (id == Display.DEFAULT_DISPLAY) checkOpen() }
        override fun onDisplayAdded(id: Int) = Unit
        override fun onDisplayRemoved(id: Int) = Unit
    }

    private val openCheck = Runnable { checkOpen() }

    private fun checkOpen() {
        val lit = power.isInteractive && displays.getDisplay(Display.DEFAULT_DISPLAY)?.state == Display.STATE_ON
        val now = lit && !keyguard.isKeyguardLocked
        main.removeCallbacks(openCheck)
        // The message about unlocking can be late as well.
        if (lit && !now) main.postDelayed(openCheck, 300)
        if (now == open) return
        open = now
        // The icons fly in now.
        if (now) calmAt = SystemClock.uptimeMillis() + 1300
        updateRunning()
    }

    override fun onServiceConnected() {
        wm = getSystemService(WindowManager::class.java)
        power = getSystemService(PowerManager::class.java)
        keyguard = getSystemService(KeyguardManager::class.java)
        displays = getSystemService(DisplayManager::class.java)
        settings = Settings(this)
        if (!settings.ran) settings.ran = true
        blacklist = Blacklist(this)
        scanner = InterfaceScanner(this, blacklist)
        loadShapes()
        workerThread = HandlerThread("geometry").also { it.start() }
        worker = Handler(workerThread.looper)
        followThread = HandlerThread("scroll").also { it.start() }
        followWorker = Handler(followThread.looper)
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED); addAction(Intent.ACTION_TIME_CHANGED)
        })
        settings.prefs.registerOnSharedPreferenceChangeListener(this)
        blacklist.prefs.registerOnSharedPreferenceChangeListener(this)
        displays.registerDisplayListener(displayListener, main)
        Stats.connectedAt = SystemClock.elapsedRealtime()
        instance = this
        attach()
        checkOpen()
        Log.i(TAG, "connected sdk=${Build.VERSION.SDK_INT}")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) {
            instance = null
            settings.prefs.unregisterOnSharedPreferenceChangeListener(this)
            blacklist.prefs.unregisterOnSharedPreferenceChangeListener(this)
            unregisterReceiver(screenReceiver)
            displays.unregisterDisplayListener(displayListener)
            view?.running = false
            showHandle(false)
            showLayer(false)
            handle = null
            view = null
            main.removeCallbacksAndMessages(null)
            workerThread.quitSafely()
            followThread.quitSafely()
            Stats.connectedAt = 0
        }
        return false
    }

    override fun onInterrupt() = Unit

    /** `adb shell dumpsys activity service io.github.fkequkq.seasonfall`: performance numbers only, no interface content. */
    override fun dump(fd: java.io.FileDescriptor, out: java.io.PrintWriter, args: Array<out String>?) {
        out.println("cpu ${Stats.cpuPercent()}% of one core, running=${view?.running} blocked=$blocked objects=${Stats.objects} flakes=${view?.world?.count}")
        out.println("frame ${Stats.frameMs.summary("ms")}")
        out.println("frames calm/shake/falling/moving/loose/scroll/orb ${Stats.reasons.joinToString("/")}")
        out.println("physics ${Stats.physicsMs.summary("ms")}")
        out.println("draw ${Stats.drawMs.summary("ms")}")
        out.println("scan ${Stats.scanMs.summary("ms")}")
        view?.motion?.let { out.println("shakes ${it.shakes}, strongest ${it.shake.peak} m/s2, longest series ${it.shake.longest}, needed ${it.shake.threshold}") }
        out.println("poll ${Stats.pollMs.summary("ms")}")
        out.println("nodes ${Stats.rawNodes} windows ${runCatching { windows.joinToString { "${it.type}${if (it.root == null) " no access" else ""}" } }.getOrNull()}")
        if (args?.contains("reset") == true) { Stats.reset(); view?.motion?.shake?.clearStatistics() }
        runCatching { windows.firstOrNull { it.type == 1 }?.root }.getOrNull()?.let { out.println("root visible=${it.isVisibleToUser} children=${it.childCount}") }
        if (args?.contains("list") == true) { Stats.listNodes = true; main.post { queueScan(0, force = true) } }
        if (args?.contains("clear") == true) main.post { view?.motion?.onShake?.invoke() }
        view?.orb?.let { out.println("orb ${it.x.toInt()},${it.y.toInt()}") }
        if (args?.contains("nodes") == true) Stats.nodeList.toList().forEach { out.println("  $it") }
        if (args?.contains("objects") == true) {
            out.println("gap $contentGap scanned ${SystemClock.uptimeMillis() - lastScan} ms ago, following=$following")
            out.println("waiting for a look: ${unseen.size}, failures $failures, restored shapes ${shapes.restored}")
            for (t in view?.tracker?.tracks.orEmpty()) t.box.let { b ->
                val m = view?.world?.surface(t.id)?.mass() ?: 0f
                out.println("  #${t.id} ${t.x.toInt()},${t.y.toInt()} ${b.width.toInt()}x${b.height.toInt()} r=${b.radius.toInt()} z=${b.z} certain=${b.certain} looked=${shapes.fit(app(scene), b.width, b.height, b.certain)?.radius} snow=${m.toInt()}")
            }
        }
    }

    private fun attach() {
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        )
        lp.title = "Seasonfall"
        lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        val display = displays.getDisplay(Display.DEFAULT_DISPLAY)
        val v = SnowOverlayView(this, MotionInput(this) { display.rotation })
        v.orb.shareX = settings.orbX; v.orb.shareY = settings.orbY
        v.orb.onPlaced = settings::placeOrb
        layerParams = lp
        view = v
        applySettings()
        attachOrb(v)
    }

    /**
     * Adds or removes the window itself. Hiding only the view would wait for the next frame, which may not come while
     * the screen turns off: the last picture would then stay above the fingerprint prompt.
     */
    private fun showLayer(on: Boolean) {
        val v = view ?: return
        if (on == layerAdded) return
        try {
            if (on) wm.addView(v, layerParams) else wm.removeViewImmediate(v)
            layerAdded = on
        } catch (e: RuntimeException) {
            Log.w(TAG, "overlay refused", e)
        }
    }

    private fun showHandle(on: Boolean) {
        val h = handle ?: return
        if (on == handleAdded) return
        try {
            if (on) wm.addView(h, handleParams) else wm.removeViewImmediate(h)
            handleAdded = on
        } catch (e: RuntimeException) {
            Log.w(TAG, "orb refused", e)
        }
    }

    /** A small touchable window over the resting orb; everything else stays untouched by the overlay. */
    private fun attachOrb(v: SnowOverlayView) {
        val h = Orb.Handle(this, v.orb)
        val lp = WindowManager.LayoutParams(
            1, 1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.title = "SeasonfallOrb"
        if (Build.VERSION.SDK_INT >= 30) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        handleParams = lp
        handle = h
        v.onOrbRest = {
            v.orb.bounds(handleRect)
            lp.x = handleRect.left; lp.y = handleRect.top; lp.width = handleRect.width(); lp.height = handleRect.height()
            if (handleAdded) wm.updateViewLayout(h, lp)
        }
    }

    private fun updateOrb() {
        val v = view ?: return
        v.orb.visible = settings.orb
        showHandle(settings.orb && v.running)
    }

    /** Rare safety check for layout changes that no event reported. */
    private val recheck = object : Runnable {
        override fun run() {
            if (blocked) {
                if (open) { checkForeground(0); main.postDelayed(this, 1500) }
                return
            }
            if (view?.running != true) return
            if (following == 0) queueScan(RECHECK / 2)
            main.postDelayed(this, if (contentGap > SCAN_GAP) RECHECK * 2 else RECHECK)
        }
    }

    private fun updateRunning() {
        val v = view ?: return
        val on = settings.enabled && open && !hidden && !blocked
        if (on == v.running) {
            // Already hidden for another reason: still watch for the blacklisted app to go away.
            if (blocked && open) { main.removeCallbacks(recheck); main.postDelayed(recheck, 1500) }
            return
        }
        if (on) showLayer(true)
        v.running = on && layerAdded
        // Without a window nothing at all lies above the app.
        if (!on) showLayer(false)
        updateOrb()
        main.removeCallbacks(recheck)
        if (on) {
            shapes.retry(SystemClock.uptimeMillis())
            queueScan(0); main.postDelayed(recheck, RECHECK)
        } else {
            stopFollowing(); v.tracker.clear(); v.world.clearSnow()
            if (blocked && open) main.postDelayed(recheck, 1500)
        }
    }

    private fun setBlocked(value: Boolean) {
        if (blocked == value) return
        blocked = value
        scene = ""
        updateRunning()
    }

    /** Looks at package names only. */
    private fun checkForeground(delay: Long) {
        if (checkQueued) return
        checkQueued = true
        main.postDelayed({
            worker.post {
                val now = runCatching { scanner.blockedAppVisible() }.getOrDefault(true)
                main.post { checkQueued = false; setBlocked(now) }
            }
        }, delay)
    }

    override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
        if (view == null) return
        if (p === blacklist.prefs) {
            blacklist.forget()
            shapes.drop { it in blacklist }; saveShapes()
            checkForeground(0)
            return
        }
        applySettings()
        updateOrb()
        updateRunning()
    }

    private fun applySettings() {
        val v = view ?: return
        val c = v.world.config
        settings.apply(c)
        v.renderer.debug = settings.debug
        if (v.renderer.season != settings.season) v.setSeason(settings.season)
        val saver = power.isPowerSaveMode
        if (saver) c.flakeCount /= 2
        v.smooth = settings.smooth && !saver
        // The slider sets how firmly snow holds; a shake follows the same setting.
        v.motion.shake.threshold = (6.5f * c.stability).coerceIn(3.5f, 11f)
    }

    /** The test scene shows its own snow. */
    fun setHidden(value: Boolean) { hidden = value; updateRunning() }

    // ---- Interface geometry ----------------------------------------------------------------

    /** Numbers only. Off unless `adb shell setprop log.tag.SnowTrace DEBUG` was set before the service started. */
    private val tracing = Log.isLoggable("SnowTrace", Log.DEBUG)
    private inline fun trace(text: () -> String) { if (tracing) Log.d("SnowTrace", "${SystemClock.uptimeMillis()} ${text()}") }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        trace { "event ${e.eventType} t=${e.eventTime} c=${e.contentChangeTypes} ${e.className?.toString()?.substringAfterLast('.')} pos=${e.scrollX},${e.scrollY} d=${e.scrollDeltaX},${e.scrollDeltaY} f=$following" }
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) e.packageName?.let { scanner.lastOpened = it.toString() }
        // The lock screen appearing or leaving is a window change.
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) checkOpen()
        if (blocked) {
            if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) checkForeground(80)
            return
        }
        if (view?.running != true) return
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && e.packageName?.toString()?.let { it in blacklist } == true) {
            // Hide first, then verify: the app may be opening right now.
            setBlocked(true)
            return
        }
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) contentGap = SCAN_GAP
        when (e.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> { shiftByEvent(e, true); detect(SCAN_GAP) }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> { shiftByEvent(e, false); detect(contentGap) }
            AccessibilityEvent.TYPE_VIEW_CLICKED -> onClicked(e)
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> { queueScan(40, force = true); queueScanLater(450); queueScanLater(1200) }
            else -> queueScan(contentGap)
        }
    }

    private fun onClicked(e: AccessibilityEvent) {
        worker.post {
            val n = e.source ?: return@post
            val r = Rect().also(n::getBoundsInScreen)
            main.post {
                val v = view ?: return@post
                v.tracker.at(r.exactCenterX(), r.exactCenterY())?.let { v.world.knock(it.id, 0.45f) }
            }
        }
    }

    /** Lists often spring back or collapse a header after the last event, so look again a little later. */
    private fun settle() { queueScan(0); queueScanLater(350); queueScanLater(900) }

    private fun queueScanLater(delay: Long) { main.postDelayed({ queueScan(0) }, delay) }

    /**
     * An urgent request moves an already waiting scan forward. While something scrolls, positions change during
     * the scan and the follower knows better, so the scan waits for [movementEnd] unless a new window needs it.
     */
    private fun queueScan(gap: Long, force: Boolean = false) {
        if (moving && !force) return
        if (scanRunning) { nextGap = minOf(nextGap, gap); return }
        val due = maxOf(SystemClock.uptimeMillis(), lastScan + gap)
        if (scanQueued && due >= scanDue) return
        scanQueued = true
        scanDue = due
        main.removeCallbacks(scanTask)
        main.postAtTime(scanTask, due)
    }

    private val scanTask = Runnable { startScan() }

    private fun startScan() {
        scanQueued = false
        lastScan = SystemClock.uptimeMillis()
        val v = view
        if (v == null || !v.running || v.width == 0) return
        val w = v.width
        val h = v.height
        val density = resources.displayMetrics.density
        scanRunning = true
        worker.post {
            val result = runCatching { scanner.scan(w, h, density) }.onFailure { Log.w(TAG, "scan failed", it) }.getOrNull()
            main.post {
                scanRunning = false
                trace { "scan began=$lastScan moved=${lastMovement > lastScan} n=${result?.boxes?.size} " + result?.boxes?.filter { it.scrollers.isNotEmpty() }?.take(8)?.joinToString { "${it.left.toInt()},${it.top.toInt()}" } }
                if (result != null && result.blocked) setBlocked(true)
                else if (result != null && result.scene == scene && lastMovement > lastScan) {
                    // Read during a movement: these positions are already wrong. movementEnd asks again.
                    if (!moving) nextGap = 0
                } else if (result != null && view?.running == true) {
                    areas = result.areas
                    if (following != 0) stopFollowing()
                    use(result.landmarks)
                    val print = fingerprint(result)
                    val changed = print != lastPrint
                    // Videos and clocks report changes all the time without moving anything.
                    contentGap = if (print == lastPrint) minOf(contentGap * 2, MAX_SCAN_GAP) else SCAN_GAP
                    lastPrint = print
                    view?.show(refine(result), result.scene)
                    scene = result.scene
                    // Positions differ from the previous scan, so they may still be changing.
                    if (changed) detect(0)
                }
                val again = nextGap
                nextGap = Long.MAX_VALUE
                if (again != Long.MAX_VALUE) queueScan(again)
            }
        }
    }

    private fun fingerprint(r: InterfaceScanner.Result): Int {
        var k = r.scene.hashCode()
        for (b in r.boxes) {
            k = k * 31 + b.left.toInt(); k = k * 31 + b.top.toInt()
            k = k * 31 + b.width.toInt(); k = k * 31 + b.height.toInt()
        }
        return k
    }

    /** Something in the interface moves right now. */
    private fun moved() {
        lastMovement = SystemClock.uptimeMillis()
        view?.fullRate = true
        main.removeCallbacks(movementEnd)
        main.postDelayed(movementEnd, STILL + 5)
    }

    private val movementEnd = Runnable { stopFollowing(); settle() }

    private fun use(marks: Landmarks) {
        landmarks = marks
        lastArea = 0; lastDx = 0f; lastDy = 0f
    }

    /** Moves the snow by the distance contained in the event while no exact reading is available. */
    private fun shiftByEvent(e: AccessibilityEvent, scrolled: Boolean) {
        if (Build.VERSION.SDK_INT < 28) return
        val area = InterfaceScanner.areaKey(e.windowId, e.className?.toString() ?: return)
        val id = areas[area] ?: return
        val m = scrollReader.read(area, scrolled, e.scrollX, e.scrollY, e.scrollDeltaX, e.scrollDeltaY, e.eventTime) ?: return
        if (following != 0 && SystemClock.uptimeMillis() - lastReading < 60) return
        // Lists report the distance up to a tenth of a second late; a reading may already contain it.
        if (!scrollReader.exact(area)) return
        moved()
        trace { "shift ${m.dx},${m.dy} in ${m.seconds}" }
        view?.tracker?.shift(id, m.dx, m.dy, m.seconds, SystemClock.uptimeMillis() / 1e3)
    }

    /** Checks with one quick reading whether content has moved; follows it if so and asks for a scan if not. */
    private fun detect(gap: Long) {
        if (following != 0 || detecting) return
        val marks = landmarks
        if (marks.byArea.isEmpty()) { queueScan(gap); return }
        detecting = true
        val known = lastArea
        val x = lastDx
        val y = lastDy
        followWorker.post {
            val o = runCatching { follower.detect(marks, known, x, y) }.getOrNull()
            main.post {
                detecting = false
                if (view?.running != true) return@post
                trace { "detect ${o?.dx},${o?.dy}" }
                if (marks !== landmarks) { detect(gap); return@post }
                if (o == null) { queueScan(gap); return@post }
                following = o.area
                apply(o)
                follow(marks)
            }
        }
    }

    private fun apply(o: ScrollFollower.Offset) {
        lastReading = SystemClock.uptimeMillis()
        if (o.area != lastArea || o.dx != lastDx || o.dy != lastDy) moved()
        lastArea = o.area; lastDx = o.dx; lastDy = o.dy
        view?.tracker?.offset(o.area, o.dx, o.dy, o.at / 1e3)
    }

    private fun follow(marks: Landmarks) {
        val started = SystemClock.uptimeMillis()
        followWorker.post {
            val t0 = System.nanoTime()
            val o = runCatching { follower.next(marks) }.getOrNull()
            Stats.pollMs.add((System.nanoTime() - t0) / 1e6f)
            main.post {
                if (following == 0 || marks !== landmarks || view?.running != true) return@post
                trace { "at ${o?.dx},${o?.dy} read=${o?.at}" }
                // Every known element has left the screen; movementEnd looks for new ones.
                if (o == null) {
                    view?.tracker?.left(following)
                    following = 0; use(Landmarks(emptyMap()))
                    return@post
                }
                apply(o)
                // Once its snow has fallen, only the end of the movement matters.
                val pause = if (view?.tracker?.follows(o.area) == true) 9 else 50
                main.postDelayed({ if (following != 0) follow(marks) }, (started + pause - SystemClock.uptimeMillis()).coerceAtLeast(0))
            }
        }
    }

    private fun stopFollowing() {
        following = 0
        view?.fullRate = false
    }

    // ---- Looking at the screen ---------------------------------------------------------------

    private val shapes = Shapes()
    private fun app(scene: String) = scene.substringBefore('#')
    private val shapeMemory by lazy { getSharedPreferences("shapes", MODE_PRIVATE) }
    /** Sizes in px only hold for one display setting. The first number is the version of the format. */
    private val display get() = resources.displayMetrics.let { "2 ${minOf(it.widthPixels, it.heightPixels)} ${it.densityDpi}" }

    private fun loadShapes() {
        if (shapeMemory.getString("display", null) != display) return
        shapes.read(shapeMemory.getString("shapes", null) ?: return)
        shapes.drop { it in blacklist }
        saveShapes()
    }

    private fun saveShapes() {
        if (shapes.dirty) shapeMemory.edit().putString("display", display).putString("shapes", shapes.write()).apply()
    }

    /** Objects of the latest scan whose shape is still unknown or not confirmed. */
    private var unseen: List<UiBox> = emptyList()
    /** Scene whose brightness is known. */
    private var litScene = ""
    /** Failed screenshots in a row; protected windows never allow one. */
    private var failures = 0
    /** Opening animations are over at this time. */
    private var calmAt = 0L

    /** Replaces guessed corner radii by measured ones and asks for a look when a new kind of object shows up. */
    private fun refine(r: InterfaceScanner.Result): List<UiBox> {
        val now = SystemClock.uptimeMillis()
        if (r.scene != scene) { failures = 0; calmAt = maxOf(calmAt, now + 700); shapes.retry(now) }
        val guess = Build.VERSION.SDK_INT < 30 || failures >= 3
        val new = ArrayList<UiBox>()
        val out = r.boxes.mapNotNull { b ->
            val m = shapes.fit(app(r.scene), b.width, b.height, b.certain)
            when {
                m == null -> if (guess) b else { new += b; null }
                // Looked at the screen and found no edge: a touch area or text row, not an object.
                m.radius.isNaN() -> if (b.certain) b else null
                else -> {
                    if (!guess && shapes.unconfirmed(app(r.scene), b.width, b.height, b.certain) && !covered(b)) new += b
                    UiBox(b.left + m.left, b.top + m.top, b.width - m.left - m.right, b.height - 2 * m.top, m.radius, b.z, b.scrollers, b.certain)
                }
            }
        }
        unseen = new
        if (new.isNotEmpty() || r.scene != scene) queueLook()
        return out
    }

    /** The part of the picture that would show the edge of [b] shows snow. Flat snow on a round object looks like a flat object. */
    private fun covered(b: UiBox) = view?.world?.let {
        val density = resources.displayMetrics.density
        it.covers(b.left, b.top - 4 * density, b.left + b.width, b.top + minOf(minOf(b.width, b.height) / 2, 60 * density))
    } ?: true

    /** One screenshot when the window or its objects change. It stays in memory and is discarded immediately. */
    private fun queueLook() {
        if (Build.VERSION.SDK_INT < 30 || lookQueued) return
        lookQueued = true
        val now = SystemClock.uptimeMillis()
        val pause = unseen.minOfOrNull { shapes.wait(app(scene), it.width, it.height, it.certain, now) } ?: 0
        main.postDelayed({
            lookQueued = false
            val v = view
            if (v != null && v.running) { if (!still()) queueLook() else worker.post {
                // Checked again right before the picture is taken.
                val stop = runCatching { scanner.blockedAppVisible() }.getOrDefault(true)
                main.post { if (stop) setBlocked(true) else if (v.running) { if (still()) look(v) else queueLook() } }
            } }
        }, maxOf(450, pause))
    }

    /**
     * The picture and the known positions only belong together when nothing has moved for a while. Ripples, falling
     * heaps and the lock screen would hide the edges.
     */
    private fun still(): Boolean {
        val now = SystemClock.uptimeMillis()
        val busy = view?.world?.let { it.waving || it.motionReason() == 1 } ?: true
        return following == 0 && !scanRunning && !busy && now - lastMovement > 500 && now >= calmAt &&
            !keyguard.isKeyguardLocked
    }

    @RequiresApi(30)
    private fun look(v: SnowOverlayView) {
        val at = scene
        val asked = SystemClock.uptimeMillis()
        // What is hidden now gets its turn after a later scan.
        val boxes = unseen.filterNot(::covered)
        if (boxes.isEmpty() && at == litScene) return
        val width = v.width
        val density = resources.displayMetrics.density
        takeScreenshot(Display.DEFAULT_DISPLAY, { worker.post(it) }, object : TakeScreenshotCallback {
            override fun onSuccess(s: ScreenshotResult) {
                val buffer = s.hardwareBuffer
                val found = ArrayList<Pair<UiBox, Fit?>>()
                val light: Boolean
                try {
                    val hw = Bitmap.wrapHardwareBuffer(buffer, s.colorSpace) ?: return
                    val bmp = hw.copy(Bitmap.Config.ARGB_8888, false)
                    hw.recycle()
                    light = brightness(bmp) > 175
                    val k = bmp.width / width.toFloat()
                    for (b in boxes) {
                        val pixel = { x: Int, y: Int -> if (x < 0 || y < 0 || x >= bmp.width || y >= bmp.height) 0 else bmp.getPixel(x, y) }
                        val r = ContourFit.radius(b.left * k, b.top * k, b.width * k, b.height * k, density * k, pixel)
                        found += b to when {
                            r != null -> Fit(r / k)
                            b.certain -> null
                            else -> ContourFit.inside(b.left * k, b.top * k, b.width * k, b.height * k, density * k, pixel)
                                ?.let { Fit(it.radius / k, it.left / k, it.top / k, it.right / k) }
                        }
                    }
                    bmp.recycle()
                } finally { buffer.close() }
                main.post {
                    if (at != scene || lastMovement > asked) { queueLook(); return@post }
                    view?.renderer?.lightBackground = light
                    litScene = at
                    failures = 0
                    // Several objects of one size: clear results count, however many are unclear, and the middle one decides.
                    for (same in found.groupBy { (b, _) -> Triple(b.width.toInt() / 4, b.height.toInt() / 4, b.certain) }.values) {
                        val clear = same.mapNotNull { it.second }.sortedBy { it.radius }
                        val b = same[0].first
                        shapes.looked(app(at), b.width, b.height, clear.getOrNull(clear.size / 2), asked, b.certain)
                    }
                    saveShapes()
                    queueScan(0)
                }
            }
            override fun onFailure(code: Int) { main.post {
                // Asking too soon says nothing about whether this window allows pictures.
                if (code == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) queueLook() else { failures++; queueScan(0) }
            } }
        })
    }

    private fun brightness(bmp: Bitmap): Long {
        var sum = 0L
        var n = 0
        for (y in bmp.height / 20 until bmp.height step bmp.height / 40)
            for (x in bmp.width / 40 until bmp.width step bmp.width / 20) {
                val p = bmp.getPixel(x, y)
                sum += (p shr 16 and 255) * 3 + (p shr 8 and 255) * 6 + (p and 255)
                n++
            }
        return sum / n / 10
    }

    companion object {
        private const val TAG = "Seasonfall"
        private const val SCAN_GAP = 150L
        /** Without movement for this long, a scroll counts as finished. */
        private const val STILL = 200L
        private const val MAX_SCAN_GAP = 400L
        private const val RECHECK = 4000L
        /** Set only between connect and unbind. */
        @SuppressLint("StaticFieldLeak")
        @Volatile var instance: FallService? = null
            private set
    }
}
