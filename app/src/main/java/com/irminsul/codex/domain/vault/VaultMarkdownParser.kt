package com.irminsul.codex.domain.vault

/** Read-only interpretation of Markdown. Parsed data is never serialized back to the source. */
data class VaultMarkdownDocument(
    val title: String,
    val frontmatter: Map<String, List<String>>,
    val tags: List<String>,
    val aliases: List<String>,
    val headings: List<String>,
    val links: List<VaultMarkdownLink>,
    val hasFrontmatter: Boolean
) {
    /** File references are derived from links; source Markdown is never rewritten. */
    val attachments: List<VaultMarkdownLink>
        get() = links.filter { VaultAttachmentPolicy.isPreviewable(it.target.substringBefore('?').substringBefore('#')) }
}
data class VaultMarkdownLink(
    val target: String, val heading: String? = null, val label: String? = null,
    val isEmbed: Boolean = false, val isWikiLink: Boolean = false
)

object VaultMarkdownParser {
    private val wikiLink = Regex("(!?)\\[\\[([^\\]]+)]]")
    private val markdownLink = Regex("(!?)\\[[^\\]]*]\\((<[^>]+>|[^)\\s]+)(?:\\s+[^)]*)?\\)")
    private val heading = Regex("^ {0,3}#{1,6}\\s+(.+?)\\s*#*\\s*$")
    private val inlineTag = Regex("(?<![\\w/])#([\\p{L}\\p{N}_/-]+)")

    fun parse(source: String, fileName: String): VaultMarkdownDocument {
        val lines = source.split('\n')
        val end = if (lines.firstOrNull()?.trim() == "---") {
            (1 until lines.size).firstOrNull { lines[it].trim() == "---" || lines[it].trim() == "..." } ?: -1
        } else -1
        val hasFrontmatter = end >= 0
        val metadata = if (hasFrontmatter) parseFrontmatter(lines.subList(1, end)) else emptyMap()
        val body = lines.drop(if (hasFrontmatter) end + 1 else 0)
        val tags = linkedSetOf<String>()
        metadata["tags"].orEmpty().forEach { tags += cleanTag(it) }
        val aliases = (metadata["aliases"].orEmpty() + metadata["alias"].orEmpty())
            .map(String::trim).filter(String::isNotEmpty).distinct()
        val headings = mutableListOf<String>()
        val links = mutableListOf<VaultMarkdownLink>()
        var fence: Char? = null
        body.forEach { line ->
            val trimmed = line.trimStart()
            val marker = trimmed.firstOrNull()?.takeIf { it == '~' || it == 96.toChar() }
            if (marker != null && trimmed.takeWhile { it == marker }.length >= 3) {
                fence = if (fence == null) marker else if (fence == marker) null else fence
                return@forEach
            }
            if (fence != null) return@forEach
            heading.find(line)?.groupValues?.get(1)?.let(headings::add)
            val visible = removeInlineCode(line)
            inlineTag.findAll(visible).forEach { tags += cleanTag(it.groupValues[1]) }
            wikiLink.findAll(visible).forEach { match ->
                val pieces = match.groupValues[2].trim().split('|', limit = 2)
                val parts = pieces[0].trim().split('#', limit = 2)
                if (parts[0].isNotBlank()) links += VaultMarkdownLink(
                    parts[0], parts.getOrNull(1)?.takeIf(String::isNotBlank),
                    pieces.getOrNull(1)?.trim()?.takeIf(String::isNotBlank),
                    match.groupValues[1] == "!", true
                )
            }
            markdownLink.findAll(visible).forEach { match ->
                val target = match.groupValues[2].removePrefix("<").removeSuffix(">")
                if (isLocal(target)) {
                    val parts = target.split('#', limit = 2)
                    links += VaultMarkdownLink(parts[0], parts.getOrNull(1)?.takeIf(String::isNotBlank),
                        isEmbed = match.groupValues[1] == "!")
                }
            }
        }
        val title = metadata["title"]?.firstOrNull()?.takeIf(String::isNotBlank)
            ?: headings.firstOrNull()?.takeIf(String::isNotBlank)
            ?: fileName.substringBeforeLast('.', fileName)
        return VaultMarkdownDocument(title, metadata, tags.filter(String::isNotBlank), aliases,
            headings, links.distinct(), hasFrontmatter)
    }

    /** Deliberately supports common YAML scalar/list forms, not arbitrary YAML. */
    private fun parseFrontmatter(lines: List<String>): Map<String, List<String>> {
        val values = linkedMapOf<String, MutableList<String>>()
        var active: String? = null
        val key = Regex("^([A-Za-z0-9_-]+)\\s*:\\s*(.*)$")
        lines.forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
            val match = key.matchEntire(line)
            if (match != null) {
                val name = match.groupValues[1].lowercase()
                val raw = match.groupValues[2].trim()
                active = name
                val list = values.getOrPut(name) { mutableListOf() }
                if (raw.startsWith("[") && raw.endsWith("]")) {
                    raw.substring(1, raw.length - 1).split(',').map(::unquote)
                        .filter(String::isNotBlank).forEach(list::add)
                } else if (raw.isNotEmpty() && raw != "null" && raw != "~") list += unquote(raw)
            } else if (trimmed.startsWith("- ")) {
                active?.let { values.getOrPut(it) { mutableListOf() } += unquote(trimmed.removePrefix("- ")) }
            } else active = null
        }
        return values.mapValues { (_, list) -> list.filter(String::isNotBlank).distinct() }
    }

    private fun unquote(value: String): String {
        val text = value.trim()
        return if (text.length >= 2 &&
            ((text.first() == '"' && text.last() == '"') || (text.first() == 39.toChar() && text.last() == 39.toChar()))) {
            text.substring(1, text.length - 1)
        } else text
    }
    private fun cleanTag(value: String) = value.trim().removePrefix("#").trim('/')
    private fun removeInlineCode(line: String): String {
        val tick = 96.toChar()
        return line.replace(Regex("$tick+[^$tick]*$tick+"), "")
    }
    private fun isLocal(target: String): Boolean {
        val value = target.trim()
        return value.isNotEmpty() && !value.startsWith('#') && !value.startsWith("//") &&
            !Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(value)
    }
}
