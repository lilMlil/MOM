package dev.novelreader

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

class MainActivity : ComponentActivity() {
    private var revision by mutableIntStateOf(0)
    private var status by mutableStateOf("")

    override fun onResume() {
        super.onResume()
        revision++
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xff88e4cd),
                background = Color(0xff101621), surface = Color(0xff1d283a))) {
                Surface(color = MaterialTheme.colorScheme.background) { ReaderSettings() }
            }
        }
    }

    private fun settings(action: String) {
        runCatching { startActivity(Intent(action, Uri.parse("package:$packageName"))) }
            .recoverCatching { startActivity(Intent(action)) }
            .onFailure { status = "Open Special app access in system settings." }
    }

    @Composable
    private fun ReaderSettings() {
        val version = revision
        val allowed = Settings.canDrawOverlays(this)
        val usage = hasUsage()
        val notifications = rememberLauncherForActivityResult(RequestPermission()) {
            status = if (it) "" else "You can still stop capture here or from system controls."
            revision++
        }
        val consent = rememberLauncherForActivityResult(StartActivityForResult()) {
            if (it.resultCode == Activity.RESULT_OK && it.data != null) {
                runCatching {
                    startForegroundService(Intent(this, ReaderService::class.java)
                        .putExtra("token", it.data).putExtra("single", prefs.getBoolean("Single app", false)))
                    status = "Open your game and tap Aa. Stop capture before restarting."
                }.onFailure { status = "Capture unavailable. Try again with the app open." }
            } else status = "Screen sharing cancelled. Tap Start to try again."
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("NovelReader", style = MaterialTheme.typography.headlineLarge)
            Text("Read dialogue in a floating panel. Tap Aa to find dialogue. Drag to draw, resize with the corners and confirm. Hold the bubble for areas and settings. Tap Next to continue or Ⅱ to pause.")
            Text("Screen capture runs on this device. No screenshots are saved or sent. Stop before opening private content.", color = MaterialTheme.colorScheme.primary)
            if (!allowed) {
                Text("Allow display over other apps for the bubble and reading panel.")
                Button({ settings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION) }) { Text("Allow display over other apps") }
            }
            if (!usage) {
                Text("Optional Usage Access identifies the current app for saved boxes. Without it, one temporary box per orientation is shared across apps.")
                OutlinedButton({ settings(Settings.ACTION_USAGE_ACCESS_SETTINGS) }) { Text("Enable per-app regions") }
            }
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
                Text("Allow a notification with a shortcut to stop capture.")
                OutlinedButton({ notifications.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow notifications") }
            }
            if (Build.VERSION.SDK_INT >= 34) {
                Toggle("Single app", "Share one game only")
                Text("If enabled, choose one full-screen game in the system prompt. Sharing the whole display in this mode can cause repeated text.")
            }
            Text("Whole-screen mode briefly hides the panel to read underneath. Start requests fresh screen capture consent.")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(enabled = allowed, onClick = {
                    val manager = getSystemService(MediaProjectionManager::class.java)
                    runCatching {
                        consent.launch(if (Build.VERSION.SDK_INT >= 34 && !prefs.getBoolean("Single app", false))
                            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                            else manager.createScreenCaptureIntent())
                    }.onFailure { status = "Screen capture unavailable on this device." }
                }) { Text("Start") }
                OutlinedButton({
                    stopService(Intent(this@MainActivity, ReaderService::class.java))
                    status = "Capture stopped."
                }) { Text("Stop") }
            }
            if (status.isNotEmpty()) Text(status)
            HorizontalDivider()
            Text("Recognition", style = MaterialTheme.typography.titleLarge)
            Choice("Script", scripts)
            Text("Cyrillic uses a Russian model. Language and style changes apply to the next reading.")
            Toggle("Suggest", "Auto-detect dialogue area", true)
            Toggle("Chunks", "Short pages · tap Next to continue")
            Text("Reading style", style = MaterialTheme.typography.titleLarge)
            val previewStyle = remember(version) { { view: TextView ->
                view.style()
                view.alpha = prefs.getFloat("Opacity", 1f).coerceAtMost(alphaLimit)
            } }
            AndroidView(factory = { TextView(it).apply {
                text = "The last train had gone.\n“Shall we walk home under the stars?”"
            } }, modifier = Modifier.fillMaxWidth(), update = previewStyle)
            Choice("Paper", papers.keys.toList(), "Blue")
            Text("Touch-through opacity limit is ${(alphaLimit * 100).toInt()}% on this device.")
            Range("Opacity", .35f..alphaLimit, alphaLimit)
            Choice("Ink", inks.keys.toList(), "Cream")
            Choice("Font", fonts.keys.toList())
            Range("Size", 12f..42f, 21f, "Text size (sp)")
            Range("Minimum", 10f..26f, 12f, "Minimum readable size (sp)")
            Range("Leading", 1f..1.8f, 1.18f, "Line spacing")
            Range("Tracking", 0f..0.18f, .02f, "Letter spacing (em)")
            HorizontalDivider()
            Text("Saved regions", style = MaterialTheme.typography.titleLarge)
            val keys = prefs.all.keys.filter { it.startsWith("box/") }.sorted()
            if (keys.isEmpty()) Text("No saved regions yet.")
            keys.forEach { key ->
                val fields = key.split("/")
                Text("${fields[1]} · ${fields[2]} · Area ${fields.getOrNull(3) ?: "1"}")
                OutlinedButton({
                    prefs.edit().remove(key).apply()
                    revision++
                }) { Text("Delete area") }
            }
        }
    }

    @Composable
    private fun Choice(name: String, items: List<String>, default: String = items.first()) {
        val selected = remember(revision) { prefs.getString(name, default) }
        Text(name)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items.forEach { item ->
                FilterChip(selected == item, {
                    prefs.edit().putString(name, item).apply()
                    revision++
                }, { Text(item) })
            }
        }
    }

    @Composable
    private fun Range(name: String, range: ClosedFloatingPointRange<Float>, default: Float, label: String = name) {
        val value = remember(revision) { prefs.getFloat(name, default) }
        Text("$label   ${"%.2f".format(value)}")
        Slider(value, { prefs.edit().putFloat(name, it).apply(); revision++ }, valueRange = range)
    }

    @Composable
    private fun Toggle(name: String, label: String, default: Boolean = false) {
        val checked = remember(revision) { prefs.getBoolean(name, default) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, Modifier.weight(1f).padding(top = 12.dp))
            Switch(checked, { prefs.edit().putBoolean(name, it).apply(); revision++ })
        }
    }
}
