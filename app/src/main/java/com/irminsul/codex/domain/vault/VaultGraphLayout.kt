package com.irminsul.codex.domain.vault

import kotlin.math.sqrt

data class VaultGraphPosition(val x: Float, val y: Float)

/**
 * Deterministic force-directed placement for the current bounded vault graph.
 * Coordinates are normalized to 0..1 so the same layout scales to any canvas.
 */
object VaultGraphLayout {
    fun positions(graph: VaultGraphIndex, iterations: Int = 140): Map<String, VaultGraphPosition> {
        val nodes = graph.nodes
        if (nodes.isEmpty()) return emptyMap()
        if (nodes.size == 1) return mapOf(nodes.single().documentId to VaultGraphPosition(0.5f, 0.5f))

        val indexById = nodes.mapIndexed { index, file -> file.documentId to index }.toMap()
        val x = FloatArray(nodes.size)
        val y = FloatArray(nodes.size)
        nodes.forEachIndexed { index, file ->
            val seed = file.documentId.hashCode()
            val mixed = seed xor (seed shl 13) xor (seed ushr 17) xor (seed shl 5)
            x[index] = (((seed and 0xffff) / 65535f) - 0.5f) * 1.45f
            y[index] = (((mixed and 0xffff) / 65535f) - 0.5f) * 1.45f
        }

        val links = graph.edges.mapNotNull { edge ->
            val from = indexById[edge.source.documentId]
            val to = edge.target?.documentId?.let(indexById::get)
            if (from == null || to == null || from == to) null else from to to
        }.distinct()

        repeat(iterations.coerceIn(1, 240)) { step ->
            val fx = FloatArray(nodes.size)
            val fy = FloatArray(nodes.size)
            for (i in nodes.indices) {
                for (j in i + 1 until nodes.size) {
                    val dx = x[i] - x[j]
                    val dy = y[i] - y[j]
                    val distanceSquared = (dx * dx + dy * dy).coerceAtLeast(0.0025f)
                    val force = 0.0035f / distanceSquared
                    val pushX = dx * force
                    val pushY = dy * force
                    fx[i] += pushX
                    fy[i] += pushY
                    fx[j] -= pushX
                    fy[j] -= pushY
                }
            }

            links.forEach { (from, to) ->
                val dx = x[to] - x[from]
                val dy = y[to] - y[from]
                val distance = sqrt(dx * dx + dy * dy).coerceAtLeast(0.001f)
                val force = (distance - 0.24f) * 0.075f
                val pullX = dx / distance * force
                val pullY = dy / distance * force
                fx[from] += pullX
                fy[from] += pullY
                fx[to] -= pullX
                fy[to] -= pullY
            }

            val cooling = 0.018f - (0.014f * step / iterations.coerceAtLeast(1))
            for (i in nodes.indices) {
                fx[i] -= x[i] * 0.004f
                fy[i] -= y[i] * 0.004f
                x[i] = (x[i] + fx[i].coerceIn(-0.08f, 0.08f) * cooling / 0.018f).coerceIn(-1.15f, 1.15f)
                y[i] = (y[i] + fy[i].coerceIn(-0.08f, 0.08f) * cooling / 0.018f).coerceIn(-1.15f, 1.15f)
            }
        }

        return nodes.mapIndexed { index, file ->
            file.documentId to VaultGraphPosition(
                (0.5f + (x[index] / 2f) * 0.27f).coerceIn(0.23f, 0.77f),
                (0.5f + (y[index] / 2f) * 0.27f).coerceIn(0.23f, 0.77f)
            )
        }.toMap()
    }
}
