package dev.solarwallpaper.util

/**
 * Natürliche Sortierung für Dateinamen, sodass z. B. "mojave_2.jpg" vor "mojave_10.jpg" erscheint.
 */
object NaturalOrderComparator : Comparator<String> {

    private val chunkRegex = Regex("(\\d+|\\D+)")

    override fun compare(a: String, b: String): Int {
        val chunksA = chunkRegex.findAll(a.lowercase()).map { it.value }.toList()
        val chunksB = chunkRegex.findAll(b.lowercase()).map { it.value }.toList()

        val limit = minOf(chunksA.size, chunksB.size)
        for (i in 0 until limit) {
            val partA = chunksA[i]
            val partB = chunksB[i]
            if (partA == partB) continue

            val numA = partA.toBigIntegerOrNull()
            val numB = partB.toBigIntegerOrNull()
            val cmp = if (numA != null && numB != null) {
                val numericCmp = numA.compareTo(numB)
                if (numericCmp != 0) numericCmp else partA.length.compareTo(partB.length)
            } else {
                partA.compareTo(partB)
            }
            if (cmp != 0) return cmp
        }
        return chunksA.size.compareTo(chunksB.size)
    }
}
