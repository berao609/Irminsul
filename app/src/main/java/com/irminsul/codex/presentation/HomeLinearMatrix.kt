package com.irminsul.codex.presentation

import android.graphics.Paint as AndroidPaint
import android.graphics.Typeface
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultGraphIndex
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

private data class LinearMatrixLayout(
    val columns: List<List<VaultFile>>,
    val edges: List<Pair<String, String>>
)

private fun buildLinearMatrixLayout(graph: VaultGraphIndex): LinearMatrixLayout {
    val nodes = graph.nodes
    val ids = nodes.mapTo(hashSetOf()) { it.documentId }
    val edges = graph.edges.mapNotNull { edge ->
        val target = edge.target?.documentId ?: return@mapNotNull null
        if (edge.source.documentId in ids && target in ids) edge.source.documentId to target else null
    }.distinct()
    val outgoing = edges.groupBy({ it.first }, { it.second })
    val incomingCounts = nodes.associate { node ->
        node.documentId to edges.count { it.second == node.documentId }
    }
    val nodeById = nodes.associateBy { it.documentId }
    val assigned = linkedMapOf<String, Int>()
    var nextLayer = 0

    fun traverse(seedIds: List<String>, startLayer: Int) {
        val queue = ArrayDeque<Pair<String, Int>>()
        seedIds.forEach { queue.addLast(it to startLayer) }
        while (queue.isNotEmpty()) {
            val (id, layer) = queue.removeFirst()
            if (id in assigned) continue
            assigned[id] = layer
            nextLayer = maxOf(nextLayer, layer)
            outgoing[id].orEmpty().forEach { target ->
                if (target !in assigned) queue.addLast(target to layer + 1)
            }
        }
    }

    val roots = nodes.filter { incomingCounts[it.documentId] == 0 }.map { it.documentId }
    traverse(roots.ifEmpty { nodes.take(1).map { it.documentId } }, 0)
    nodes.forEach { node ->
        if (node.documentId !in assigned) {
            traverse(listOf(node.documentId), nextLayer + 1)
        }
    }

    val columns = assigned.entries
        .groupBy({ it.value }, { nodeById[it.key]!! })
        .toSortedMap()
        .values
        .map { column -> column.sortedBy { it.displayName.lowercase() } }
    return LinearMatrixLayout(columns = columns, edges = edges)
}

