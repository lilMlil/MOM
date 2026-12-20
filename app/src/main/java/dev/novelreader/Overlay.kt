package dev.novelreader

import android.content.Context
import android.graphics.*
import android.view.*
import android.view.WindowManager.LayoutParams
import android.widget.TextView
import kotlin.math.hypot

class Overlay(private val context: Context, private val toggle: () -> Unit) {
    private val windows = if (android.os.Build.VERSION.SDK_INT >= 30) {
        val display = context.getSystemService(android.hardware.display.DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY)
        context.createDisplayContext(display).createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    } else context
    private val wm = windows.getSystemService(WindowManager::class.java)
    private val dp = context.resources.displayMetrics.density
    private fun params(w: Int, h: Int) = LayoutParams(w, h, LayoutParams.TYPE_APPLICATION_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        if (android.os.Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
    }
    private val button = TextView(windows)
    private val size = (48 * dp).toInt()
    private val position = params(size, size).apply { y = size * 2; x = size / 2 }
    private val panel = TextView(windows)
    private var picker: View? = null
    private var small = false
    private var pages = emptyList<String>()
    private var index = 0
    private var active = false

    fun start() {
        button.apply {
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(0xff88e4cd.toInt())
            }
            setOnClickListener { toggle() }
            setOnLongClickListener {
                small = !small
                position.width = if (small) size * 2 / 3 else size
                position.height = position.width
                wm.updateViewLayout(button, position)
                true
            }
            var x0 = 0f
            var y0 = 0f
            var left0 = 0
            var top0 = 0
            var moving = false
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        x0 = e.rawX; y0 = e.rawY
                        left0 = position.x; top0 = position.y
                        moving = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - x0
                        val dy = e.rawY - y0
                        if (hypot(dx, dy) > 6 * dp) moving = true
                        if (moving) {
                            cancelLongPress()
                            position.x = (left0 + dx).toInt().coerceIn(0, bounds().width() - position.width)
                            position.y = (top0 + dy).toInt().coerceIn(0, bounds().height() - position.height)
                            wm.updateViewLayout(button, position)
                        }
                    }
                    MotionEvent.ACTION_UP -> if (moving) {
                        isPressed = false
                        return@setOnTouchListener true
                    }
                }
                false
            }
        }
        label()
        wm.addView(button, position)
    }

    fun bounds(): Rect {
        if (android.os.Build.VERSION.SDK_INT >= 30) return wm.maximumWindowMetrics.bounds
        val point = Point()
        wm.defaultDisplay.getRealSize(point)
        return Rect(0, 0, point.x, point.y)
    }

    fun select(suggestion: Rect?, done: (Rect?) -> Unit) {
        val view = object : View(windows) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = dp * 17
                textAlign = Paint.Align.CENTER
                strokeWidth = dp * 2
            }
            val box = suggestion?.let { Rect(it) } ?: Rect()
            var sx = 0
            var sy = 0
            override fun onDraw(canvas: Canvas) {
                canvas.drawColor(0x55000000)
                paint.style = Paint.Style.FILL
                val hint = if (suggestion == null) "Drag over dialogue · Tap to cancel"
                    else "Tap to accept · Drag to replace"
                canvas.drawText(hint, width / 2f, height * .25f, paint)
                paint.style = Paint.Style.STROKE
                canvas.drawRect(box, paint)
            }
            override fun onTouchEvent(event: MotionEvent): Boolean {
                val x = event.rawX.toInt()
                val y = event.rawY.toInt()
                if (event.action == MotionEvent.ACTION_DOWN) { sx = x; sy = y }
                box.set(sx, sy, x, y)
                box.sort()
                invalidate()
                if (event.action == MotionEvent.ACTION_UP || event.action == MotionEvent.ACTION_CANCEL) {
                    cancelSelection()
                    if (event.action == MotionEvent.ACTION_UP && box.width() < 6 * dp && box.height() < 6 * dp) {
                        done(suggestion)
                        return true
                    }
                    done(box.takeIf { event.action == MotionEvent.ACTION_UP &&
                        it.intersect(bounds()) && it.width() > 40 * dp && it.height() > 24 * dp })
                }
                return true
            }
        }
        picker = view
        wm.addView(view, params(-1, -1))
    }

    fun reposition() {
        position.x = position.x.coerceIn(0, bounds().width() - position.width)
        position.y = position.y.coerceIn(0, bounds().height() - position.height)
        wm.updateViewLayout(button, position)
    }

    fun cancelSelection() {
        picker?.let { wm.removeViewImmediate(it) }
        picker = null
    }

    private fun label() {
        button.text = when {
            index < pages.lastIndex -> "›"
            active -> "Ⅱ"
            else -> "Aa"
        }
    }

    fun next(): Boolean {
        if (index >= pages.lastIndex) return false
        panel.text = pages[++index]
        label()
        return true
    }

    fun visible(show: Boolean) { panel.visibility = if (show) View.VISIBLE else View.INVISIBLE }
    fun clear(enabled: Boolean) {
        if (panel.parent != null) wm.removeViewImmediate(panel)
        pages = emptyList()
        active = enabled
        label()
    }

    fun render(box: Rect, text: String) {
        clear(true)
        if (text.isBlank()) return
        val layout = params(box.width(), box.height()).apply {
            x = box.left
            y = box.top
            flags = flags or LayoutParams.FLAG_NOT_TOUCHABLE
            alpha = context.prefs.getFloat("Opacity", 1f).coerceAtMost(context.alphaLimit)
        }
        panel.style()
        val limit = if (context.prefs.getBoolean("Chunks", false)) 100 else Int.MAX_VALUE
        val available = (box.width() - 2 * panel.paddingLeft).coerceAtLeast(1)
        val lines = android.text.StaticLayout.Builder.obtain(text, 0, text.length, panel.paint, available)
            .setLineSpacing(0f, panel.lineSpacingMultiplier).build()
        pages = buildList {
            var first = 0
            for (line in 0 until lines.lineCount) {
                val start = lines.getLineStart(first)
                if (line > first && (lines.getLineBottom(line) - lines.getLineTop(first) >
                        box.height() - 2 * panel.paddingTop || lines.getLineEnd(line) - start > limit)) {
                    add(text.substring(start, lines.getLineStart(line)).trim())
                    first = line
                }
            }
            add(text.substring(lines.getLineStart(first)).trim())
        }.filter { it.isNotBlank() }
        index = 0
        panel.text = pages.first()
        visible(true)
        wm.addView(panel, layout)
        label()
    }

    fun close() {
        cancelSelection()
        clear(false)
        if (button.parent != null) wm.removeViewImmediate(button)
    }
}
