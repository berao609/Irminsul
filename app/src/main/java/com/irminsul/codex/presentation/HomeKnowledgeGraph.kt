package com.irminsul.codex.presentation

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import android.graphics.Paint as AndroidPaint
import android.graphics.Typeface
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.irminsul.codex.domain.vault.VaultGraphIndex
import com.irminsul.codex.domain.vault.VaultAdjacencyMatrix
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.presentation.viewmodel.VaultViewModel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private enum class HomeGraphMode { GRAPH, MATRIX }

@Composable
internal fun HomeKnowledgeGraph(viewModel: VaultViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var mode by remember { mutableStateOf(HomeGraphMode.GRAPH) }

    LaunchedEffect(state.vault?.isAvailable, state.files, state.graph, state.isBuildingGraph, state.isLoading) {
        if (state.vault?.isAvailable == true && state.files.isNotEmpty() &&
            state.graph == null && !state.isBuildingGraph && !state.isLoading
        ) {
            viewModel.buildGraph()
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(IrminsulSpacing.md),
            verticalArrangement = Arrangement.spacedBy(IrminsulSpacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Knowledge graph", style = MaterialTheme.typography.titleLarge)
                    Text(
                        state.vault?.displayName ?: "Connect a vault in Library",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row {
                    TextButton(onClick = { mode = HomeGraphMode.GRAPH }) { Text("Graph") }
                    TextButton(onClick = { mode = HomeGraphMode.MATRIX }) { Text("Matrix") }
                }
            }

            when {
                state.vault?.isAvailable != true -> Text(
                    "Connect a Markdown folder in Library to build its graph.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                state.isLoading || state.isBuildingGraph -> Text(
                    if (state.isLoading) "Reading vault…" else "Building note relationships…",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                state.graphError != null -> Text(
                    state.graphError!!,
                    color = MaterialTheme.colorScheme.error
                )
                state.graph == null -> TextButton(onClick = viewModel::buildGraph) { Text("Build graph") }
                state.graph!!.nodes.isEmpty() -> Text(
                    "No Markdown note relationships were found in the current scan.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                else -> {
                    val graph = state.graph!!
                    if (mode == HomeGraphMode.GRAPH) {
                        HomeGraphCanvas(
                            graph = graph,
                            onOpenNode = viewModel::openNote,
                            modifier = Modifier.fillMaxWidth().height(300.dp)
                        )
                    } else {
                        HomeAdjacencyMatrix(graph = graph, onOpenNode = viewModel::openNote)
                    }
                    Text(
                        "${graph.nodes.size} notes · ${graph.edges.count { it.target != null }} resolved links · " +
                            "${graph.unresolvedLinkCount} unresolved or ambiguous",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private data class RotatingGraphPoint(val position: Offset, val depth: Float)

/**
 * Places every note on one orbital path around the stationary core.
 * The graph rotates as one system; individual satellites keep their relative spacing.
 */
private fun rotatingGraphPoints(
    graph: VaultGraphIndex,
    width: Float,
    height: Float,
    rotation: Float
): Map<String, RotatingGraphPoint> {
    val center = Offset(width / 2f, height / 2f)
    val orbitRadius = minOf(width, height) * 0.42f
    val count = graph.nodes.size.coerceAtLeast(1)
    return graph.nodes.mapIndexed { index, file ->
        val angle = (2f * PI.toFloat() * index / count) + rotation
        val depth = ((sin(angle) + 1f) * 0.5f).coerceIn(0f, 1f)
        val perspective = 0.88f + depth * 0.16f
        val x = cos(angle) * orbitRadius * perspective
        val y = sin(angle) * orbitRadius * 0.58f * perspective
        file.documentId to RotatingGraphPoint(Offset(center.x + x, center.y + y), depth)
    }.toMap()
}

@Composable
private fun HomeGraphCanvas(
    graph: VaultGraphIndex,
    onOpenNode: (VaultFile) -> Unit,
    modifier: Modifier = Modifier
) {
    var zoom by remember(graph) { mutableStateOf(1f) }
    var pan by remember(graph) { mutableStateOf(Offset.Zero) }
    val dotColor = Color(0xFF35E58A)
    val edgeColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val dataPulse by rememberInfiniteTransition(label = "orbital-data-pulse").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "data-packet-progress"
    )
    val rotation by rememberInfiniteTransition(label = "whole-graph-rotation").animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 42_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "graph-rotation"
    )

    val currentZoom by rememberUpdatedState(zoom)
    val currentPan by rememberUpdatedState(pan)
    val currentRotation by rememberUpdatedState(rotation)

    Canvas(
        modifier = modifier
            .pointerInput(graph) {
                detectTapGestures { tap ->
                    if (graph.nodes.isNotEmpty()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val graphPoint = Offset(
                            (tap.x - center.x) / currentZoom + center.x - currentPan.x,
                            (tap.y - center.y) / currentZoom + center.y - currentPan.y
                        )
                        val projected = rotatingGraphPoints(graph, size.width.toFloat(), size.height.toFloat(), currentRotation)
                        val selected = graph.nodes.mapNotNull { file ->
                            val point = projected[file.documentId] ?: return@mapNotNull null
                            val distance = (point.position - graphPoint).getDistance()
                            if (distance <= 18.dp.toPx() / currentZoom) file to distance else null
                        }.minByOrNull { it.second }
                        selected?.first?.let(onOpenNode)
                    }
                }
            }
            .pointerInput(graph) {
                detectTransformGestures { _, delta, scaleChange, _ ->
                    zoom = (currentZoom * scaleChange).coerceIn(0.55f, 3.5f)
                    pan = currentPan + delta / currentZoom
                }
            }
    ) {
        if (graph.nodes.isEmpty()) return@Canvas
        val projected = rotatingGraphPoints(graph, size.width, size.height, rotation)
        val center = Offset(size.width / 2f, size.height / 2f)
        scale(zoom, pivot = center) {
            translate(pan.x, pan.y) {
                // One shared translucent core gives the network a physical centre.
                // Nodes and links sit around its surface and share the same global rotation.
                val orbitRadius = minOf(size.width, size.height) * 0.42f
                val sphereRadius = minOf(size.width, size.height) * 0.18f
                drawOval(
                    color = Color(0xFF7DE0B2).copy(alpha = 0.075f),
                    topLeft = Offset(center.x - orbitRadius, center.y - orbitRadius * 0.58f),
                    size = androidx.compose.ui.geometry.Size(orbitRadius * 2f, orbitRadius * 1.16f),
                    style = Stroke(width = 0.7.dp.toPx())
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFB7F3D2).copy(alpha = 0.34f),
                            Color(0xFF4B9F83).copy(alpha = 0.24f),
                            Color(0xFF173F36).copy(alpha = 0.18f),
                            Color.Transparent
                        ),
                        center = Offset(
                            center.x - sphereRadius * 0.28f,
                            center.y - sphereRadius * 0.32f
                        ),
                        radius = sphereRadius * 1.45f
                    ),
                    radius = sphereRadius,
                    center = center
                )
                drawCircle(
                    color = Color(0xFFB7F3D2).copy(alpha = 0.30f),
                    radius = sphereRadius,
                    center = center,
                    style = Stroke(width = 0.65.dp.toPx())
                )

                // Every real note link rotates with the same shared 3D graph transform.
                graph.edges.forEach { edge ->
                    val from = projected[edge.source.documentId]
                    val to = edge.target?.documentId?.let(projected::get)
                    if (from != null && to != null) {
                        val depth = (from.depth + to.depth) * 0.5f
                        drawLine(
                            color = edgeColor.copy(alpha = 0.12f + depth * 0.24f),
                            start = from.position,
                            end = to.position,
                            strokeWidth = 0.65.dp.toPx()
                        )
                        // A moving packet makes the real Markdown relationship read as data transfer.
                        val edgeSeed = (edge.source.documentId + "->" + edge.target?.documentId.orEmpty()).hashCode()
                        val phase = ((edgeSeed and 0x7fffffff) % 10_000) / 10_000f
                        val progress = (dataPulse + phase) % 1f
                        val packet = Offset(
                            from.position.x + (to.position.x - from.position.x) * progress,
                            from.position.y + (to.position.y - from.position.y) * progress
                        )
                        val trailProgress = (progress - 0.075f).coerceAtLeast(0f)
                        val trail = Offset(
                            from.position.x + (to.position.x - from.position.x) * trailProgress,
                            from.position.y + (to.position.y - from.position.y) * trailProgress
                        )
                        drawLine(
                            color = Color(0xFF7DE0B2).copy(alpha = 0.62f + depth * 0.28f),
                            start = trail,
                            end = packet,
                            strokeWidth = 1.45.dp.toPx()
                        )
                        drawCircle(
                            color = Color(0xFF7DE0B2).copy(alpha = 0.18f),
                            radius = 4.2.dp.toPx(),
                            center = packet
                        )
                        drawCircle(
                            color = Color(0xFFE2FFF0).copy(alpha = 0.92f),
                            radius = 1.55.dp.toPx(),
                            center = packet
                        )
                    }
                }

                val labelPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    color = labelColor
                    textSize = 9.dp.toPx()
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                }

                val labelStride = ((graph.nodes.size + 17) / 18).coerceAtLeast(1)
                graph.nodes.forEachIndexed { index, file ->
                    val projectedNode = projected[file.documentId] ?: return@forEachIndexed
                    val point = projectedNode.position
                    val depth = projectedNode.depth
                    val dotRadius = (2.0f + depth * 0.8f).dp.toPx()

                    // A note is one small point in the shared rotating graph, never an orb.
                    drawCircle(
                        color = dotColor.copy(alpha = 0.10f + depth * 0.16f),
                        radius = dotRadius * 2.8f,
                        center = point
                    )
                    drawCircle(
                        color = if (depth > 0.48f) Color(0xFFE2FFF0) else dotColor.copy(alpha = 0.78f),
                        radius = dotRadius,
                        center = point
                    )
                    if (index % labelStride == 0) {
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawText(
                                file.displayName.removeSuffix(".md").take(18),
                                point.x + 5.dp.toPx(),
                                point.y + 3.dp.toPx(),
                                labelPaint.apply { alpha = (80 + depth * 175).toInt() }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeAdjacencyMatrix(
    graph: VaultGraphIndex,
    onOpenNode: (VaultFile) -> Unit
) {
    val matrix = remember(graph) { VaultAdjacencyMatrix.from(graph, MAX_MATRIX_NOTES) }
    val nodes = matrix.nodes
    val horizontal = rememberScrollState()
    val vertical = rememberScrollState()

    Text(
        "Rows link to columns. Filled cells are real, uniquely resolved Markdown links.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Column(Modifier.fillMaxWidth().height(360.dp).verticalScroll(vertical)) {
        Row(Modifier.horizontalScroll(horizontal)) {
            Column {
                Row {
                    Box(Modifier.size(116.dp, 42.dp))
                    nodes.forEach { file ->
                        Box(Modifier.size(38.dp, 42.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                            Text(
                                file.displayName.removeSuffix(".md").take(5),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                nodes.forEach { source ->
                    Row {
                        Box(
                            Modifier.size(116.dp, 38.dp).clickable { onOpenNode(source) }.padding(horizontal = 6.dp),
                            contentAlignment = androidx.compose.ui.Alignment.CenterStart
                        ) {
                            Text(
                                source.displayName.removeSuffix(".md").take(18),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                        nodes.forEach { target ->
                            val linked = matrix.hasLink(source.documentId, target.documentId)
                            Box(
                                Modifier.size(38.dp, 38.dp).padding(3.dp)
                                    .background(
                                        if (linked) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                        MaterialTheme.shapes.extraSmall
                                    )
                                    .clickable(enabled = linked) { onOpenNode(target) },
                                contentAlignment = androidx.compose.ui.Alignment.Center
                            ) {
                                if (linked) Text("•", color = MaterialTheme.colorScheme.onPrimary)
                            }
                        }
                    }
                }
            }
        }
    }
    if (graph.nodes.size > MAX_MATRIX_NOTES) {
        Text(
            "Showing the first $MAX_MATRIX_NOTES notes to keep the matrix readable. The graph view includes the full bounded scan.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private const val MAX_MATRIX_NOTES = 24
