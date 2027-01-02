package com.irminsul.codex.domain.vault

/** Small, bounded OMML tree used only while parsing an already budgeted DOCX XML part. */
internal data class OmmlNode(
    val name: String,
    val attributes: Map<String, String> = emptyMap(),
    val text: StringBuilder = StringBuilder(),
    val children: MutableList<OmmlNode> = mutableListOf()
)

internal data class OmmlLatexConversion(
    val latex: String,
    val supported: Boolean
)

/**
 * Converts the common linear and structural Office Math constructs to LaTeX.
 * Unknown structures are preserved as readable token text and marked unsupported; they are
 * never silently represented as a mathematically equivalent expression.
 */
internal object OmmlLatexConverter {
    fun convert(root: OmmlNode): OmmlLatexConversion {
        val rendered = render(root)
        return OmmlLatexConversion(rendered.first, rendered.second && rendered.first.isNotBlank())
    }

    fun tokenText(root: OmmlNode): String = buildString { root.appendTokens(this) }.trim()

    private fun render(node: OmmlNode): Pair<String, Boolean> {
        val children = node.children.map(::render)
        val body = children.joinToString("") { it.first }
        val childrenSupported = children.all { it.second }
        return when (node.name) {
            "oMath", "oMathPara", "e", "num", "den", "sub", "sup", "fName",
            "r", "t", "arg", "lim" ->
                (node.text.toString() + body) to childrenSupported
            "m" -> {
                val rows = node.children.filter { it.name == "mr" }
                val propertiesSupported = node.children.filterNot { it.name == "mr" }
                    .all { render(it).second }
                val columnCounts = rows.map { row -> row.children.count { it.name == "e" } }
                val rectangular = columnCounts.isNotEmpty() &&
                    columnCounts.first() > 0 &&
                    columnCounts.all { it == columnCounts.first() }
                if (!rectangular) {
                    body to false
                } else {
                    val renderedRows = rows.map { row ->
                        val cells = row.children.filter { it.name == "e" }
                        val renderedCells = cells.map(::render)
                        val rowSupported = cells.isNotEmpty() &&
                            row.children.all { it.name == "e" } &&
                            renderedCells.all { it.second }
                        renderedCells.joinToString(" & ") { it.first } to rowSupported
                    }
                    val latex = "\\begin{matrix}" +
                        renderedRows.joinToString(" \\\\ ") { it.first } +
                        "\\end{matrix}"
                    latex to (propertiesSupported && renderedRows.all { it.second })
                }
            }
            "f" -> {
                val numerator = node.children.firstOrNull { it.name == "num" }
                val denominator = node.children.firstOrNull { it.name == "den" }
                if (numerator == null || denominator == null) {
                    (body to false)
                } else {
                    val n = render(numerator)
                    val d = render(denominator)
                    "\\frac{${n.first}}{${d.first}}" to (childrenSupported && n.second && d.second)
                }
            }
            "sSup" -> script(node, "sup")
            "sSub" -> script(node, "sub")
            "sSubSup" -> {
                val base = node.children.firstOrNull { it.name == "e" }
                val sub = node.children.firstOrNull { it.name == "sub" }
                val sup = node.children.firstOrNull { it.name == "sup" }
                if (base == null || sub == null || sup == null) body to false else {
                    val b = render(base); val s = render(sub); val p = render(sup)
                    "${b.first}_{${s.first}}^{${p.first}}" to (b.second && s.second && p.second)
                }
            }
            "rad" -> {
                val expression = node.children.firstOrNull { it.name == "e" }
                val degree = node.children.firstOrNull { it.name == "deg" }
                if (expression == null) body to false else {
                    val e = render(expression)
                    val hiddenDegree = node.children.firstOrNull { it.name == "degHide" }
                        ?.attributes?.get("val") == "1"
                    val d = degree?.let(::render)
                    val latex = if (hiddenDegree || d == null || d.first.isBlank()) {
                        "\\sqrt{${e.first}}"
                    } else "\\sqrt[${d.first}]{${e.first}}"
                    latex to (e.second && (d?.second ?: true))
                }
            }
            "d" -> {
                val expression = node.children.filter { it.name == "e" }.joinToString("") { render(it).first }
                val properties = node.children.firstOrNull { it.name == "dPr" }
                val left = properties?.children?.firstOrNull { it.name == "begChr" }?.attributes?.get("val") ?: "("
                val right = properties?.children?.firstOrNull { it.name == "endChr" }?.attributes?.get("val") ?: ")"
                "${delimiter(left)}${expression}${delimiter(right)}" to childrenSupported
            }
            "nary" -> {
                val properties = node.children.firstOrNull { it.name == "naryPr" }
                val operator = properties?.children?.firstOrNull { it.name == "chr" }?.attributes?.get("val") ?: "∫"
                val lower = node.children.firstOrNull { it.name == "sub" }?.let(::render)
                val upper = node.children.firstOrNull { it.name == "sup" }?.let(::render)
                val expression = node.children.firstOrNull { it.name == "e" }?.let(::render)
                if (expression == null) body to false else {
                    val symbol = when (operator) { "∑" -> "\\sum"; "∏" -> "\\prod"; "∫" -> "\\int"; else -> operator }
                    "$symbol${lower?.let { "_{${it.first}}" } ?: ""}${upper?.let { "^{${it.first}}" } ?: ""}${expression.first}" to
                        (expression.second && (lower?.second ?: true) && (upper?.second ?: true) && operator in setOf("∑", "∏", "∫"))
                }
            }
            "acc" -> {
                val expression = node.children.firstOrNull { it.name == "e" }?.let(::render)
                val accent = node.children.firstOrNull { it.name == "accPr" }?.children?.firstOrNull { it.name == "chr" }?.attributes?.get("val") ?: "ˆ"
                if (expression == null) body to false else {
                    val command = when (accent) { "ˆ", "^" -> "\\hat"; "˜", "~" -> "\\tilde"; "˙" -> "\\dot"; "¨" -> "\\ddot"; else -> "" }
                    if (command.isEmpty()) body to false else "$command{${expression.first}}" to expression.second
                }
            }
            "bar" -> {
                val expression = node.children.firstOrNull { it.name == "e" }?.let(::render)
                val position = node.children.firstOrNull { it.name == "barPr" }
                    ?.children?.firstOrNull { it.name == "pos" }?.attributes?.get("val")
                if (expression == null) body to false else {
                    val command = if (position == "bot") "\\underline" else "\\overline"
                    "$command{${expression.first}}" to expression.second
                }
            }
            "ctrlPr", "rPr", "pPr", "oMathParaPr", "fPr", "radPr", "sSubPr", "sSupPr",
            "sSubSupPr", "dPr", "naryPr", "accPr", "barPr", "begChr", "endChr", "chr",
            "pos", "deg", "degHide", "type", "limLoc", "subHide", "supHide", "grow", "shp",
            "mPr", "baseJc", "plcHide" ->
                body to childrenSupported
            else -> body to false
        }
    }

    private fun script(node: OmmlNode, scriptName: String): Pair<String, Boolean> {
        val base = node.children.firstOrNull { it.name == "e" }
        val value = node.children.firstOrNull { it.name == scriptName }
        if (base == null || value == null) return node.children.joinToString("") { render(it).first } to false
        val b = render(base); val s = render(value)
        val latex = if (scriptName == "sup") {
            "${b.first}^{${s.first}}"
        } else {
            "${b.first}_{${s.first}}"
        }
        return latex to (b.second && s.second)
    }

    private fun delimiter(value: String): String = when (value) {
        "{" -> "\\{"
        "}" -> "\\}"
        "|" -> "|"
        "⟨" -> "\\langle "
        "⟩" -> "\\rangle "
        else -> value
    }

    private fun OmmlNode.appendTokens(target: StringBuilder) {
        if (name == "t") target.append(text)
        children.forEach { it.appendTokens(target) }
    }
}
