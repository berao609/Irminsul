package com.irminsul.codex.domain.vault

import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A lightweight, continuously running force simulation for the visible vault graph.
 *
 * Coordinates are normalized to 0..1. The graph is a derived, read-only view;
 * simulation state is transient and is never written to the vault.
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
        val initial = VaultGraphLayout.positions(graph)
        val indexById = nodes.mapIndexed { index, file -> file.documentId to index }.toMap()
        nodes.forEachIndexed { index, file ->
            val point = initial[file.documentId] ?: VaultGraphPosition(0.5f, 0.5f)
            x[index] = point.x
            y[index] = point.y
            phase[index] = ((file.documentId.hashCode() and 0xffff) / 65535f) * (2f * PI)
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

    /** Advance the physics by one rendered frame. */
    fun step(deltaSeconds: Float): Map<String, VaultGraphPosition> {
        if (nodes.isEmpty()) return emptyMap()
        val frameScale = deltaSeconds.coerceIn(1f / 120f, 1f / 30f) * 60f
        elapsedSeconds += frameScale / 60f
        val forceX = FloatArray(nodes.size)
        val forceY = FloatArray(nodes.size)

        // Coulomb-style repulsion prevents nodes from collapsing into one point.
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

        // Links behave like soft springs: related notes form loose clusters.
        links.forEach { (from, to) ->
            val dx = x[to] - x[from]
            val dy = y[to] - y[from]
            val distance = sqrt(dx * dx + dy * dy).coerceAtLeast(0.001f)
            val force = (distance - 0.20f) * 0.0018f
            val pullX = dx / distance * force
            val pullY = dy / distance * force
            forceX[from] += pullX
            forceY[from] += pullY
            forceX[to] -= pullX
            forceY[to] -= pullY
        }

        for (i in nodes.indices) {
            // A weak center force keeps the network in view without making a ring.
            forceX[i] += (0.5f - x[i]) * 0.000025f
            forceY[i] += (0.5f - y[i]) * 0.000025f

            // Independent low-frequency drift keeps the graph gently alive after settling.
            forceX[i] += sin(elapsedSeconds * 0.58f + phase[i]) * 0.000018f
            forceY[i] += sin(elapsedSeconds * 0.47f + phase[i] * 1.37f) * 0.000018f

            velocityX[i] = ((velocityX[i] + forceX[i] * frameScale) * 0.94f).coerceIn(-0.003f, 0.003f)
            velocityY[i] = ((velocityY[i] + forceY[i] * frameScale) * 0.94f).coerceIn(-0.003f, 0.003f)
            x[i] += velocityX[i] * frameScale * 0.35f
            y[i] += velocityY[i] * frameScale * 0.35f

            if (x[i] < 0.035f || x[i] > 0.965f) {
                x[i] = x[i].coerceIn(0.035f, 0.965f)
                velocityX[i] *= -0.35f
            }
            if (y[i] < 0.035f || y[i] > 0.965f) {
                y[i] = y[i].coerceIn(0.035f, 0.965f)
                velocityY[i] *= -0.35f
            }
        }
        return positions()
    }

    private companion object {
        const val PI = 3.1415927f
    }
}
