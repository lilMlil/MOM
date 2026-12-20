package dev.novelreader

import android.app.*
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.provider.Settings
import android.widget.Toast
import android.util.Log
import kotlin.math.roundToInt
import java.util.concurrent.Executors

class ReaderService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val foreground by lazy { Foreground(this) }
    private val overlay by lazy { Overlay(this, ::toggle, ::menu) }
    private val ocr by lazy { Ocr(this) }
    private var capture: Capture? = null
    private var region: Rect? = null
    private var key = ""
    private var generation = 0
    private var busy = false
    private var selecting = false
    private var emptySlides = 0
    private var shown = false
    private var single = false
    private val temporary = mutableMapOf<String, String>()

    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        if (intent?.action == "stop") stopSelf()
        else if (capture == null && intent != null) {
            runCatching { begin(intent) }.onFailure {
                message("Could not start. Check overlay permission and approve capture again.")
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun begin(intent: Intent) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("reading", "Reading", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, ReaderService::class.java).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE)
        startForeground(23, Notification.Builder(this, "reading")
            .setSmallIcon(R.drawable.book).setContentTitle("NovelReader is capturing")
            .setContentText("Tap to stop screen capture").setContentIntent(stop)
            .setOngoing(true).build())
        single = intent.getBooleanExtra("single", false)
        val token = requireNotNull(intent.getParcelableExtra<Intent>("token"))
        val projection = requireNotNull(getSystemService(MediaProjectionManager::class.java)
            .getMediaProjection(Activity.RESULT_OK, token))
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, main)
        capture = Capture(projection)
        resize()
        overlay.start()
        main.post(tick)
    }

    private fun resize() {
        val bounds = overlay.bounds()
        capture?.resize(bounds.width(), bounds.height(), resources.displayMetrics.densityDpi)
    }

    private fun currentKey(): String {
        val target = foreground.current() ?: "temporary"
        return "box/$target/" + if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            "landscape" else "portrait"
    }

    // Keep the original key as slot 1 so existing installations need no migration.
    private fun slotKey(id: Int) = if (id == 1) key else "$key/$id"
    private fun get(name: String) = temporary[name] ?: prefs.getString(name, null)
    private fun put(name: String, value: String?) {
        if (key.startsWith("box/temporary/")) {
            if (value == null) temporary.remove(name) else temporary[name] = value
        } else prefs.edit().putString(name, value).apply()
    }

    private fun slots(): List<Int> = (temporary.keys + prefs.all.keys).mapNotNull {
        when {
            it == key -> 1
            it.startsWith("$key/") -> it.substringAfterLast('/').toIntOrNull()
            else -> null
        }
    }.sorted()

    private fun activeSlot(): Int {
        val saved = get("active/$key")?.toIntOrNull()
        return saved?.takeIf { get(slotKey(it)) != null } ?: slots().firstOrNull() ?: 1
    }

    private fun restore(): Rect? {
        val raw = get(slotKey(activeSlot())) ?: return null
        val values = raw.split(",").map { it.toFloat() }
        val screen = overlay.bounds()
        fun x(i: Int) = (values[i] * screen.width()).roundToInt()
        fun y(i: Int) = (values[i] * screen.height()).roundToInt()
        return Rect(x(0), y(1), x(2), y(3))
    }

    private fun activate(box: Rect?) {
        generation++
        selecting = false
        emptySlides = 0
        shown = false
        region = box
        capture?.reset()
        overlay.showBubble(true)
        overlay.clear(box != null)
    }

    private fun toggle() {
        if (selecting) return
        val target = currentKey()
        if (target != key) activate(null)
        key = target
        if (overlay.next()) return
        if (region != null) return activate(null)
        resumeOrSelect()
    }

    private fun resumeOrSelect() {
        val saved = restore()
        when {
            saved != null -> activate(saved)
            prefs.getBoolean("Suggest", true) -> detect()
            else -> pick(null)
        }
    }

    private fun menu() {
        val target = currentKey()
        val previous = region.takeIf { key == target }
        key = target
        activate(null)
        selecting = true
        val ids = slots()
        val active = activeSlot()
        val items = mutableListOf<Pair<String, () -> Unit>>()
        items += "Select area manually" to { pick(restore()) }
        items += "Auto-detect area" to { detect() }
        items += "Toggle overlay on/off" to { if (previous == null) resumeOrSelect() else activate(null) }
        items += "Reset area for this app" to {
            put(slotKey(active), null)
            put("active/$key", null)
            activate(null)
        }
        items += "Settings" to {
            activate(null)
            startActivity(Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
        items += "Add another area" to { pick(null, (ids.maxOrNull() ?: 0) + 1) }
        for (id in ids) {
            val suffix = if (active == id) " (current)" else ""
            items += "Read area $id$suffix" to {
                put("active/$key", id.toString())
                activate(restore())
            }
            items += "Delete area $id" to {
                put(slotKey(id), null)
                activate(if (id == active) null else previous)
            }
        }
        items += "Resize bubble" to { overlay.collapse(); activate(previous) }
        items += "Close" to { activate(previous) }
        overlay.actions(items)
    }

    private fun detect(recovery: Boolean = false) {
        activate(null)
        selecting = true
        val revision = generation
        val script = prefs.getString("Script", "Latin")!!
        val bottom = overlay.bounds().apply { top = height() * 2 / 5 }
        if (!single) {
            capture?.discard()
            overlay.showBubble(false)
        }
        fun finish(guess: Rect?, reason: String) {
            if (revision != generation) return
            overlay.showBubble(true)
            if (currentKey() != key) {
                Log.d("NovelReader", "Detection cancelled: foreground app changed")
                return activate(null)
            }
            if (guess == null) {
                Log.d("NovelReader", "Detection failed: $reason")
                if (recovery) activate(restore()) else pick(null)
            } else {
                guess.offset(0, bottom.top)
                Log.d("NovelReader", "Detection succeeded: largest cluster $guess")
                pick(guess)
            }
        }
        // Give the compositor time to remove our previous menu or panel.
        fun snapshot(attempt: Int) {
            if (revision != generation) return
            val image = runCatching { capture?.snapshot(bottom) }.getOrNull()
            if (image == null) {
                if (attempt < 3) main.postDelayed({ snapshot(attempt + 1) }, 120)
                else finish(null, "no capture frame after four attempts")
                return
            }
            overlay.showBubble(true)
            worker.execute {
                val result = runCatching { ocr.suggest(image, script) }
                image.recycle()
                main.post {
                    finish(result.getOrNull(), result.exceptionOrNull()?.javaClass?.simpleName
                        ?: "no usable lower-screen blocks")
                }
            }
        }
        main.postDelayed({ snapshot(0) }, 150)
    }

    private fun pick(suggestion: Rect?, id: Int = activeSlot()) {
        selecting = true
        overlay.select(suggestion) { box ->
            if (key != currentKey()) return@select activate(null)
            if (box != null) {
                val screen = overlay.bounds()
                val w = screen.width().toFloat()
                val h = screen.height().toFloat()
                put(slotKey(id), listOf(box.left/w, box.top/h, box.right/w, box.bottom/h).joinToString(","))
                put("active/$key", id.toString())
            }
            if (!single) capture?.discard()
            activate(box ?: restore())
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            try {
                check(Settings.canDrawOverlays(this@ReaderService))
                if ((region != null || selecting) && currentKey() != key) {
                    overlay.cancelSelection()
                    activate(null)
                }
                if (region != null && !busy) {
                    val revision = generation
                    // A whole-display mirror includes our own panel. Drain stale frames first.
                    if (shown && !single) {
                        capture?.discard()
                        overlay.visible(false)
                        main.postDelayed({
                            if (generation == revision) {
                                runCatching { sample(true) }.onFailure { stopSelf() }
                                overlay.visible(true)
                            }
                        }, 85)
                    } else sample(false)
                }
                main.postDelayed(this, if (region == null || shown && !single) 650 else 210)
            } catch (_: Exception) { stopSelf() }
        }
    }

    private fun sample(fresh: Boolean) {
        val box = region ?: return
        val bitmap = capture?.poll(box, SystemClock.elapsedRealtime(), fresh) ?: return
        val revision = generation
        val script = prefs.getString("Script", "Latin")!!
        busy = true
        worker.execute {
            val result = runCatching { ocr.read(bitmap, script).trim() }
            bitmap.recycle()
            main.post {
                busy = false
                if (revision == generation && capture != null) {
                    if (currentKey() != key) {
                        activate(null)
                        return@post
                    }
                    if (result.isFailure) {
                        activate(null)
                        message("Recognition failed. Check language and tap Aa to retry.")
                    } else {
                        val text = result.getOrThrow()
                        shown = text.isNotEmpty()
                        emptySlides = if (shown) 0 else emptySlides + 1
                        if (emptySlides >= 3 && prefs.getBoolean("Suggest", true)) {
                            Log.d("NovelReader", "Retry detection after three changed empty slides")
                            detect(recovery = true)
                        } else runCatching { overlay.render(box, text) }.onFailure { stopSelf() }
                    }
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (capture == null) return
        val reading = region != null
        if (selecting) overlay.cancelSelection()
        selecting = false
        runCatching {
            resize()
            overlay.reposition()
            key = currentKey()
            activate(if (reading) restore() else null)
            if (reading && region == null) message("Tap Aa to select this orientation")
        }.onFailure { stopSelf() }
    }

    private fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    override fun onDestroy() {
        generation++
        main.removeCallbacksAndMessages(null)
        runCatching { overlay.close() }
        capture?.close()
        capture = null
        worker.execute { ocr.close() }
        worker.shutdown()
        super.onDestroy()
    }
}
