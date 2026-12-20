package dev.novelreader

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.hardware.input.InputManager
import android.os.Build
import android.widget.TextView

val Context.prefs get() = getSharedPreferences("reader", Context.MODE_PRIVATE)
val papers = linkedMapOf("Black" to "#000000", "Gray" to "#212127", "Blue" to "#101C32", "Sepia" to "#30241E")
val inks = linkedMapOf("White" to "#FFFFFF", "Cream" to "#FFECC4", "Mint" to "#BDFFDC")
val fonts = linkedMapOf("Roboto" to "", "Open Sans" to "open.ttf", "Noto Sans" to "noto.ttf", "OpenDyslexic" to "dyslexic.otf")
val scripts = listOf("Latin", "Cyrillic", "Japanese", "Chinese", "Korean")
val Context.alphaLimit get() = if (Build.VERSION.SDK_INT >= 31)
    getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch else 1f

fun TextView.style() {
    val p = context.prefs
    textSize = p.getFloat("Size", 21f)
    letterSpacing = p.getFloat("Tracking", 0.02f)
    setLineSpacing(0f, p.getFloat("Leading", 1.18f))
    setBackgroundColor(Color.parseColor(papers[p.getString("Paper", "Blue")]))
    setTextColor(Color.parseColor(inks[p.getString("Ink", "Cream")]))
    val face = fonts[p.getString("Font", "Roboto")].orEmpty()
    if (tag != face) {
        typeface = if (face.isEmpty()) Typeface.DEFAULT else Typeface.createFromAsset(context.assets, face)
        tag = face
    }
    val pad = (resources.displayMetrics.density * 8).toInt()
    setPadding(pad, pad, pad, pad)
}

fun Context.hasUsage() = getSystemService(AppOpsManager::class.java)
    .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, applicationInfo.uid, packageName) ==
    AppOpsManager.MODE_ALLOWED

class Foreground(private val context: Context) {
    private var lastTime = 0L
    private var name: String? = null

    fun current(): String? {
        if (!context.hasUsage()) {
            lastTime = 0L
            name = null
            return null
        }
        val now = System.currentTimeMillis()
        val events = context.getSystemService(UsageStatsManager::class.java)
            .queryEvents(maxOf(now - 3600000, lastTime), now) ?: return null
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) name = event.packageName
        }
        lastTime = now
        return name
    }
}
