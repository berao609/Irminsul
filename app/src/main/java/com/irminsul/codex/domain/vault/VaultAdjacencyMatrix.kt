package com.irminsul.codex.domain.vault

/**
 * Directed adjacency matrix projection for a bounded set of vault notes.
 * A pair exists only when the source has one uniquely resolved target.
 */
data class VaultAdjacencyMatrix(
    val nodes: List<VaultFile>,
    val links: Set<Pair<String, String>>
) {
    fun hasLink(sourceDocumentId: String, targetDocumentId: String): Boolean =
        Pair(sourceDocumentId, targetDocumentId) in links

    companion object {
        fun from(graph: VaultGraphIndex, maxNodes: Int = 24): VaultAdjacencyMatrix {
            val nodes = graph.nodes.take(maxNodes.coerceAtLeast(0))
            val includedIds = nodes.mapTo(hashSetOf()) { it.documentId }
            val links = graph.edges.mapNotNull { edge ->
                val targetId = edge.target?.documentId ?: return@mapNotNull null
                if (edge.source.documentId in includedIds && targetId in includedIds) {
                    edge.source.documentId to targetId
                } else {
                    null
                }
            }.toSet()
            return VaultAdjacencyMatrix(nodes, links)
        }
    }
}
