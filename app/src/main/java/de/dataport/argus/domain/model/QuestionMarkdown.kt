package de.dataport.argus.domain.model

internal const val MAX_QUESTION_MARKDOWN_LENGTH = 64 * 1024

internal val inlineQuestionImageTypes = setOf("image/jpeg", "image/png", "image/webp")

internal sealed interface QuestionMarkdownPart {
    data class Text(val value: String) : QuestionMarkdownPart
    data class Bold(val value: String) : QuestionMarkdownPart
    data class Italic(val value: String) : QuestionMarkdownPart
    data class Image(val alt: String, val archivePath: String, val media: PackageMedia) :
        QuestionMarkdownPart
    data class Warning(val value: String) : QuestionMarkdownPart
}

internal sealed interface QuestionMarkdownBlock {
    data class Paragraph(val parts: List<QuestionMarkdownPart>) : QuestionMarkdownBlock
    data class UnorderedList(val items: List<List<QuestionMarkdownPart>>) : QuestionMarkdownBlock
}

internal data class QuestionMarkdownDocument(
    val blocks: List<QuestionMarkdownBlock>,
    val issues: List<String>
)

private val imagePattern = Regex("""!\[([^\]\r\n]*)\]\(([^)\r\n]*)\)""")
private val boldPattern = Regex("""\*\*([^*\r\n]+)\*\*""")
private val italicPattern = Regex("""\*([^*\r\n]+)\*""")
private val htmlPattern = Regex("""<\s*/?\s*[A-Za-z][^>]*>""")
private val externalUrlPattern = Regex("""(?i)\b(?:https?|ftp)://""")
private const val PACKAGE_PREFIX = "package://"

internal fun questionMarkdownIssues(
    value: String,
    packagedMedia: List<PackageMedia>
): List<String> {
    if (value.length > MAX_QUESTION_MARKDOWN_LENGTH) {
        return listOf("Der Fragetext überschreitet die zulässige Größe von 64 KB.")
    }
    val issues = mutableListOf<String>()
    if (htmlPattern.containsMatchIn(value)) {
        issues += "HTML ist in Fragetexten nicht zulässig."
    }
    if (externalUrlPattern.containsMatchIn(value)) {
        issues += "Externe URLs sind in Fragetexten nicht zulässig."
    }
    imagePattern.findAll(value).forEach { match ->
        val destination = match.groupValues[2]
        if (!destination.startsWith(PACKAGE_PREFIX)) {
            issues += "Bildreferenz \"$destination\" ist ungültig; nur package://-Referenzen sind zulässig."
            return@forEach
        }
        val archivePath = destination.removePrefix(PACKAGE_PREFIX)
        val candidates = packagedMedia.filter { it.archivePath == archivePath }
        when {
            candidates.isEmpty() ->
                issues += "Bildreferenz \"$destination\" verweist auf keine Mediendatei im Paket."
            candidates.size > 1 ->
                issues += "Bildreferenz \"$destination\" ist im Paket nicht eindeutig."
            candidates.single().mediaType !in inlineQuestionImageTypes ->
                issues += "Bildreferenz \"$destination\" verwendet ein nicht unterstütztes Format."
        }
    }
    return issues.distinct()
}

internal fun parseQuestionMarkdown(
    value: String,
    packagedMedia: List<PackageMedia>
): QuestionMarkdownDocument {
    val issues = questionMarkdownIssues(value, packagedMedia)
    val bounded = if (value.length > MAX_QUESTION_MARKDOWN_LENGTH) {
        value.take(MAX_QUESTION_MARKDOWN_LENGTH)
    } else {
        value
    }
    val blocks = mutableListOf<QuestionMarkdownBlock>()
    val lines = bounded.replace("\r\n", "\n").replace('\r', '\n').lines()
    var index = 0
    while (index < lines.size) {
        if (lines[index].isBlank()) {
            index++
            continue
        }
        if (lines[index].startsWith("- ")) {
            val items = mutableListOf<List<QuestionMarkdownPart>>()
            while (index < lines.size && lines[index].startsWith("- ")) {
                items += parseInlineMarkdown(lines[index].removePrefix("- "), packagedMedia)
                index++
            }
            blocks += QuestionMarkdownBlock.UnorderedList(items)
            continue
        }
        val paragraph = mutableListOf<String>()
        while (index < lines.size && lines[index].isNotBlank() &&
            !lines[index].startsWith("- ")
        ) {
            paragraph += lines[index]
            index++
        }
        val joined = buildList<QuestionMarkdownPart> {
            paragraph.forEachIndexed { lineIndex, line ->
                if (lineIndex > 0) add(QuestionMarkdownPart.Text("\n"))
                addAll(parseInlineMarkdown(line, packagedMedia))
            }
        }
        blocks += QuestionMarkdownBlock.Paragraph(joined)
    }
    if (value.length > MAX_QUESTION_MARKDOWN_LENGTH) {
        blocks += QuestionMarkdownBlock.Paragraph(
            listOf(QuestionMarkdownPart.Warning("Der Fragetext wurde nach 64 KB sicher begrenzt."))
        )
    }
    return QuestionMarkdownDocument(blocks, issues)
}

private fun parseInlineMarkdown(
    line: String,
    packagedMedia: List<PackageMedia>
): List<QuestionMarkdownPart> {
    val parts = mutableListOf<QuestionMarkdownPart>()
    var cursor = 0
    while (cursor < line.length) {
        val next = listOfNotNull(
            imagePattern.find(line, cursor)?.let { it to 0 },
            boldPattern.find(line, cursor)?.let { it to 1 },
            italicPattern.find(line, cursor)?.let { it to 2 }
        ).minWithOrNull(compareBy<Pair<MatchResult, Int>> { it.first.range.first }.thenBy { it.second })
            ?: run {
                parts += QuestionMarkdownPart.Text(line.substring(cursor))
                break
            }
        val match = next.first
        if (match.range.first > cursor) {
            parts += QuestionMarkdownPart.Text(line.substring(cursor, match.range.first))
        }
        when (next.second) {
            0 -> parts += parseImagePart(match, packagedMedia)
            1 -> parts += QuestionMarkdownPart.Bold(match.groupValues[1])
            2 -> parts += QuestionMarkdownPart.Italic(match.groupValues[1])
        }
        cursor = match.range.last + 1
    }
    return parts
}

private fun parseImagePart(
    match: MatchResult,
    packagedMedia: List<PackageMedia>
): QuestionMarkdownPart {
    val alt = match.groupValues[1].ifBlank { "Eingebettetes Bild" }
    val destination = match.groupValues[2]
    if (!destination.startsWith(PACKAGE_PREFIX)) {
        return QuestionMarkdownPart.Warning(
            "Bild „$alt“ kann nicht angezeigt werden: nur package://-Referenzen sind zulässig."
        )
    }
    val archivePath = destination.removePrefix(PACKAGE_PREFIX)
    val candidates = packagedMedia.filter { it.archivePath == archivePath }
    if (candidates.isEmpty()) {
        return QuestionMarkdownPart.Warning(
            "Bild „$alt“ fehlt im Paket ($archivePath)."
        )
    }
    if (candidates.size > 1) {
        return QuestionMarkdownPart.Warning(
            "Bild „$alt“ ist im Paket nicht eindeutig."
        )
    }
    val media = candidates.single()
    if (media.mediaType !in inlineQuestionImageTypes) {
        return QuestionMarkdownPart.Warning(
            "Bild „$alt“ kann inline nicht angezeigt werden (${media.mediaType})."
        )
    }
    return QuestionMarkdownPart.Image(alt, archivePath, media)
}
