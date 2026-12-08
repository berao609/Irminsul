package com.irminsul.codex.domain.vault

/**
 * Conservative, loss-preserving Markdown metadata extraction.
 *
 * This is deliberately not a YAML serializer or Markdown renderer. It reads a useful
 * subset of frontmatter and link syntax while keeping the original note source untouched.
 */
data class VaultMarkdownMetadata(
    val frontmatter: Map<String, String> = emptyMap(),
    val aliases: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val links: List<VaultMarkdownLink> = emptyList(),
    val attachments: List<VaultMarkdownLink> = emptyList(),
    val rawFrontmatter: String? = null
)

data class VaultMarkdownLink(
    val target: String,
    val label: String? = null,
    val isEmbed: Boolean = false
)

object VaultMarkdownParser {
    private val wikilink = Regex("(!?)\\[\\[([^]\\n]+)]]")
    private val markdownLink = Regex("!?\\[([^]\\n]*)]\\(([^)\\n]+)\\)")
    private val inlineTag = Regex("(?<![\\p{L}\\p{N}_/#])#([\\p{L}\\p{N}_][\\p{L}\\p{N}_/-]*)")
    private val attachmentExtensions = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "svg", "pdf", "mp3", "m4a",
        "wav", "ogg", "mp4", "mov", "webm", "zip", "csv", "json"
    )

    fun parse(source: String): VaultMarkdownMetadata {
        val frontmatter = extractFrontmatter(source)
        val body = stripFencedCode(frontmatter.body)
        val links = mutableListOf<VaultMarkdownLink>()
        val attachments = mutableListOf<VaultMarkdownLink>()

        wikilink.findAll(body).forEach { match ->
            val raw = match.groupValues[2].trim()
            val targetAndLabel = raw.split("|", limit = 2)
            val target = targetAndLabel[0].trim()
            if (target.isNotEmpty()) {
                val link = VaultMarkdownLink(
                    target = target.substringBefore("#").substringBefore("^").trim(),
                    label = targetAndLabel.getOrNull(1)?.trim()?.takeIf(String::isNotEmpty),
                    isEmbed = match.groupValues[1] == "!"
                )
                if (isAttachment(link.target) || (link.isEmbed && hasExplicitExtension(link.target) && !isMarkdownTarget(link.target))) attachments += link else links += link
            }
        }

        markdownLink.findAll(body).forEach { match ->
            val destination = match.groupValues[2].trim().removeSurrounding("<", ">")
            if (destination.isNotEmpty() && !hasUriScheme(destination)) {
                val link = VaultMarkdownLink(
                    target = destination.substringBefore("#"),
                    label = match.groupValues[1].trim().takeIf(String::isNotEmpty),
                    isEmbed = match.value.startsWith("!")
                )
                if (isAttachment(link.target) || (link.isEmbed && !isMarkdownTarget(link.target))) attachments += link else links += link
            }
        }

        val frontmatterTags = frontmatter.values["tags"].orEmpty().let(::parseList)
        val bodyTags = inlineTag.findAll(body).map { it.groupValues[1] }.toList()
        return VaultMarkdownMetadata(
            frontmatter = frontmatter.values,
            aliases = frontmatter.values["aliases"].orEmpty().let(::parseList).distinct(),
            tags = (frontmatterTags + bodyTags).map { it.removePrefix("#").trim() }
                .filter(String::isNotEmpty).distinct(),
            links = links.distinctBy { it.target to it.label },
            attachments = attachments.distinctBy { it.target to it.label },
            rawFrontmatter = frontmatter.raw
        )
    }

    private data class Frontmatter(val values: Map<String, String>, val raw: String?, val body: String)

    private fun extractFrontmatter(source: String): Frontmatter {
        val normalized = source.removePrefix("\uFEFF")
        if (!normalized.startsWith("---\n") && !normalized.startsWith("---\r\n")) {
            return Frontmatter(emptyMap(), null, source)
        }
        val firstLineEnd = normalized.indexOf('\n')
        if (firstLineEnd < 0) return Frontmatter(emptyMap(), null, source)
        val closing = Regex("(?m)^---[ \\t]*\\r?$").find(normalized, firstLineEnd + 1)
            ?: Regex("(?m)^\\.\\.\\.[ \\t]*\\r?$").find(normalized, firstLineEnd + 1)
            ?: return Frontmatter(emptyMap(), null, source)
        val raw = normalized.substring(firstLineEnd + 1, closing.range.first).trimEnd('\r', '\n')
        val values = parseSimpleYamlMap(raw)
        val bodyStart = normalized.indexOf('\n', closing.range.last + 1).let { if (it < 0) normalized.length else it + 1 }
        return Frontmatter(values, raw, normalized.substring(bodyStart))
    }

    private fun parseSimpleYamlMap(raw: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        var activeListKey: String? = null
        raw.lineSequence().forEach { line ->
            if (line.isBlank() || line.trimStart().startsWith("#")) return@forEach
            if (line.startsWith("  - ") || line.startsWith("- ")) {
                val key = activeListKey ?: return@forEach
                val item = unquote(line.substringAfter("- ").trim())
                result[key] = (result[key].orEmpty().splitList() + item).filter(String::isNotBlank).joinToString("\u001f")
                return@forEach
            }
            val separator = line.indexOf(':')
            if (separator <= 0) {
                activeListKey = null
                return@forEach
            }
            val key = line.substring(0, separator).trim()
            if (!key.matches(Regex("[A-Za-z0-9_-]{1,64}"))) {
                activeListKey = null
                return@forEach
            }
            val value = line.substring(separator + 1).trim()
            if (value.isEmpty()) {
                activeListKey = key
                result[key] = ""
            } else {
                activeListKey = null
                result[key] = if (value.startsWith("[") && value.endsWith("]")) {
                    splitInlineList(value.substring(1, value.length - 1)).joinToString("\u001f")
                } else unquote(value.substringBefore(" #").trim())
            }
        }
        return result
    }

    private fun parseList(value: String): List<String> =
        value.split('\u001f').flatMap(::splitInlineList).map(::unquote).filter(String::isNotBlank)

    private fun String.splitList(): List<String> = split('\u001f').filter(String::isNotBlank)

    private fun splitInlineList(value: String): List<String> {
        val result = mutableListOf<String>()
        var quote: Char? = null
        var start = 0
        value.forEachIndexed { index, char ->
            if ((char == '"' || char == '\'') && (quote == null || quote == char)) {
                quote = if (quote == null) char else null
            } else if (char == ',' && quote == null) {
                result += value.substring(start, index).trim()
                start = index + 1
            }
        }
        result += value.substring(start).trim()
        return result.filter(String::isNotEmpty)
    }

    private fun unquote(value: String): String =
        value.trim().removeSurrounding("\"").removeSurrounding("'")

    private fun stripFencedCode(body: String): String {
        val output = StringBuilder()
        var fence: String? = null
        body.lineSequence().forEach { line ->
            val trimmed = line.trimStart()
            val marker = when {
                trimmed.startsWith("```") -> "```"
                trimmed.startsWith("~~~") -> "~~~"
                else -> null
            }
            if (fence == null && marker != null) fence = marker
            else if (fence != null && trimmed.startsWith(fence!!)) fence = null
            else if (fence == null) output.append(line).append('\n')
        }
        return output.toString()
    }

    private fun isAttachment(target: String): Boolean =
        target.substringBefore("?").substringBefore("#").substringAfterLast('.', "").lowercase() in attachmentExtensions

    private fun isMarkdownTarget(target: String): Boolean =
        target.substringBefore("?").substringBefore("#").substringAfterLast('.', "").lowercase() in setOf("md", "markdown")

    private fun hasExplicitExtension(target: String): Boolean =
        target.substringBefore("?").substringBefore("#").substringAfterLast('/').contains('.')

    private fun hasUriScheme(value: String): Boolean = Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(value)
}

