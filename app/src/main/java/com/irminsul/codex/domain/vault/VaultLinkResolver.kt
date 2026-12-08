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

data class VaultBacklink(
    val source: VaultFile,
    val link: VaultMarkdownLink
)

data class VaultLinkIndex(
    val links: List<VaultResolvedLink>,
    val backlinks: List<VaultBacklink>,
    val indexedNoteCount: Int,
    val skippedNoteCount: Int
)

object VaultLinkResolver {
    fun build(
        files: List<VaultFile>,
        documents: Map<String, VaultMarkdownDocument>,
        selected: VaultFile
    ): VaultLinkIndex {
        val byPath = files.associateBy { normalizePath(it.relativePath) }
        val byName = files.groupBy { normalizeName(it.displayName) }
        val byTitle = documents.entries.mapNotNull { (id, document) ->
            files.firstOrNull { it.documentId == id }?.let { document.title to it }
        }.groupBy({ normalizeName(it.first) }, { it.second })
        val byAlias = documents.entries.flatMap { (id, document) ->
            val file = files.firstOrNull { it.documentId == id } ?: return@flatMap emptyList()
            document.aliases.map { normalizeName(it) to file }
        }.groupBy({ it.first }, { it.second })

        fun resolve(source: VaultFile, rawTarget: String): List<VaultFile> {
            val target = rawTarget.substringBefore('#').trim().replace('\\', '/')
            if (target.isBlank()) return emptyList()
            val candidates = linkedSetOf<VaultFile>()
            val direct = if (target.startsWith('/')) target.trimStart('/')
                else source.relativePath.substringBeforeLast('/', "").let { parent ->
                    if (parent.isBlank()) target else "$parent/$target"
                }
            val normalized = normalizePath(direct)
            byPath[normalized]?.let(candidates::add)
            val basename = normalizeName(target.substringAfterLast('/'))
            val stem = normalizeName(target.substringAfterLast('/').substringBeforeLast('.', target.substringAfterLast('/')))
            byName[basename].orEmpty().forEach(candidates::add)
            byName["$stem.md"].orEmpty().forEach(candidates::add)
            byTitle[stem].orEmpty().forEach(candidates::add)
            byAlias[stem].orEmpty().forEach(candidates::add)
            return candidates.toList()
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
        return VaultLinkIndex(links, backlinks.distinctBy { it.source.documentId to it.link }, documents.size,
            (files.size - documents.size).coerceAtLeast(0))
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
        return parts.joinToString("/") .lowercase()
    }

    private fun normalizeName(value: String): String = value.trim().removeSuffix(".md")
        .removeSuffix(".markdown").lowercase()
}
