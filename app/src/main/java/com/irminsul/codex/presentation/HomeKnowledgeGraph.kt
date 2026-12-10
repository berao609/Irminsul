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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.irminsul.codex.domain.vault.VaultGraphIndex
import com.irminsul.codex.domain.vault.VaultAdjacencyMatrix
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.presentation.viewmodel.VaultViewModel
import kotlin.math.PI
import kotlin.math.sqrt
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

private data class SpatialGraphPoint(
    val position: Offset,
    val depth: Float
)

/**
 * Distributes notes through a 3D volume using a deterministic Fibonacci sphere.
 * The whole cloud rotates in world space around the origin; perspective projection
 * makes front and rear satellites visibly occupy different depths.
 */
private fun spatialGraphPoints(
    graph: VaultGraphIndex,
    width: Float,
    height: Float,
    yaw: Float,
    pitch: Float
): Map<String, SpatialGraphPoint> {
    val center = Offset(width / 2f, height / 2f)
    val radius = minOf(width, height) * 0.31f
    val cameraDistance = radius * 3.2f
    val count = graph.nodes.size.coerceAtLeast(1)
    val goldenAngle = PI.toFloat() * (3f - sqrt(5f))

    return graph.nodes.mapIndexed { index, file ->
        val y0 = 1f - 2f * (index + 0.5f) / count
        val ringRadius = sqrt((1f - y0 * y0).coerceAtLeast(0f))
        val theta = goldenAngle * index
        val radialDepth = 0.46f + ((index * 0.6180339f) % 1f) * 0.54f
        val x0 = cos(theta) * ringRadius * radialDepth
        val y = y0 * radialDepth
        val z0 = sin(theta) * ringRadius * radialDepth

        // Rotate the 3D cloud around two axes. This is a world transform,
        // not a screen-space drag or a circular 2D orbit.
        val x1 = x0 * cos(yaw) + z0 * sin(yaw)
        val z1 = -x0 * sin(yaw) + z0 * cos(yaw)
        val y1 = y * cos(pitch) - z1 * sin(pitch)
        val z2 = y * sin(pitch) + z1 * cos(pitch)

        val perspective = cameraDistance / (cameraDistance - z2 * radius)
        val depth = ((z2 + 1f) * 0.5f).coerceIn(0f, 1f)
        file.documentId to SpatialGraphPoint(
            position = Offset(
                center.x + x1 * radius * perspective,
                center.y + y1 * radius * perspective
            ),
            depth = depth
        )
    }.toMap()
}