/** Resolves note links by path, basename, title, and aliases without guessing ambiguous matches. */
object VaultMarkdownIndex {
    fun build(entries: List<VaultIndexEntry>): VaultIndex {
        val lookup = linkedMapOf<String, MutableSet<String>>()
        val paths = linkedMapOf<String, MutableSet<String>>()
        entries.forEach { entry ->
            paths.getOrPut(normalizePath(entry.relativePath.removeMarkdownExtension())) { linkedSetOf() } += entry.documentId
            val basename = entry.relativePath.substringAfterLast('/').removeMarkdownExtension()
            (listOfNotNull(entry.title) + basename + entry.aliases)
                .map(::normalize).filter(String::isNotEmpty).forEach { key ->
                    lookup.getOrPut(key) { linkedSetOf() } += entry.documentId
                }
        }
        val backlinks = entries.associate { it.documentId to linkedSetOf<String>() }.toMutableMap()
        val resolutions = entries.associate { entry ->
            entry.documentId to entry.links.map { link ->
                val rawTarget = link.target.trim().removeMarkdownExtension()
                val relativeTarget = normalizePath(
                    if (rawTarget.startsWith("/")) rawTarget.removePrefix("/")
                    else entry.relativePath.substringBeforeLast('/', "").let { parent ->
                        if (parent.isEmpty()) rawTarget else "$parent/$rawTarget"
                    }
                )
                val pathCandidates = paths[relativeTarget].orEmpty()
                val candidates = if (pathCandidates.isNotEmpty()) pathCandidates.toList()
                    else lookup[normalize(rawTarget.substringAfterLast('/'))].orEmpty().toList()
                val resolved = candidates.singleOrNull()
                if (resolved != null) backlinks[resolved]?.add(entry.documentId)
                VaultResolvedLink(link, resolved, if (candidates.size > 1) candidates else emptyList())
            }
        }
        return VaultIndex(
            resolutions = resolutions,
            backlinks = backlinks.mapValues { it.value.toList() }
        )
    }

    private fun normalize(value: String): String =
        value.trim().replace('\\', '/').removePrefix("./").lowercase()

    private fun String.removeMarkdownExtension(): String =
        replace(Regex("(?i)\\\\.(md|markdown)$"), "")

    private fun normalizePath(value: String): String {
        val segments = mutableListOf<String>()
        value.replace('\\', '/').split('/').forEach { segment ->
            when (segment) {
                "", "." -> Unit
                ".." -> if (segments.isNotEmpty()) segments.removeAt(segments.lastIndex)
                    else segments += ".."
                else -> segments += segment
            }
        }
        return segments.joinToString("/").lowercase()
    }
}

data class VaultIndexEntry(
    val documentId: String,
    val relativePath: String,
    val title: String? = null,
    val aliases: List<String> = emptyList(),
    val links: List<VaultMarkdownLink> = emptyList()
)

data class VaultResolvedLink(
    val source: VaultMarkdownLink,
    val resolvedDocumentId: String?,
    val ambiguousDocumentIds: List<String> = emptyList()
)

data class VaultIndex(
    val resolutions: Map<String, List<VaultResolvedLink>>,
    val backlinks: Map<String, List<String>>
)
