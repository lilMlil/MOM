package dev.novelreader

data class Block(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val height get() = bottom - top
    fun union(other: Block) = Block(minOf(left, other.left), minOf(top, other.top),
        maxOf(right, other.right), maxOf(bottom, other.bottom))

    fun near(other: Block): Boolean {
        val overlap = minOf(right, other.right) - maxOf(left, other.left)
        val gap = maxOf(top, other.top) - minOf(bottom, other.bottom)
        return overlap > 0 && gap <= maxOf(height, other.height).coerceAtMost(2 * minOf(height, other.height))
    }
}

// Connected components use original neighbours, not an expanding bounding box
// that could bridge two unrelated columns.
fun largestCluster(blocks: List<Block>): Block? {
    val remaining = blocks.toMutableList()
    val clusters = mutableListOf<Block>()
    while (remaining.isNotEmpty()) {
        val queue = ArrayDeque<Block>()
        var bounds = remaining.removeAt(0)
        queue.add(bounds)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val iterator = remaining.iterator()
            while (iterator.hasNext()) {
                val next = iterator.next()
                if (current.near(next)) {
                    queue.add(next)
                    bounds = bounds.union(next)
                    iterator.remove()
                }
            }
        }
        clusters.add(bounds)
    }
    return clusters.maxByOrNull { (it.right - it.left).toLong() * it.height }
}

data class Fragment(val box: Block, val text: String)

fun paragraphs(parts: List<Fragment>): String {
    val ordered = parts.sortedWith(compareBy<Fragment> { it.box.top }.thenBy { it.box.left })
    val raw = buildString {
        var previous: Fragment? = null
        for (part in ordered) {
            previous?.let { prior ->
                val gap = part.box.top - prior.box.bottom
                val lineHeight = prior.box.height / prior.text.lines().size
                append(if (gap > lineHeight * .65 || prior.text.trimEnd().lastOrNull() in
                        listOf('.', '!', '?', '。', '！', '？', '…', '”', '»')) "\n\n" else "\n")
            }
            append(part.text.trim())
            previous = part
        }
    }
    return mergeLines(raw)
}

fun mergeLines(raw: String): String = raw.replace("\r\n", "\n").trim()
    .split(Regex("\\n(?:[ \\t]*\\n)+")).joinToString("\n\n") { paragraph ->
        buildString {
            for (line in paragraph.lines().map(String::trim).filter(String::isNotEmpty)) {
                if (isNotEmpty()) {
                    if (last() in "-­‐" && length > 1 && get(length - 2).isLetter() && line.first().isLowerCase())
                        deleteCharAt(lastIndex)
                    else if (line.first() !in ",.!?;:。！？、") append(' ')
                }
                append(line)
            }
        }
    }

data class Line(val bottom: Int, val end: Int)
data class Fit(val size: Float, val height: Int, val pages: List<IntRange>)

// Line bottoms and available heights exclude the panel's outer padding.
fun fitText(preferred: Float, minimum: Float, initial: Int, available: Int,
            chunk: Int = Int.MAX_VALUE, measure: (Float) -> List<Line>): Fit {
    var size = maxOf(preferred, minimum)
    var lines = measure(size)
    while (lines.last().bottom > initial && size > minimum) {
        size = maxOf(minimum, size - 1f)
        lines = measure(size)
    }
    val height = lines.last().bottom.coerceAtLeast(initial).coerceAtMost(available)
    val pages = mutableListOf<IntRange>()
    var first = 0
    var top = 0
    var offset = 0
    for ((i, line) in lines.withIndex()) {
        if (i > first && (line.bottom - top > height || line.end - offset > chunk)) {
            pages.add(first until i)
            first = i
            top = lines[i - 1].bottom
            offset = lines[i - 1].end
        }
    }
    pages.add(first..lines.lastIndex)
    return Fit(size, height, pages)
}