@Composable
private fun HomeGraphCanvas(
    graph: VaultGraphIndex,
    onOpenNode: (VaultFile) -> Unit,
    modifier: Modifier = Modifier
) {
    var zoom by remember(graph) { mutableStateOf(1f) }
    var cameraYaw by remember(graph) { mutableStateOf(0f) }
    var cameraPitch by remember(graph) { mutableStateOf(0f) }
    val dotColor = Color(0xFF35E58A)
    val orderedEdges = remember(graph) {
        val nodeIds = graph.nodes.mapTo(hashSetOf()) { it.documentId }
        graph.edges
            .filter { edge -> edge.target?.documentId in nodeIds && edge.source.documentId in nodeIds }
            .sortedWith(compareBy({ it.source.documentId }, { it.target?.documentId.orEmpty() }))
    }
    val labelColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val dataPulse by rememberInfiniteTransition(label = "spatial-data-transfer").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = orderedEdges.size.coerceAtLeast(1) * 1_800,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "data-packet-progress"
    )
    val rotation by rememberInfiniteTransition(label = "3d-spatial-rotation").animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 44_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spatial-rotation"
    )

    val currentRotation = rememberUpdatedState(rotation)
    val currentZoom = rememberUpdatedState(zoom)
    val currentCameraYaw = rememberUpdatedState(cameraYaw)
    val currentCameraPitch = rememberUpdatedState(cameraPitch)

    Canvas(
        modifier = modifier.pointerInput(graph) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var movedBeyondTapSlop = false
                var wasPinching = false
                var wasOrbiting = false

                do {
                    val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    val pressed = event.changes.filter { it.pressed }

                    if (pressed.size >= 2) {
                        // Pinch changes distance only. Finger-centroid movement never pans or orbits.
                        fun averageRadius(usePrevious: Boolean): Float {
                            val cx = pressed.map {
                                if (usePrevious) it.previousPosition.x else it.position.x
                            }.average().toFloat()
                            val cy = pressed.map {
                                if (usePrevious) it.previousPosition.y else it.position.y
                            }.average().toFloat()
                            val meanSquared = pressed.map { change ->
                                val x = if (usePrevious) change.previousPosition.x else change.position.x
                                val y = if (usePrevious) change.previousPosition.y else change.position.y
                                val dx = x - cx
                                val dy = y - cy
                                dx * dx + dy * dy
                            }.average().toFloat()
                            return sqrt(meanSquared)
                        }

                        val previousRadius = averageRadius(usePrevious = true)
                        val currentRadius = averageRadius(usePrevious = false)
                        if (previousRadius > 0.5f) {
                            zoom = (zoom * currentRadius / previousRadius)
                                .coerceIn(0.65f, 2.8f)
                        }
                        wasPinching = true
                        movedBeyondTapSlop = true
                        event.changes.forEach { it.consume() }
                    } else if (pressed.size == 1) {
                        val pointer = pressed.first()
                        if ((pointer.position - down.position).getDistance() >
                            viewConfiguration.touchSlop
                        ) {
                            movedBeyondTapSlop = true
                            wasOrbiting = true
                        }
                        if (wasOrbiting && !wasPinching) {
                            val delta = pointer.position - pointer.previousPosition
                            val orbitSensitivity = 2f * PI.toFloat() / size.width.coerceAtLeast(1)
                            cameraYaw += delta.x * orbitSensitivity
                            cameraPitch = (cameraPitch + delta.y * orbitSensitivity)
                                .coerceIn(-1.35f, 1.35f)
                            pointer.consume()
                        }
                    }
                } while (event.changes.any { it.pressed })

                // A stationary single-finger tap selects a node. A drag or pinch is a camera gesture.
                if (!movedBeyondTapSlop && !wasPinching && graph.nodes.isNotEmpty()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val zoomNow = currentZoom.value
                    val graphTap = Offset(
                        center.x + (down.position.x - center.x) / zoomNow,
                        center.y + (down.position.y - center.y) / zoomNow
                    )
                    val projected = spatialGraphPoints(
                        graph,
                        size.width.toFloat(),
                        size.height.toFloat(),
                        currentRotation.value + currentCameraYaw.value,
                        currentCameraPitch.value + 0.22f
                    )
                    val hitRadius = 38.dp.toPx() / zoomNow
                    val selected = graph.nodes.mapNotNull { file ->
                        val point = projected[file.documentId] ?: return@mapNotNull null
                        val distance = (point.position - graphTap).getDistance()
                        if (distance <= hitRadius) file to distance else null
                    }.minByOrNull { it.second }
                    selected?.first?.let(onOpenNode)
                }
            }
        }
    ) {
        if (graph.nodes.isEmpty()) return@Canvas

        val center = Offset(size.width / 2f, size.height / 2f)
        val shortSide = minOf(size.width, size.height)
        val sphereRadius = shortSide * 0.105f
        val projected = spatialGraphPoints(
            graph,
            size.width,
            size.height,
            rotation + cameraYaw,
            cameraPitch + 0.22f
        )

        scale(zoom, pivot = center) {
        // Sort by camera depth: low values are behind the origin, high values are
        // in front. Paint rear satellites and traffic first so the sun occludes them.
        val depthOrderedNodes = graph.nodes
            .mapNotNull { file -> projected[file.documentId]?.let { file to it } }
            .sortedBy { it.second.depth }
        val labelPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            color = labelColor
            textSize = 9.dp.toPx()
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val labelStride = ((graph.nodes.size + 9) / 10).coerceAtLeast(1)

        fun drawNodeLayer(frontLayer: Boolean) {
            depthOrderedNodes.forEachIndexed { index, (file, spatialPoint) ->
                val isFront = spatialPoint.depth >= 0.5f
                if (isFront == frontLayer) {
                    val point = spatialPoint.position
                    val depth = spatialPoint.depth
                    val dotRadius = (0.85f + depth * 0.75f).dp.toPx()
                    drawCircle(
                        color = dotColor.copy(alpha = 0.28f + depth * 0.68f),
                        radius = dotRadius,
                        center = point
                    )
                    if (index % labelStride == 0) {
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawText(
                                file.displayName.removeSuffix(".md").take(18),
                                point.x + 5.dp.toPx(),
                                point.y + 3.dp.toPx(),
                                labelPaint.apply { alpha = (42 + depth * 205).toInt() }
                            )
                        }
                    }
                }
            }
        }

        // Independent packets follow actual directed Markdown links. Split them
        // into rear/front passes so the central sphere naturally hides rear traffic.
        val edgeCount = orderedEdges.size
        // Keep half of all valid directed connections active at once.
        // Floor the count for odd totals, but retain one packet when a single
        // valid connection is the only possible choice.
        val concurrentPacketCount = (edgeCount / 2).coerceAtLeast(if (edgeCount > 0) 1 else 0)
        fun drawPacketLayer(frontLayer: Boolean) {
            if (concurrentPacketCount == 0) return
            repeat(concurrentPacketCount) { slot ->
                // Spread packets evenly through the cycle and keep their speeds
                // within a restrained range as the vault grows.
                val slotProgress = slot.toFloat() / concurrentPacketCount
                val speed = 0.68f + slotProgress * 0.52f
                val phaseOffset = slotProgress
                val packetPosition = (dataPulse * speed + phaseOffset) % 1f
                val edgePosition = packetPosition * edgeCount
                val edgeIndex = edgePosition.toInt().coerceIn(0, edgeCount - 1)
                val transferProgress = edgePosition - edgePosition.toInt()
                val edge = orderedEdges[edgeIndex]
                val from = projected[edge.source.documentId]
                val to = edge.target?.documentId?.let(projected::get)
                if (from != null && to != null) {
                    val midpointDepth = (from.depth + to.depth) * 0.5f
                    if ((midpointDepth >= 0.5f) == frontLayer) {
                        val trailProgress = (transferProgress - 0.38f).coerceAtLeast(0f)
                        val packet = Offset(
                            from.position.x + (to.position.x - from.position.x) * transferProgress,
                            from.position.y + (to.position.y - from.position.y) * transferProgress
                        )
                        val trail = Offset(
                            from.position.x + (to.position.x - from.position.x) * trailProgress,
                            from.position.y + (to.position.y - from.position.y) * trailProgress
                        )
                        drawLine(
                            color = Color(0xFF7DE0B2).copy(alpha = if (frontLayer) 0.58f else 0.22f),
                            start = trail,
                            end = packet,
                            strokeWidth = 0.52.dp.toPx()
                        )
                        drawCircle(
                            color = Color(0xFFB7F3D2).copy(alpha = if (frontLayer) 0.9f else 0.38f),
                            radius = 0.9.dp.toPx(),
                            center = packet
                        )
                    }
                }
            }
        }

        // Rear depth layer: subdued satellites and data are painted behind the sun.
        drawNodeLayer(frontLayer = false)
        drawPacketLayer(frontLayer = false)

        // The central sphere is the world-space origin, not a screen overlay.
        // Layered radial light makes it read as a luminous sun without a flat neon ring.
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xFFFFD88A).copy(alpha = 0.24f),
                    0.48f to Color(0xFFFFA94D).copy(alpha = 0.13f),
                    0.78f to Color(0xFFFF8A35).copy(alpha = 0.045f),
                    1.0f to Color.Transparent
                ),
                center = center,
                radius = sphereRadius * 2.8f
            ),
            radius = sphereRadius * 2.8f,
            center = center
        )
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xFFFFE7A8).copy(alpha = 0.72f),
                    0.52f to Color(0xFFFFA94D).copy(alpha = 0.34f),
                    1.0f to Color.Transparent
                ),
                center = center,
                radius = sphereRadius * 1.65f
            ),
            radius = sphereRadius * 1.65f,
            center = center
        )
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xFFFFF1C2),
                    0.42f to Color(0xFFFFC36B),
                    0.82f to Color(0xFFE87935),
                    1.0f to Color(0xFF713A2C)
                ),
                center = Offset(center.x - sphereRadius * 0.24f, center.y - sphereRadius * 0.28f),
                radius = sphereRadius * 1.35f
            ),
            radius = sphereRadius,
            center = center
        )
        drawCircle(
            color = Color(0xFFFFD58A).copy(alpha = 0.82f),
            radius = sphereRadius,
            center = center,
            style = Stroke(width = 0.65.dp.toPx())
        )

        // Foreground satellites and links are painted after the sun, so they
        // visibly pass in front of it when their 3D depth places them nearer.
        drawPacketLayer(frontLayer = true)
        drawNodeLayer(frontLayer = true)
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
