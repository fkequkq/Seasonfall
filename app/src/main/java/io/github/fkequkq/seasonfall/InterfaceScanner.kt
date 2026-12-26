package io.github.fkequkq.seasonfall

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import io.github.fkequkq.seasonfall.physics.UiBox

/**
 * Reads positions and types of interface elements. Text content is never requested.
 * All methods run on one worker thread.
 */
class InterfaceScanner(private val service: AccessibilityService, private val blacklist: Blacklist) {
    /** [areas]: scrolling areas by window and class, only where that is unambiguous. */
    class Result(
        val boxes: List<UiBox>, val scene: String, val blocked: Boolean = false, val areas: Map<String, Int> = emptyMap(),
        val landmarks: Landmarks = Landmarks(emptyMap()),
    )

    private val nodes = ArrayList<NodeBox>()
    private val rect = Rect()
    private var budget = 0
    private var listing = false
    private val areas = HashMap<String, Int>()
    private var marks = LinkedHashMap<Int, ArrayList<Landmark>>()

    fun scan(screenW: Int, screenH: Int, density: Float): Result {
        val t0 = System.nanoTime()
        // Animated moves send no events, so cached positions may be outdated.
        if (Build.VERSION.SDK_INT >= 33) service.clearCache()
        // Only package names are looked at before this decision.
        if (blockedAppVisible()) return Result(emptyList(), "-", blocked = true)
        listing = Stats.listNodes
        Stats.listNodes = false
        if (listing) Stats.nodeList = ArrayList()
        nodes.clear()
        areas.clear()
        marks = LinkedHashMap()
        budget = MAX_NODES
        var scene = "-"
        // Windows come front to back; later entries must end up on top.
        val windows = service.windows
        val shade = windows.any {
            it.type == AccessibilityWindowInfo.TYPE_SYSTEM && it.isActive && it.bounds().height() > screenH / 2
        }
        if (shade) scene = "system"
        else for (w in windows.asReversed()) when (w.type) {
            AccessibilityWindowInfo.TYPE_APPLICATION -> {
                val root = w.root ?: continue
                if (w.isActive || scene == "-") scene = "${root.packageName}#${w.id}"
                visit(root, -1, UiBox.NO_SCROLLERS, null, 0)
            }
            AccessibilityWindowInfo.TYPE_INPUT_METHOD -> {
                // The keyboard window may be taller than what is visible, so use its content.
                val r = w.root?.let { root -> Rect().also(root::getBoundsInScreen) } ?: w.bounds()
                if (r.top > screenH / 3 && r.height() > 80 * density) nodes += NodeBox(r.left, r.top, r.right, r.bottom, panel = true)
            }
        }
        val boxes = GeometryFilter.filter(nodes, screenW, screenH, density)
        Stats.scanMs.add((System.nanoTime() - t0) / 1e6f)
        Stats.rawNodes = nodes.size
        Stats.objects = boxes.size
        Stats.scene = scene.substringBefore('#')
        return Result(boxes, scene, areas = areas.filterValues { it != 0 }, landmarks = Landmarks(marks.mapValues { thin(it.value) }))
    }

    /** Keeps some from every part of the area: whichever way it scrolls, one end leaves the screen first. */
    private fun thin(all: List<Landmark>) =
        if (all.size <= MAX_MARKS) all else List(MAX_MARKS) { all[it * (all.size - 1) / (MAX_MARKS - 1)] }

    /** True when any visible app window, including split screen and floating ones, is on the blacklist. */
    fun blockedAppVisible(): Boolean = service.windows.any {
        if (it.type != AccessibilityWindowInfo.TYPE_APPLICATION) return@any false
        // Some apps refuse to expose their window; then the last app that announced itself decides.
        val pkg = it.root?.packageName?.toString() ?: lastOpened
        pkg != null && pkg in blacklist
    }

    /** Package of the latest window-state event. */
    @Volatile var lastOpened: String? = null

    private fun AccessibilityWindowInfo.bounds() = Rect().also { getBoundsInScreen(it) }

    private fun visit(node: AccessibilityNodeInfo, parent: Int, scrollers: IntArray, clip: Rect?, depth: Int) {
        if (budget-- <= 0 || depth > 60 || !node.isVisibleToUser) return
        node.getBoundsInScreen(rect)
        val cls = node.className?.toString().orEmpty()
        val index = nodes.size
        if (listing) Stats.nodeList += "${".".repeat(depth)}${cls.substringAfterLast('.')} ${rect.left},${rect.top} ${rect.width()}x${rect.height()}" +
            (if (node.isClickable) " click" else "") + (if (node.isLongClickable) " long" else "") + (if (node.isScrollable) " scroll" else "")
        nodes += NodeBox(rect.left, rect.top, rect.right, rect.bottom, parent,
            clickable = node.isClickable || node.isLongClickable,
            image = cls.endsWith("ImageView") || cls.endsWith(".Image"),
            text = cls.endsWith("TextView"),
            editable = node.isEditable,
            topHidden = clip != null && clip.top > 0 && rect.top <= clip.top + 1,
            scrollers = scrollers,
            card = cls == Card.NAME)
        if (clip != null && scrollers.isNotEmpty()) {
            // Whole, separate elements only: their position shows how far the area has moved.
            val inside = rect.left > clip.left && rect.right < clip.right || rect.top > clip.top && rect.bottom < clip.bottom
            val list = marks.getOrPut(scrollers.last()) { ArrayList() }
            if (inside && rect.height() > 4 && rect.width() > 4 && rect.height() < clip.height() * 0.7f)
                list += Landmark(node, Rect(rect))
        }
        var inner = scrollers
        var innerClip = clip
        if (node.isScrollable) {
            val id = node.hashCode()
            inner = scrollers + id; innerClip = Rect(rect)
            marks[id] = ArrayList()
            // Two areas of one kind cannot be told apart by an event, so neither is listed.
            areas.merge(areaKey(node.windowId, cls), id) { _, _ -> 0 }
        }
        for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it, index, inner, innerClip, depth + 1) }
    }

    companion object {
        private const val MAX_NODES = 1500
        private const val MAX_MARKS = 40
        fun areaKey(window: Int, cls: String) = "$window $cls"
    }
}
