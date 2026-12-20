package dev.novelreader

// Supply monotonic timestamps. A deadline prevents animated backgrounds starving OCR.
class ChangeGate {
    private var candidate: Long? = null
    private var delivered: Long? = null
    private var since = 0L
    private var pending: Long? = null

    fun ready(hash: Long, now: Long): Boolean {
        if (hash != candidate) {
            candidate = hash
            since = now
        }
        if (delivered == hash) {
            pending = null
            return false
        }
        val start = pending ?: now.also { pending = it }
        if (now - since < 350 && now - start < 1800) return false
        delivered = hash
        pending = null
        return true
    }
}

inline fun sampleHash(width: Int, height: Int, pixel: (Int, Int) -> Int): Long {
    var hash = 17L
    for (y in 0 until height step maxOf(1, height / 56))
        for (x in 0 until width step maxOf(1, width / 240))
            hash = hash * 31 + (pixel(x, y) and 0xf0f0f0)
    return hash
}
