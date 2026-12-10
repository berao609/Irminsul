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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import com.irminsul.codex.domain.vault.VaultGraphLayout
import com.irminsul.codex.domain.vault.VaultGraphPosition
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.presentation.viewmodel.VaultViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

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

@Composable
private fun HomeGraphCanvas(
    graph: VaultGraphIndex,
    onOpenNode: (VaultFile) -> Unit,
    modifier: Modifier = Modifier
) {
    val positions by produceState<Map<String, VaultGraphPosition>>(emptyMap(), graph) {
        value = withContext(Dispatchers.Default) { VaultGraphLayout.positions(graph, iterations = 90) }
    }
    var zoom by remember(graph) { mutableStateOf(1f) }
    var pan by remember(graph) { mutableStateOf(Offset.Zero) }
    val orbGreen = Color(0xFF35E58A)
    val edgeColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val orbRotation by rememberInfiniteTransition(label = "particle-orb").animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 28_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb-rotation"
    )

    Canvas(
        modifier = modifier
            .pointerInput(graph, positions, zoom, pan) {
                detectTapGestures { tap ->
                    if (positions.isNotEmpty()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val graphPoint = Offset(
                            (tap.x - center.x) / zoom + center.x - pan.x,
                            (tap.y - center.y) / zoom + center.y - pan.y
                        )
                        val selected = graph.nodes.mapNotNull { file ->
                            val p = positions[file.documentId] ?: return@mapNotNull null
                            val screen = Offset(p.x * size.width, p.y * size.height)
                            val distance = (screen - graphPoint).getDistance()
                            if (distance <= 34.dp.toPx()) file to distance else null
                        }.minByOrNull { it.second }
                        selected?.first?.let(onOpenNode)
                    }
                }
            }
            .pointerInput(graph) {
                detectTransformGestures { _, delta, scaleChange, _ ->
                    zoom = (zoom * scaleChange).coerceIn(0.55f, 3.5f)
                    pan += delta / zoom
                }
            }
    ) {
        if (positions.isEmpty()) return@Canvas
        val points = graph.nodes.associate { file ->
            val p = positions[file.documentId] ?: VaultGraphPosition(0.5f, 0.5f)
            file.documentId to Offset(p.x * size.width, p.y * size.height)
        }
        val center = Offset(size.width / 2f, size.height / 2f)
        scale(zoom, pivot = center) {
            translate(pan.x, pan.y) {
                val orbRadius = 14.dp.toPx()
                graph.edges.forEach { edge ->
                    val from = points[edge.source.documentId]
                    val to = edge.target?.documentId?.let(points::get)
                    if (from != null && to != null) {
                        val direction = to - from
                        val length = direction.getDistance().coerceAtLeast(1f)
                        val unit = direction / length
                        drawLine(
                            edgeColor.copy(alpha = 0.72f),
                            from + unit * orbRadius,
                            to - unit * orbRadius,
                            strokeWidth = 1.15.dp.toPx()
                        )
                    }
                }
                val labelPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    color = labelColor
                    textSize = 10.dp.toPx()
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                }
                graph.nodes.forEachIndexed { nodeIndex, file ->
                    val point = points[file.documentId] ?: return@forEachIndexed
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                orbGreen.copy(alpha = 0.22f),
                                orbGreen.copy(alpha = 0.10f),
                                Color.Transparent
                            ),
                            center = point,
                            radius = orbRadius * 1.65f
                        ),
                        radius = orbRadius * 1.65f,
                        center = point
                    )

                    // Fibonacci-distributed points form a stable 3D spherical shell.
                    val particleCount = 34
                    val rotation = nodeIndex * 0.173f + orbRotation
                    val cosRotation = cos(rotation)
                    val sinRotation = sin(rotation)
                    val tilt = 0.34f
                    val cosTilt = cos(tilt)
                    val sinTilt = sin(tilt)
                    val particlePoints = ArrayList<Pair<Offset, Float>>(particleCount)
                    for (particleIndex in 0 until particleCount) {
                        val y = 1f - (particleIndex + 0.5f) / particleCount * 2f
                        val ring = sqrt((1f - y * y).coerceAtLeast(0f))
                        val angle = particleIndex * 2.3999632f
                        val x = cos(angle) * ring
                        val z = sin(angle) * ring
                        val rotatedX = x * cosRotation + z * sinRotation
                        val rotatedZ = -x * sinRotation + z * cosRotation
                        val projectedY = y * cosTilt - rotatedZ * sinTilt
                        val depth = (y * sinTilt + rotatedZ * cosTilt + 1f) * 0.5f
                        particlePoints += Offset(
                            point.x + rotatedX * orbRadius,
                            point.y + projectedY * orbRadius
                        ) to depth
                    }

                    // Small filaments between surface particles create a constellation shell.
                    for (particleIndex in particlePoints.indices) {
                        val current = particlePoints[particleIndex]
                        for (offset in intArrayOf(1, 5)) {
                            val nextIndex = particleIndex + offset
                            if (nextIndex < particlePoints.size) {
                                val adjacent = particlePoints[nextIndex]
                                val depth = (current.second + adjacent.second) * 0.5f
                                drawLine(
                                    orbGreen.copy(alpha = 0.08f + depth * 0.16f),
                                    current.first,
                                    adjacent.first,
                                    strokeWidth = 0.55.dp.toPx()
                                )
                            }
                        }
                    }

                    // Back-facing particles are dim; front-facing particles are brighter.
                    particlePoints.forEach { (particle, depth) ->
                        drawCircle(
                            color = orbGreen.copy(alpha = 0.16f + depth * 0.82f),
                            radius = (0.55f + depth * 0.75f).dp.toPx(),
                            center = particle
                        )
                    }
                    drawCircle(
                        color = orbGreen.copy(alpha = 0.42f),
                        radius = orbRadius,
                        center = point,
                        style = Stroke(width = 0.65.dp.toPx())
                    )
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawText(
                            file.displayName.removeSuffix(".md").take(18),
                            point.x + orbRadius + 5.dp.toPx(), point.y + 3.dp.toPx(), labelPaint
                        )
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
