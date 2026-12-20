package dev.novelreader

import android.content.Context
import android.graphics.*
import android.view.*
import android.widget.*

class AreaEditor(context: Context, initial: Rect?, done: (Rect?) -> Unit) : FrameLayout(context) {
    private val dp = resources.displayMetrics.density
    private val box = initial?.let { Rect(it) } ?: Rect()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xff88e4cd.toInt()
        strokeWidth = 3 * dp
    }
    private var anchorX = 0
    private var anchorY = 0
    private val bar = LinearLayout(context)
    private val confirm = Button(context).apply {
        text = "Confirm"
        setOnClickListener { done(Rect(box)) }
    }

    init {
        setWillNotDraw(false)
        bar.addView(confirm)
        bar.addView(Button(context).apply {
            text = "Cancel"
            setOnClickListener { done(null) }
        })
        addView(bar, LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        post { update() }
        if (initial != null) {
            ink.color = Color.YELLOW
            postDelayed({ ink.color = 0xff88e4cd.toInt(); invalidate() }, 900)
        }
    }

    private fun update() {
        confirm.isEnabled = box.width() >= 40 * dp && box.height() >= 20 * dp
        val margin = (40 * dp).toInt()
        bar.translationY = if (!box.isEmpty && box.centerY() < height / 2)
            (height - bar.height - margin).coerceAtLeast(0).toFloat() else margin.toFloat()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.clipOutRect(box)
        canvas.drawColor(0x77000000)
        canvas.restore()
        if (box.isEmpty) return
        ink.style = Paint.Style.STROKE
        canvas.drawRect(box, ink)
        ink.style = Paint.Style.FILL
        for (x in listOf(box.left, box.right)) for (y in listOf(box.top, box.bottom))
            canvas.drawCircle(x.toFloat(), y.toFloat(), 8 * dp, ink)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x.toInt().coerceIn(0, width)
        val y = event.y.toInt().coerceIn(0, height)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                anchorX = x
                anchorY = y
                if (!box.isEmpty) {
                    val left = x <= box.centerX()
                    val top = y <= box.centerY()
                    val dx = x - if (left) box.left else box.right
                    val dy = y - if (top) box.top else box.bottom
                    if (kotlin.math.hypot(dx.toFloat(), dy.toFloat()) <= 26 * dp) {
                        anchorX = if (left) box.right else box.left
                        anchorY = if (top) box.bottom else box.top
                    }
                }
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                box.set(anchorX, anchorY, x, y)
                box.sort()
                update()
            }
        }
        return true
    }
}
