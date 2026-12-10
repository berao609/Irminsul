package com.irminsul.codex.domain.vault

/** Resolves note links against one bounded snapshot of the vault. It never changes source files. */
data class VaultResolvedLink(
    val source: VaultFile,
    val link: VaultMarkdownLink,
    val target: VaultFile?,
    val candidates: List<VaultFile> = emptyList()
) {
    val isResolved: Boolean get() = target != null
    val isAmbiguous: Boolean get() = target == null && candidates.size > 1
}

data class VaultBacklink(val source: VaultFile, val link: VaultMarkdownLink)

data class VaultLinkIndex(
    val links: List<VaultResolvedLink>,
    val backlinks: List<VaultBacklink>,
    val indexedNoteCount: Int,
    val skippedNoteCount: Int
)


/** A temporary, read-only graph projection built from one bounded vault snapshot. */
data class VaultGraphIndex(
    val nodes: List<VaultFile>,
    val edges: List<VaultResolvedLink>,
    val indexedNoteCount: Int,
    val skippedNoteCount: Int,
    val unresolvedLinkCount: Int
)

object VaultLinkResolver {
    /** Only uniquely resolved links become edges. Missing and ambiguous targets are counted. */
    fun buildGraph(files: List<VaultFile>, documents: Map<String, VaultMarkdownDocument>): VaultGraphIndex {
        val indexedFiles = files.filter { it.documentId in documents }
        val fileById = indexedFiles.associateBy { it.documentId }
        val byPath = indexedFiles.associateBy { normalizePath(it.relativePath) }
        val byName = indexedFiles.groupBy { normalizeName(it.displayName) }
        val byTitle = documents.mapNotNull { (id, document) ->
            fileById[id]?.let { normalizeName(document.title) to it }
        }.groupBy({ it.first }, { it.second })
        val byAlias = documents.flatMap { (id, document) ->
            val file = fileById[id] ?: return@flatMap emptyList()
            document.aliases.map { normalizeName(it) to file }
        }.groupBy({ it.first }, { it.second })

        fun resolve(source: VaultFile, rawTarget: String): List<VaultFile> {
            val target = rawTarget.substringBefore('#').trim().replace('\\\\', '/')
            if (target.isBlank()) return emptyList()
            val direct = if (target.startsWith('/')) target.trimStart('/') else {
                val parent = source.relativePath.substringBeforeLast('/', "")
                if (parent.isBlank()) target else "$parent/$target"
            }
            byPath[normalizePath(direct)]?.let { return listOf(it) }
            val stem = normalizeName(target.substringAfterLast('/'))
            return (byName[stem].orEmpty() + byTitle[stem].orEmpty() + byAlias[stem].orEmpty())
                .distinctBy { it.documentId }
        }

        val edges = mutableListOf<VaultResolvedLink>()
        var unresolved = 0
        indexedFiles.forEach { source ->
            documents[source.documentId]?.links.orEmpty().forEach linkLoop@ { link ->
                if (link.isEmbed) return@linkLoop
                val matches = resolve(source, link.target)
                val target = matches.singleOrNull()
                if (target == null) unresolved++
                else edges += VaultResolvedLink(source, link, target)
            }
        }
        return VaultGraphIndex(
            nodes = indexedFiles,
            edges = edges.distinctBy { it.source.documentId to it.target?.documentId },
            indexedNoteCount = indexedFiles.size,
            skippedNoteCount = (files.size - indexedFiles.size).coerceAtLeast(0),
            unresolvedLinkCount = unresolved
        )
    }

    fun build(files: List<VaultFile>, documents: Map<String, VaultMarkdownDocument>, selected: VaultFile): VaultLinkIndex {
        val byPath = files.associateBy { normalizePath(it.relativePath) }
        val byName = files.groupBy { normalizeName(it.displayName) }
        val byTitle = documents.entries.mapNotNull { (id, document) ->
            files.firstOrNull { it.documentId == id }?.let { normalizeName(document.title) to it }
        }.groupBy({ it.first }, { it.second })
        val byAlias = documents.entries.flatMap { (id, document) ->
            val file = files.firstOrNull { it.documentId == id } ?: return@flatMap emptyList()
            document.aliases.map { normalizeName(it) to file }
        }.groupBy({ it.first }, { it.second })

        fun resolve(source: VaultFile, rawTarget: String): List<VaultFile> {
            val target = rawTarget.substringBefore('#').trim().replace('\\', '/')
            if (target.isBlank()) return emptyList()
            val direct = if (target.startsWith('/')) target.trimStart('/') else {
                val parent = source.relativePath.substringBeforeLast('/', "")
                if (parent.isBlank()) target else "$parent/$target"
            }
            byPath[normalizePath(direct)]?.let { return listOf(it) }
            val base = target.substringAfterLast('/')
            val stem = normalizeName(base)
            return (byName[stem].orEmpty() + byTitle[stem].orEmpty() + byAlias[stem].orEmpty())
                .distinctBy { it.documentId }
        }

        val links = mutableListOf<VaultResolvedLink>()
        val backlinks = mutableListOf<VaultBacklink>()
        documents.forEach { (id, document) ->
            val source = files.firstOrNull { it.documentId == id } ?: return@forEach
            document.links.forEach { link ->
                val matches = resolve(source, link.target)
                val target = matches.singleOrNull()
                if (source.documentId == selected.documentId && !link.isEmbed) {
                    links += VaultResolvedLink(source, link, target, if (target == null) matches else emptyList())
                }
                if (target?.documentId == selected.documentId) backlinks += VaultBacklink(source, link)
            }
        }
        return VaultLinkIndex(links, backlinks.distinctBy { it.source.documentId to it.link },
            documents.size, (files.size - documents.size).coerceAtLeast(0))
    }

    private fun normalizePath(value: String): String {
        val parts = mutableListOf<String>()
        value.replace('\\', '/').split('/').forEach { part ->
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts += part
            }
        }
        return parts.joinToString("/").lowercase()
    }

    private fun normalizeName(value: String): String {
        val normalized = value.trim().lowercase()
        return when {
            normalized.endsWith(".markdown") -> normalized.removeSuffix(".markdown")
            normalized.endsWith(".md") -> normalized.removeSuffix(".md")
            else -> normalized
        }
    }
}
