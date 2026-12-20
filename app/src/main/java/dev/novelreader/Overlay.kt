package dev.novelreader

import android.content.Context
import android.graphics.*
import android.view.*
import android.view.WindowManager.LayoutParams
import android.widget.*
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import kotlin.math.hypot

class Overlay(private val context: Context, private val toggle: () -> Unit, private val menu: () -> Unit) {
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
    private lateinit var measured: StaticLayout
    private var pad = 0
    private val panel = object : View(windows) {
        override fun onDraw(canvas: Canvas) {
            if (pages.isEmpty()) return
            val page = pages[index]
            val top = measured.getLineTop(page.first)
            val bottom = measured.getLineBottom(page.last)
            canvas.save()
            canvas.translate(pad.toFloat(), (pad - top).toFloat())
            canvas.clipRect(-pad, top, measured.width + pad, bottom)
            measured.draw(canvas)
            canvas.restore()
        }
    }
    private var picker: View? = null
    private var small = false
    private var pages = emptyList<IntRange>()
    private var index = 0
    private var active = false
    private var lastText = ""
    private val styleView = TextView(windows)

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
                menu()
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

    fun collapse() {
        small = !small
        position.width = if (small) size * 2 / 3 else size
        position.height = position.width
        reposition()
    }

    private fun showPicker(view: View) {
        cancelSelection()
        wm.addView(view, params(-1, -1))
        picker = view
    }

    fun select(suggestion: Rect?, done: (Rect?) -> Unit) {
        showPicker(AreaEditor(windows, suggestion) { result ->
            cancelSelection()
            done(result)
        })
    }

    fun actions(items: List<Pair<String, () -> Unit>>) {
        val list = LinearLayout(windows).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(size, size, size, size)
            setBackgroundColor(0xdd101621.toInt())
        }
        for ((title, action) in items) {
            list.addView(Button(windows).apply {
                text = title
                isAllCaps = false
                setOnClickListener { cancelSelection(); action() }
            })
        }
        showPicker(ScrollView(windows).apply { isFillViewport = true; addView(list) })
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
        button.textSize = if (index < pages.lastIndex) 11f else 16f
        button.contentDescription = if (index < pages.lastIndex) "Tap to continue" else "Reader · Hold for menu"
        button.text = when {
            index < pages.lastIndex -> "Next"
            active -> "Ⅱ"
            else -> "Aa"
        }
    }

    fun next(): Boolean {
        if (index >= pages.lastIndex) return false
        index++
        panel.invalidate()
        label()
        return true
    }

    fun showBubble(show: Boolean) { button.visibility = if (show) View.VISIBLE else View.INVISIBLE }

    fun visible(show: Boolean) { panel.visibility = if (show) View.VISIBLE else View.INVISIBLE }
    fun clear(enabled: Boolean) {
        if (panel.parent != null) wm.removeViewImmediate(panel)
        pages = emptyList()
        lastText = ""
        active = enabled
        label()
    }

    fun render(box: Rect, text: String) {
        if (text.isNotBlank() && text == lastText && panel.parent != null) return
        clear(true)
        if (text.isBlank()) return
        lastText = text
        val style = styleView.apply { style() }
        val p = context.prefs
        val minimum = p.getFloat("Minimum", 12f)
        val screen = bounds()
        val preferred = maxOf(minimum, p.getFloat("Size", 21f))
        fun pixels(sp: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, windows.resources.displayMetrics)
        pad = style.paddingLeft
        val width = maxOf(box.width(), (2 * pixels(preferred)).toInt() + 2 * pad).coerceAtMost(screen.width())
        val limit = if (p.getBoolean("Chunks", false)) 100 else Int.MAX_VALUE
        // Draw the same StaticLayout we measure. Re-laying out page substrings
        // in a TextView can change wrapping, fallback metrics and font padding.
        fun layout(sp: Float): StaticLayout {
            val paint = TextPaint(style.paint).apply { textSize = pixels(sp); color = style.currentTextColor }
            return StaticLayout.Builder.obtain(text, 0, text.length, paint, width - 2 * pad)
                .setIncludePad(true).setUseLineSpacingFromFallbacks(true)
                .setLineSpacing(0f, style.lineSpacingMultiplier).build()
        }
        val minimumLayout = layout(minimum)
        val tallest = (0 until minimumLayout.lineCount).maxOf {
            minimumLayout.getLineBottom(it) - minimumLayout.getLineTop(it)
        }
        // If a selection at the very top cannot hold even one line, shift it down.
        val bottom = maxOf(box.bottom, tallest + 2 * pad).coerceAtMost(screen.height())
        // Keep a strip for the bubble when the panel would fill the display.
        val upperLimit = if (screen.height() - bottom >= position.height) 0
            else minOf(position.height + (28 * dp).toInt(), bottom - tallest - 2 * pad).coerceAtLeast(0)
        val capacity = bottom - upperLimit - 2 * pad
        val fit = fitText(preferred, minimum, minOf(box.height() - 2 * pad, capacity), capacity, limit) { sp ->
            measured = if (sp == minimum) minimumLayout else layout(sp)
            List(measured.lineCount) { Line(measured.getLineBottom(it), measured.getLineEnd(it)) }
        }
        pages = fit.pages.filter { range ->
            text.substring(measured.getLineStart(range.first), measured.getLineEnd(range.last)).isNotBlank()
        }
        index = 0
        panel.background = style.background
        val layout = params(width, fit.height + 2 * pad).apply {
            x = minOf(box.left, screen.width() - width)
            y = bottom - height
            flags = flags or LayoutParams.FLAG_NOT_TOUCHABLE
            alpha = p.getFloat("Opacity", 1f).coerceAtMost(context.alphaLimit)
        }
        visible(true)
        wm.addView(panel, layout)
        // Keep the separate Next button above the non-touchable reading panel.
        if (Rect.intersects(Rect(layout.x, layout.y, layout.x + width, bottom),
                Rect(position.x, position.y, position.x + position.width, position.y + position.height))) {
            position.y = if (layout.y < position.height && screen.height() - bottom >= position.height)
                bottom else (layout.y - position.height).coerceAtLeast(0)
            reposition()
        }
        label()
    }

    fun close() {
        cancelSelection()
        clear(false)
        if (button.parent != null) wm.removeViewImmediate(button)
    }
}
