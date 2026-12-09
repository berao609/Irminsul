package com.irminsul.codex.domain.vault

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A bounded, continuously running force simulation for the visible vault graph.
 * Nodes begin in a seeded circular cloud. Positions are transient and never
 * written to the user's Markdown vault.
 */
class VaultGraphSimulation(graph: VaultGraphIndex) {
    private val nodes = graph.nodes
    private val x = FloatArray(nodes.size)
    private val y = FloatArray(nodes.size)
    private val velocityX = FloatArray(nodes.size)
    private val velocityY = FloatArray(nodes.size)
    private val phase = FloatArray(nodes.size)
    private val links: List<Pair<Int, Int>>
    private var elapsedSeconds = 0f

    init {
        val indexById = nodes.mapIndexed { index, file -> file.documentId to index }.toMap()
        nodes.forEachIndexed { index, file ->
            if (nodes.size == 1) {
                x[index] = 0.5f
                y[index] = 0.5f
                phase[index] = 0f
            } else {
                val seed = file.documentId.hashCode() xor (index * 0x9E3779B9.toInt())
                val angle = ((seed and 0xffff) / 65535f) * (2f * PI)
                val radial = sqrt(((seed ushr 16 and 0xffff) / 65535f)) * INITIAL_RADIUS
                x[index] = 0.5f + cos(angle) * radial
                y[index] = 0.5f + sin(angle) * radial
                phase[index] = angle
            }
        }
        links = graph.edges.mapNotNull { edge ->
            val from = indexById[edge.source.documentId]
            val to = edge.target?.documentId?.let(indexById::get)
            if (from == null || to == null || from == to) null else from to to
        }.distinct()
    }

    fun positions(): Map<String, VaultGraphPosition> =
        nodes.mapIndexed { index, file ->
            file.documentId to VaultGraphPosition(x[index], y[index])
        }.toMap()

    /** Advance the physics by one rendered frame. Call from a background dispatcher. */
    fun step(deltaSeconds: Float): Map<String, VaultGraphPosition> {
        if (nodes.isEmpty()) return emptyMap()
        val frameScale = deltaSeconds.coerceIn(1f / 120f, 1f / 30f) * 60f
        elapsedSeconds += frameScale / 60f
        val forceX = FloatArray(nodes.size)
        val forceY = FloatArray(nodes.size)

        // Repulsion gives every note room to move and prevents node overlap.
        for (i in nodes.indices) {
            for (j in i + 1 until nodes.size) {
                val dx = x[i] - x[j]
                val dy = y[i] - y[j]
                val distanceSquared = (dx * dx + dy * dy).coerceAtLeast(0.0016f)
                val force = 0.000012f / distanceSquared
                val pushX = dx * force
                val pushY = dy * force
                forceX[i] += pushX
                forceY[i] += pushY
                forceX[j] -= pushX
                forceY[j] -= pushY
            }
        }

        // Markdown links act as soft springs, forming loose organic clusters.
        links.forEach { (from, to) ->
            val dx = x[to] - x[from]
            val dy = y[to] - y[from]
            val distance = sqrt(dx * dx + dy * dy).coerceAtLeast(0.001f)
            val force = (distance - 0.12f) * 0.0018f
            val pullX = dx / distance * force
            val pullY = dy / distance * force
            forceX[from] += pullX
            forceY[from] += pullY
            forceX[to] -= pullX
            forceY[to] -= pullY
        }

        for (i in nodes.indices) {
            forceX[i] += (0.5f - x[i]) * 0.00004f
            forceY[i] += (0.5f - y[i]) * 0.00004f
            forceX[i] += sin(elapsedSeconds * 0.58f + phase[i]) * 0.000018f
            forceY[i] += sin(elapsedSeconds * 0.47f + phase[i] * 1.37f) * 0.000018f

            velocityX[i] = ((velocityX[i] + forceX[i] * frameScale) * 0.94f).coerceIn(-0.003f, 0.003f)
            velocityY[i] = ((velocityY[i] + forceY[i] * frameScale) * 0.94f).coerceIn(-0.003f, 0.003f)
            x[i] += velocityX[i] * frameScale * 0.35f
            y[i] += velocityY[i] * frameScale * 0.35f

            // A circular boundary keeps the network centered instead of filling
            // the rectangular canvas. Remove outward velocity at the boundary.
            val offsetX = x[i] - 0.5f
            val offsetY = y[i] - 0.5f
            val distance = sqrt(offsetX * offsetX + offsetY * offsetY)
            if (distance > MAX_RADIUS) {
                val normalX = offsetX / distance
                val normalY = offsetY / distance
                x[i] = 0.5f + normalX * MAX_RADIUS
                y[i] = 0.5f + normalY * MAX_RADIUS
                val outwardVelocity = velocityX[i] * normalX + velocityY[i] * normalY
                if (outwardVelocity > 0f) {
                    velocityX[i] -= outwardVelocity * normalX
                    velocityY[i] -= outwardVelocity * normalY
                }
            }
        }
        return positions()
    }

    private companion object {
        const val PI = 3.1415927f
        const val INITIAL_RADIUS = 0.22f
        const val MAX_RADIUS = 0.30f
    }
}
