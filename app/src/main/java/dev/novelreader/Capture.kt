package dev.novelreader

import android.graphics.*
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Capture(private val projection: MediaProjection) {
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var gate = ChangeGate()

    // Android 14 only permits one virtual display per consent token.
    fun resize(w: Int, h: Int, dpi: Int) {
        val next = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
        val current = display
        if (current == null) {
            display = projection.createVirtualDisplay("Dialogue", w, h, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, next.surface, null, null)
        } else {
            current.resize(w, h, dpi)
            current.surface = next.surface
        }
        held?.close()
        held = null
        reader?.close()
        reader = next
        reset()
    }

    fun reset() {
        gate = ChangeGate()
    }

    // Retain one frame for games that only redraw on a tap. Three slots allow
    // acquireLatestImage to drop stale buffers while this one is held.
    private var held: Image? = null
    fun discard() {
        held?.close()
        held = null
        reader?.acquireLatestImage()?.close()
    }

    private fun latest(fresh: Boolean): Image? {
        val frame = reader?.acquireLatestImage() ?: return if (fresh) null else held
        held?.close()
        held = frame
        return frame
    }

    fun snapshot(area: Rect): Bitmap? = latest(false)?.let { crop(it, area) }

    fun poll(area: Rect, now: Long, requireFresh: Boolean): Bitmap? {
        val frame = latest(requireFresh) ?: return null
        val plane = frame.planes[0]
        val bytes = plane.buffer.duplicate().order(ByteOrder.nativeOrder())
        val start = plane.rowStride * area.top + 4 * area.left
        val hash = sampleHash(area.width(), area.height()) { x, y ->
            bytes.getInt(start + y * plane.rowStride + x * 4)
        }
        // Allocate and copy only once the sampled image has settled.
        return if (gate.ready(hash, now)) crop(frame, area) else null
    }

    private fun crop(frame: Image, area: Rect): Bitmap {
        val plane = frame.planes[0]
        val bytes = plane.buffer.duplicate()
        val packed = ByteBuffer.allocate(area.width() * area.height() * 4)
        for (y in area.top until area.bottom) {
            val offset = y * plane.rowStride + area.left * 4
            bytes.clear()
            bytes.position(offset)
            bytes.limit(offset + area.width() * 4)
            packed.put(bytes)
        }
        packed.flip()
        return Bitmap.createBitmap(area.width(), area.height(), Bitmap.Config.ARGB_8888)
            .apply { copyPixelsFromBuffer(packed) }
    }

    fun close() {
        display?.release()
        held?.close()
        reader?.close()
        projection.stop()
    }
}