@Composable
internal fun HomeLinearMatrix(
    graph: VaultGraphIndex,
    onOpenNode: (VaultFile) -> Unit
) {
    val layout = remember(graph) { buildLinearMatrixLayout(graph) }
    val horizontal = rememberScrollState()
    val vertical = rememberScrollState()
    val progress by rememberInfiniteTransition(label = "linear-matrix-flow").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "forward-backpropagation-cycle"
    )
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val outline = MaterialTheme.colorScheme.outline
    val maxRows = layout.columns.maxOfOrNull { it.size } ?: 1
    val contentWidth = (layout.columns.size * 164 + 56).coerceAtLeast(220)
    val contentHeight = (maxRows * 68 + 104).coerceAtLeast(320)

    Text(
        "Notes flow through connected stages. The animation runs forward, then reverses as a backpropagation-style visual.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Box(
        Modifier.height(360.dp).verticalScroll(vertical).horizontalScroll(horizontal)
    ) {
        Canvas(
            Modifier.width(contentWidth.dp).height(contentHeight.dp).pointerInput(layout) {
                androidx.compose.foundation.gestures.detectTapGestures { tap ->
                    val hit = matrixNodePositions(layout, size.width.toFloat(), size.height.toFloat())
                        .entries.minByOrNull { (_, point) -> (point - tap).getDistance() }
                    if (hit != null && (hit.value - tap).getDistance() <= 30.dp.toPx()) {
                        graph.nodes.firstOrNull { it.documentId == hit.key }?.let(onOpenNode)
                    }
                }
            }
        )
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val down = event.changes.firstOrNull { it.pressed } ?: continue
                    val start = down.position
                    var released = false
                    while (!released) {
                        val next = awaitPointerEvent()
                        val change = next.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            released = true
                            val hit = matrixNodePositions(layout, size.width.toFloat(), size.height.toFloat())
                                .entries.minByOrNull { (_, point) -> (point - start).getDistance() }
                            if (hit != null && (hit.value - start).getDistance() <= 30.dp.toPx()) {
                                graph.nodes.firstOrNull { it.documentId == hit.key }?.let(onOpenNode)
                            }
                        }
                    }
                }
            }
        }) {
            if (layout.columns.isEmpty()) return@Canvas
            val positions = matrixNodePositions(layout, size.width, size.height)
            val labelPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                color = onSurface.toArgb()
                textSize = 11.dp.toPx()
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
            val headerPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                color = secondary.toArgb()
                textSize = 9.dp.toPx()
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                letterSpacing = 1.1f
            }
            val forwardPass = progress < 0.5f
            val passProgress = if (forwardPass) progress * 2f else (progress - 0.5f) * 2f
            val edgeCount = layout.edges.size.coerceAtLeast(1)

            // Real directed Markdown links remain visible as subdued structural connections.
            layout.edges.forEach { (source, target) ->
                val from = positions[source] ?: return@forEach
                val to = positions[target] ?: return@forEach
                drawLine(
                    color = outline.copy(alpha = 0.23f),
                    start = from,
                    end = to,
                    strokeWidth = 0.8.dp.toPx()
                )
            }

            // Sequential packet flow: source -> target, then target -> source.
            // The reverse pass is an animation metaphor, not a reverse Markdown link.
            layout.edges.forEachIndexed { index, (source, target) ->
                val sourcePoint = positions[source] ?: return@forEachIndexed
                val targetPoint = positions[target] ?: return@forEachIndexed
                val stagger = index.toFloat() / edgeCount
                val packetProgress = passProgress * 1.45f - stagger * 0.45f
                if (packetProgress in 0f..1f) {
                    val start = if (forwardPass) sourcePoint else targetPoint
                    val end = if (forwardPass) targetPoint else sourcePoint
                    val packet = Offset(
                        start.x + (end.x - start.x) * packetProgress,
                        start.y + (end.y - start.y) * packetProgress
                    )
                    val trailProgress = (packetProgress - 0.22f).coerceAtLeast(0f)
                    val trail = Offset(
                        start.x + (end.x - start.x) * trailProgress,
                        start.y + (end.y - start.y) * trailProgress
                    )
                    drawLine(
                        color = primary.copy(alpha = 0.78f),
                        start = trail,
                        end = packet,
                        strokeWidth = 1.8.dp.toPx()
                    )
                    drawCircle(
                        color = primary.copy(alpha = 0.96f),
                        radius = 3.2.dp.toPx(),
                        center = packet
                    )
                }
            }

            layout.columns.forEachIndexed { columnIndex, column ->
                val header = when {
                    layout.columns.size == 1 -> "NOTES"
                    columnIndex == 0 -> "INPUT"
                    columnIndex == layout.columns.lastIndex -> "OUTPUT"
                    else -> "LAYER ${columnIndex}"
                }
                val headerX = 28.dp.toPx() + columnIndex * (148.dp.toPx())
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawText(header, headerX, 22.dp.toPx(), headerPaint)
                }
                column.forEach { file ->
                    val point = positions[file.documentId] ?: return@forEach
                    drawCircle(
                        color = Color(0xFF10251C),
                        radius = 12.dp.toPx(),
                        center = point
                    )
                    drawCircle(
                        color = primary,
                        radius = 5.dp.toPx(),
                        center = point
                    )
                    drawCircle(
                        color = primary.copy(alpha = 0.58f),
                        radius = 12.dp.toPx(),
                        center = point,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 0.8.dp.toPx())
                    )
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawText(
                            file.displayName.removeSuffix(".md").take(18),
                            point.x + 19.dp.toPx(),
                            point.y + 4.dp.toPx(),
                            labelPaint
                        )
                    }
                }
            }

            val phaseLabel = if (forwardPass) "FORWARD PASS" else "BACKPROPAGATION"
            val phasePaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                color = primary.toArgb()
                textSize = 9.dp.toPx()
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                letterSpacing = 1.2f
            }
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawText(
                    phaseLabel,
                    28.dp.toPx(),
                    size.height - 16.dp.toPx(),
                    phasePaint
                )
            }
        }
    }
}

private fun matrixNodePositions(
    layout: LinearMatrixLayout,
    width: Float,
    height: Float
): Map<String, Offset> {
    val columnWidth = 148.dp.value
    val top = 56.dp.value
    val rowGap = 68.dp.value
    val densityScale = width / ((layout.columns.size * 164 + 56).coerceAtLeast(220))
    val xStep = columnWidth * densityScale
    val topPx = top * densityScale
    val rowGapPx = rowGap * densityScale
    val centerY = height / 2f
    return buildMap {
        layout.columns.forEachIndexed { columnIndex, column ->
            val totalHeight = (column.size - 1).coerceAtLeast(0) * rowGapPx
            column.forEachIndexed { rowIndex, file ->
                put(
                    file.documentId,
                    Offset(
                        28.dp.toPxSafe(densityScale) + columnIndex * xStep,
                        centerY - totalHeight / 2f + rowIndex * rowGapPx
                    )
                )
            }
        }
    }
}

private fun androidx.compose.ui.unit.Dp.toPxSafe(scale: Float): Float = value * scale
