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
import java.util.concurrent.Executors

class ReaderService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val foreground by lazy { Foreground(this) }
    private val overlay by lazy { Overlay(this, ::toggle) }
    private val ocr by lazy { Ocr(this) }
    private var capture: Capture? = null
    private var region: Rect? = null
    private var key = ""
    private var generation = 0
    private var busy = false
    private var selecting = false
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

    private fun restore(): Rect? {
        val raw = temporary[key] ?: prefs.getString(key, null) ?: return null
        val values = raw.split(",").map { it.toFloat() }
        val screen = overlay.bounds()
        fun x(i: Int) = (values[i] * screen.width()).toInt()
        fun y(i: Int) = (values[i] * screen.height()).toInt()
        return Rect(x(0), y(1), x(2), y(3))
    }

    private fun activate(box: Rect?) {
        generation++
        shown = false
        region = box
        capture?.reset()
        overlay.clear(box != null)
    }

    private fun toggle() {
        if (selecting) return
        if (overlay.next()) return
        if (region != null) return activate(null)
        key = currentKey()
        restore()?.let { return activate(it) }
        selecting = true
        val script = prefs.getString("Script", "Latin")!!
        if (!busy && prefs.getBoolean("Suggest", false) && script != "Cyrillic") {
            val bottom = overlay.bounds().apply { top = height() / 2 }
            val image = capture?.snapshot(bottom)
            if (image != null) {
                val revision = generation
                busy = true
                worker.execute {
                    val guess = runCatching { ocr.suggest(image, script) }.getOrNull()
                    image.recycle()
                    main.post {
                        busy = false
                        if (revision == generation) {
                            if (key == currentKey()) pick(guess?.apply { offset(0, bottom.top) })
                            else selecting = false
                        }
                    }
                }
                return
            }
        }
        pick(null)
    }

    private fun pick(suggestion: Rect?) {
        overlay.select(suggestion) { box ->
            selecting = false
            if (box != null) {
                val screen = overlay.bounds()
                val w = screen.width().toFloat()
                val h = screen.height().toFloat()
                val value = listOf(box.left/w, box.top/h, box.right/w, box.bottom/h).joinToString(",")
                if (key.startsWith("box/temporary/")) temporary[key] = value
                else prefs.edit().putString(key, value).apply()
                if (!single) capture?.discard()
                activate(box)
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            try {
                check(Settings.canDrawOverlays(this@ReaderService))
                if (region != null && currentKey() != key) activate(null)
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
                        runCatching { overlay.render(box, text) }.onFailure { stopSelf() }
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
