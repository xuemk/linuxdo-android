package org.linuxdo.android.ui.html

import android.util.LruCache
import java.net.URI
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.linuxdo.android.Config
import org.linuxdo.android.data.Post
import org.linuxdo.android.data.DiscoursePoll

data class InlineText(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val href: String? = null,
    val emojiUrl: String? = null,
    val isAttachment: Boolean = false,
    val inlineSvg: String? = null,
    val spoilerId: String? = null,
)

sealed interface CookedBlock {
    data class Paragraph(val runs: List<InlineText>) : CookedBlock
    /** [language] 只在需要特殊渲染时标注（目前为 mermaid），普通代码块保持 null。 */
    data class Code(val text: String, val copyText: String? = null, val language: String? = null) : CookedBlock {
        val isMermaid: Boolean get() = language == MERMAID_LANGUAGE

        companion object {
            const val MERMAID_LANGUAGE = "mermaid"
        }
    }
    data class Quote(val blocks: List<CookedBlock>) : CookedBlock
    data class Picture(
        val url: String,
        val description: String,
        val originalUrl: String = url,
        val width: Int = 0,
        val height: Int = 0,
        val svgMarkup: String? = null,
        val linkUrl: String? = null,
    ) : CookedBlock
    data class Video(
        val url: String,
        val posterUrl: String? = null,
        val title: String = "视频",
        val mimeType: String? = null,
        val width: Int = 0,
        val height: Int = 0,
    ) : CookedBlock
    data class Audio(val url: String, val title: String = "音频", val mimeType: String? = null) : CookedBlock
    data class Details(val id: String, val summary: List<InlineText>, val blocks: List<CookedBlock>, val initiallyOpen: Boolean = false) : CookedBlock
    data class Spoiler(val id: String, val blocks: List<CookedBlock>) : CookedBlock
    data class ImageGrid(val pictures: List<Picture>, val columns: Int = 2) : CookedBlock
    data class Table(val rows: List<List<TableCell>>, val columns: Int, val caption: List<InlineText> = emptyList(), val headerRows: Int = 0) : CookedBlock
    data class TableCell(
        val blocks: List<CookedBlock>,
        val column: Int,
        val columnSpan: Int = 1,
        val rowSpan: Int = 1,
        val header: Boolean = false,
    )
    data class Heading(val level: Int, val title: String, val anchor: String) : CookedBlock
    data class Onebox(val url: String, val title: String, val description: String? = null, val posterUrl: String? = null) : CookedBlock
    data class Poll(
        val name: String,
        val title: String,
        val type: String,
        val status: String,
        val results: String,
        val options: List<Option>,
        val userVotes: Set<String>,
        val voters: Int,
    ) : CookedBlock {
        data class Option(val id: String, val title: String, val votes: Int)
    }
    data class ListBlock(val entries: List<List<CookedBlock>>, val start: Int?, val continuation: Boolean = false) : CookedBlock
    data object Divider : CookedBlock
}

/** 分段与屏幕宽度无关，重进页面时可用同一个段号恢复位置。 */
internal fun segmentCookedBlocks(blocks: List<CookedBlock>, budget: Int = 1400): List<List<CookedBlock>> {
    require(budget >= 64)
    fun textCost(text: String): Int = text.length + text.count { it == '\n' } * 30
    fun cut(text: String): List<String> {
        val pieces = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            var end = start
            var weight = 0
            while (end < text.length) {
                val count = Character.charCount(Character.codePointAt(text, end))
                val nextCost = count + if (text[end] == '\n') 30 else 0
                if (end > start && weight + nextCost > budget) break
                weight += nextCost
                end += count
            }
            if (end < text.length) {
                val newline = text.lastIndexOf('\n', end - 1)
                if (newline >= start + (end - start) / 2) end = newline + 1
            }
            pieces += text.substring(start, end)
            start = end
        }
        return pieces.ifEmpty { listOf("") }
    }
    fun cost(block: CookedBlock): Int = when (block) {
        is CookedBlock.Paragraph -> block.runs.sumOf { textCost(it.text).coerceAtLeast(1) }
        // 图表渲染成整块卡片，按媒体计重，不参与按字数切段。
        is CookedBlock.Code -> if (block.isMermaid) budget / 2 else textCost(block.text)
        is CookedBlock.Quote -> block.blocks.sumOf { cost(it) }
        is CookedBlock.Spoiler -> block.blocks.sumOf { cost(it) }.coerceAtLeast(120)
        is CookedBlock.ListBlock -> block.entries.sumOf { entry -> entry.sumOf { cost(it) } }
        is CookedBlock.Picture, is CookedBlock.Video, is CookedBlock.Audio,
        is CookedBlock.ImageGrid, is CookedBlock.Table, is CookedBlock.Poll -> budget / 2
        else -> 120
    }
    fun split(block: CookedBlock): List<CookedBlock> = when (block) {
        is CookedBlock.Paragraph -> {
            val parts = mutableListOf<CookedBlock>()
            var runs = mutableListOf<InlineText>()
            var length = 0
            for (run in block.runs) {
                val pieces = if (run.emojiUrl == null) cut(run.text) else listOf(run.text)
                for (piece in pieces) {
                    val weight = textCost(piece)
                    if (length + weight > budget && runs.isNotEmpty()) {
                        parts += CookedBlock.Paragraph(runs.toList())
                        runs = mutableListOf()
                        length = 0
                    }
                    runs += run.copy(text = piece)
                    length += weight
                }
            }
            if (runs.isNotEmpty()) parts += CookedBlock.Paragraph(runs.toList())
            parts.ifEmpty { listOf(block) }
        }
        is CookedBlock.Code -> if (block.isMermaid) listOf(block) else {
            val pieces = cut(block.text)
            pieces.mapIndexed { index, text ->
                CookedBlock.Code(text, if (index == 0 && pieces.size > 1) block.copyText ?: block.text else block.copyText)
            }
        }
        is CookedBlock.Quote -> segmentCookedBlocks(block.blocks, budget).map { CookedBlock.Quote(it) }
        is CookedBlock.ImageGrid -> block.pictures.chunked(block.columns * 3).map { block.copy(pictures = it) }
        is CookedBlock.Table -> {
            val parts = mutableListOf<CookedBlock>()
            val headers = block.rows.take(block.headerRows).takeIf { rows ->
                rows.withIndex().all { (rowIndex, row) -> row.all { rowIndex + it.rowSpan <= rows.size } }
            }.orEmpty()
            var start = 0
            var spanEnd = 0
            block.rows.forEachIndexed { rowIndex, cells ->
                spanEnd = maxOf(spanEnd, cells.maxOfOrNull { rowIndex + it.rowSpan } ?: rowIndex + 1)
                if (rowIndex + 1 >= maxOf(spanEnd, block.headerRows) && (rowIndex + 1 - start >= 12 || rowIndex == block.rows.lastIndex)) {
                    val rows = block.rows.subList(start, rowIndex + 1)
                    parts += block.copy(
                        rows = if (start == 0) rows else headers + rows,
                        caption = if (start == 0) block.caption else emptyList(),
                        headerRows = if (start == 0) block.headerRows else headers.size,
                    )
                    start = rowIndex + 1
                }
            }
            parts.ifEmpty { listOf(block) }
        }
        is CookedBlock.ListBlock -> {
            val parts = mutableListOf<CookedBlock>()
            var entries = mutableListOf<List<CookedBlock>>()
            var length = 0
            var firstEntry = 0
            block.entries.forEachIndexed { index, entry ->
                val size = entry.sumOf { cost(it) }
                if (size > budget) {
                    if (entries.isNotEmpty()) {
                        parts += CookedBlock.ListBlock(entries.toList(), block.start?.plus(firstEntry))
                        entries = mutableListOf()
                        length = 0
                    }
                    segmentCookedBlocks(entry, budget).forEachIndexed { part, children ->
                        parts += CookedBlock.ListBlock(listOf(children), block.start?.plus(index), continuation = part > 0)
                    }
                    firstEntry = index + 1
                    return@forEachIndexed
                }
                if (entries.isNotEmpty() && (length + size > budget || entries.size >= 6)) {
                    parts += CookedBlock.ListBlock(entries.toList(), block.start?.plus(firstEntry))
                    entries = mutableListOf()
                    length = 0
                    firstEntry = index
                }
                entries += entry
                length += size
            }
            if (entries.isNotEmpty()) parts += CookedBlock.ListBlock(entries, block.start?.plus(firstEntry))
            parts.ifEmpty { listOf(block) }
        }
        else -> listOf(block)
    }
    val result = mutableListOf<List<CookedBlock>>()
    var pending = mutableListOf<CookedBlock>()
    var length = 0
    for (block in blocks.flatMap(::split)) {
        val size = cost(block)
        if (pending.isNotEmpty() && (length + size > budget || pending.size >= 6)) {
            result += pending.toList()
            pending = mutableListOf()
            length = 0
        }
        pending += block
        length += size
    }
    if (pending.isNotEmpty()) result += pending.toList()
    return result.ifEmpty { listOf(emptyList()) }
}

/** Only HTTP(S) links are handed to the image loader or external browser. */
fun contentUrl(value: String): String? = runCatching {
    if (value.isBlank()) return null
    val normalized = value.trim().let { raw ->
        if (raw.startsWith("upload://", ignoreCase = true)) {
            "/uploads/short-url/${raw.substring("upload://".length)}"
        } else raw
    }
    URI(Config.BASE_URL + "/").resolve(normalized).takeIf {
        it.scheme?.lowercase() in setOf("http", "https") && !it.host.isNullOrBlank() && it.userInfo == null
    }?.toASCIIString()?.let(Config::resolveUrlWithCdn)
}.getOrNull()

private val ATTACHMENT_EXTENSIONS = setOf(
    "zip", "7z", "rar", "tar", "gz", "tgz", "bz2", "xz",
    "apk", "apks", "xapk", "ipa", "exe", "msi", "dmg", "pkg", "deb", "rpm",
    "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "txt",
    "json", "xml", "yaml", "yml", "toml", "ini", "conf", "log", "sql",
    "sh", "bat", "ps1", "py", "jar", "iso", "mp3", "flac", "wav", "mp4", "mkv", "mov",
)

private val IMAGE_EXTENSIONS = setOf("png", "apng", "jpg", "jpeg", "webp", "gif", "bmp", "svg", "avif", "heic", "heif")
private val VIDEO_EXTENSIONS = setOf("mp4", "m4v", "mov", "webm", "m3u8")
private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac")

fun isImageLinkUrl(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    val ext = uri.path?.substringAfterLast('.', "")?.lowercase().orEmpty()
    return ext in IMAGE_EXTENSIONS
}

fun isDownloadableAttachmentUrl(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    val path = uri.path?.lowercase().orEmpty()
    if (path.startsWith("/uploads/short-url/") || path.startsWith("/uploads/default/")) {
        val ext = path.substringAfterLast('.', "")
        if (ext !in IMAGE_EXTENSIONS) return true
    }
    val ext = path.substringAfterLast('.', "")
    return ext in ATTACHMENT_EXTENSIONS
}

class CookedParser(private val onUnknown: (String) -> Unit = {}) {
    private val reported = mutableSetOf<String>()
    private var pollModels: List<DiscoursePoll> = emptyList()
    private var pollVotes: Map<String, List<String>> = emptyMap()
    private var headingPrefix = "post"
    private var headingOrdinal = 0
    private var detailsOrdinal = 0
    private var spoilerOrdinal = 0

    fun parse(html: String): List<CookedBlock> = parse(html, emptyList(), emptyMap(), "post")

    private fun parse(
        html: String,
        polls: List<DiscoursePoll>,
        votes: Map<String, List<String>>,
        prefix: String,
    ): List<CookedBlock> {
        pollModels = polls
        pollVotes = votes
        headingPrefix = prefix
        headingOrdinal = 0
        detailsOrdinal = 0
        spoilerOrdinal = 0
        return blocks(Jsoup.parseBodyFragment(html).body().childNodes())
    }

    /** Discourse 的 ```mermaid 围栏：pre 带 data-code-wrap="mermaid"，或内层 code 带 lang-mermaid / language-mermaid。 */
    private fun isMermaidPre(element: Element): Boolean {
        if (element.attr("data-code-wrap").equals(CookedBlock.Code.MERMAID_LANGUAGE, ignoreCase = true)) return true
        val code = element.children().firstOrNull { it.normalName() == "code" } ?: return false
        return code.classNames().any {
            it.equals("lang-mermaid", ignoreCase = true) || it.equals("language-mermaid", ignoreCase = true)
        }
    }

    companion object {
        private const val CONTENT_IMAGES = "img:not(.emoji):not(.avatar)"
        private val BLOCK_SPOILER_TAGS = setOf(
            "div", "p", "section", "article", "blockquote", "figure", "figcaption",
            "aside", "ul", "ol", "pre", "table", "details", "h1", "h2", "h3", "h4", "h5", "h6",
        )
        private val GENERIC_SPOILER_CONTAINERS = setOf(
            "div", "p", "span", "section", "article", "figure", "figcaption",
        )
        private val blockCache = LruCache<String, List<CookedBlock>>(600)

        fun parseCached(html: String, onUnknown: (String) -> Unit = {}): List<CookedBlock> {
            if (html.isBlank()) return emptyList()
            synchronized(blockCache) { blockCache.get(html) }?.let { return it }
            val parsed = CookedParser(onUnknown).parse(html)
            synchronized(blockCache) { blockCache.put(html, parsed) }
            return parsed
        }

        fun parsePostCached(post: Post, onUnknown: (String) -> Unit = {}): List<CookedBlock> {
            if (post.cooked.isBlank()) return emptyList()
            val key = "${post.id}\u0000${post.cooked}\u0000${post.polls}\u0000${post.pollsVotes}"
            synchronized(blockCache) { blockCache.get(key) }?.let { return it }
            val parsed = CookedParser(onUnknown).parse(
                post.cooked,
                post.polls,
                post.pollsVotes,
                "post-${post.id}",
            )
            synchronized(blockCache) { blockCache.put(key, parsed) }
            return parsed
        }

    }

    private fun isLightboxMeta(element: Element): Boolean =
        element.hasClass("meta") ||
            element.hasClass("filename") ||
            element.hasClass("informations")

    /** Emoji and quote-header / badge icons belong inline with the surrounding text. */
    private fun isInsideInlineBadgeOrHeader(element: Element): Boolean =
        element.parents().any { parent ->
            parent.hasClass("badge-category") ||
                parent.hasClass("badge-category__wrapper") ||
                parent.hasClass("badge-category-bg") ||
                parent.hasClass("hashtag-cooked") ||
                parent.hasClass("inline-onebox") ||
                parent.hasClass("mention") ||
                parent.hasClass("mention-group") ||
                (parent.hasClass("title") && parent.parent()?.let { it.normalName() == "aside" && it.hasClass("quote") } == true)
        }

    private fun isInlineImage(element: Element): Boolean {
        if (
            element.hasClass("emoji") ||
            element.hasClass("avatar") ||
            element.hasClass("site-icon") ||
            element.hasClass("onebox-avatar") ||
            element.hasClass("d-icon") ||
            element.hasClass("hashtag-icon") ||
            element.hasClass("category-logo") ||
            isInsideInlineBadgeOrHeader(element)
        ) {
            return true
        }
        val inLightbox = element.parents().any { it.hasClass("lightbox") || it.hasClass("lightbox-wrapper") }
        if (!inLightbox) {
            val w = element.attr("width").trim().removeSuffix("px").toIntOrNull()
            val h = element.attr("height").trim().removeSuffix("px").toIntOrNull()
            if (w in 1..24 && h in 1..24) return true
        }
        return false
    }

    private fun isInlineSvg(svg: Element): Boolean =
        svg.hasClass("d-icon") ||
            svg.hasClass("svg-icon") ||
            svg.hasClass("fa") ||
            svg.hasClass("hashtag-icon") ||
            isInsideInlineBadgeOrHeader(svg)

    private fun isSpoilerElement(element: Element): Boolean =
        element.hasClass("spoiler") ||
            element.hasClass("spoiled") ||
            element.hasClass("spoiler-blurred")

    private fun isBlockSpoilerElement(element: Element): Boolean =
        element.normalName() in BLOCK_SPOILER_TAGS ||
            hasBlockMediaOrContainer(element) ||
            element.select("p, div, ul, ol, pre, blockquote, table, h1, h2, h3, h4, h5, h6").isNotEmpty()

    private fun extractSpoilerChildren(element: Element): List<CookedBlock> {
        val isGenericContainer = element.normalName() in GENERIC_SPOILER_CONTAINERS &&
            !element.hasClass("d-image-grid") &&
            !element.hasClass("lightbox-wrapper") &&
            !element.hasClass("lightbox") &&
            !element.hasClass("onebox") &&
            !element.hasClass("poll") &&
            !element.hasClass("lazy-video-container") &&
            !element.hasClass("video-placeholder-container")
        return if (isGenericContainer) {
            blocks(element.childNodes(), inSpoiler = true)
        } else {
            blocks(listOf(element), inSpoiler = true)
        }
    }

    private fun hasBlockMediaOrContainer(element: Element): Boolean =
        element.select(CONTENT_IMAGES).any { !isInlineImage(it) } ||
            element.select("svg").any { !isInlineSvg(it) } ||
            element.select(
                "iframe, video, audio, details, table, .lazy-video-container, .video-placeholder-container, .d-image-grid, " +
                    "div.spoiler, div.spoiled, div.spoiler-blurred, p.spoiler, p.spoiled, p.spoiler-blurred",
            ).isNotEmpty()

    private fun extractInlineBadgeColor(element: Element): String? {
        val candidates = listOf(element) + element.parents()
        val propRegex = Regex("""--(?:category-badge-color|hashtag-icon-color|category-color)\s*:\s*(#[0-9a-fA-F]{3,8})""")
        for (el in candidates) {
            val style = el.attr("style")
            if (style.isNotBlank()) {
                propRegex.find(style)?.groupValues?.getOrNull(1)?.let { return it }
            }
        }
        return null
    }

    private fun prepareInlineBadgeSvg(svg: Element): String? {
        if (!isInsideInlineBadgeOrHeader(svg)) return null
        val copy = svg.clone()
        copy.select("script, foreignObject, animate, animateTransform, animateMotion, set").remove()
        if (copy.selectFirst("path, circle, rect, polygon, polyline, ellipse") == null) return null
        val fillColor = extractInlineBadgeColor(svg) ?: "#0088CC"
        val rootFill = copy.attr("fill").trim()
        if (rootFill.isEmpty() || rootFill.equals("currentColor", ignoreCase = true)) {
            copy.attr("fill", fillColor)
        }
        copy.select("[fill]").forEach { child ->
            if (child.attr("fill").trim().equals("currentColor", ignoreCase = true)) {
                child.attr("fill", fillColor)
            }
        }
        copy.attr("width", "32")
        copy.attr("height", "32")
        if (copy.attr("viewBox").isBlank()) {
            copy.attr("viewBox", "0 0 32 32")
        }
        return copy.outerHtml()
    }

    private fun resolvePictureUrls(img: Element): Pair<String, String>? {
        val rawSrc = contentUrl(img.attr("src"))
        val dataOrigSrc = contentUrl(img.attr("data-orig-src"))
        val srcsetBest = parseBestSrcsetUrl(img.attr("srcset"))
        val lightboxHref = img.parents()
            .firstOrNull { it.normalName() == "a" && (it.hasClass("lightbox") || it.hasAttr("data-download-href")) }
            ?.let { anchor ->
                contentUrl(anchor.attr("href")) ?: contentUrl(anchor.attr("data-download-href"))
            }
        val linkedImage = img.parents().firstOrNull { it.normalName() == "a" }
            ?.attr("href")?.let(::contentUrl)?.takeIf(::isImageLinkUrl)
        val originalUrl = lightboxHref ?: linkedImage ?: dataOrigSrc ?: srcsetBest ?: rawSrc ?: return null
        val displayUrl = rawSrc ?: srcsetBest ?: dataOrigSrc ?: lightboxHref ?: originalUrl
        return displayUrl to originalUrl
    }

    private fun parseBestSrcsetUrl(srcset: String): String? {
        if (srcset.isBlank()) return null
        var bestUrl: String? = null
        var bestWeight = -1f
        for (rawEntry in srcset.split(",")) {
            val parts = rawEntry.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (parts.isEmpty()) continue
            val candidate = contentUrl(parts[0]) ?: continue
            val descriptor = parts.getOrNull(1)?.lowercase().orEmpty()
            val weight = when {
                descriptor.endsWith("x") -> descriptor.removeSuffix("x").toFloatOrNull()?.times(1000f) ?: 1000f
                descriptor.endsWith("w") -> descriptor.removeSuffix("w").toFloatOrNull() ?: 1000f
                else -> 1000f
            }
            if (weight >= bestWeight) {
                bestWeight = weight
                bestUrl = candidate
            }
        }
        return bestUrl
    }

    private fun pictureLinkOf(element: Element, displayUrl: String, originalUrl: String): String? {
        val anchor = element.parents().firstOrNull { it.normalName() == "a" } ?: return null
        if (anchor.hasClass("lightbox") || anchor.hasAttr("data-download-href") ||
            anchor.hasClass("attachment") || anchor.hasAttr("download")) return null
        return contentUrl(anchor.attr("href"))?.takeUnless {
            it == displayUrl || it == originalUrl || isImageLinkUrl(it)
        }
    }

    private fun pictureBlockOf(img: Element): CookedBlock.Picture? {
        if (isInlineImage(img)) return null
        val urls = resolvePictureUrls(img) ?: return null
        val w = img.attr("width").toIntOrNull()?.takeIf { it > 0 } ?: 0
        val h = img.attr("height").toIntOrNull()?.takeIf { it > 0 } ?: 0
        return CookedBlock.Picture(
            url = urls.first,
            description = img.attr("alt").ifBlank { "帖子图片" },
            originalUrl = urls.second,
            width = w,
            height = h,
            linkUrl = pictureLinkOf(img, urls.first, urls.second),
        )
    }

    private fun svgBlockOf(svg: Element): CookedBlock.Picture? {
        if (isInlineSvg(svg)) return null
        val viewBox = svg.attr("viewBox").trim()
        val wAttr = svg.attr("width").trim().removeSuffix("px").toFloatOrNull()
        val hAttr = svg.attr("height").trim().removeSuffix("px").toFloatOrNull()
        if (viewBox.isEmpty() && wAttr == null && hAttr == null) return null
        val vbParts = viewBox.split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
        val vbW = if (vbParts.size == 4 && vbParts[2] > 0f) vbParts[2] else null
        val vbH = if (vbParts.size == 4 && vbParts[3] > 0f) vbParts[3] else null
        val w = (wAttr?.takeIf { it > 0f } ?: vbW ?: 600f).toInt().coerceAtLeast(1)
        val h = (hAttr?.takeIf { it > 0f } ?: vbH ?: 200f).toInt().coerceAtLeast(1)
        val markup = svg.outerHtml()
        return CookedBlock.Picture(
            url = "inline-svg://${markup.hashCode()}",
            description = svg.attr("aria-label").ifBlank { "SVG 图形" },
            width = w,
            height = h,
            svgMarkup = markup,
            linkUrl = pictureLinkOf(svg, "", ""),
        )
    }

    private fun pollBlockOf(element: Element): CookedBlock.Poll? {
        val name = element.attr("data-poll-name").ifBlank { "poll" }
        val poll = pollModels.firstOrNull { it.name == name }
        val apiOptions = poll?.options.orEmpty()
        val options = if (apiOptions.isNotEmpty()) {
            apiOptions.map { option ->
                CookedBlock.Poll.Option(option.id, Jsoup.parseBodyFragment(option.html).text(), option.votes)
            }
        } else {
            element.select("[data-poll-option-id]").mapNotNull { option ->
                option.attr("data-poll-option-id").takeIf { it.isNotBlank() }?.let { id ->
                    CookedBlock.Poll.Option(id, option.text(), option.attr("data-votes").toIntOrNull() ?: 0)
                }
            }
        }
        if (options.isEmpty()) return null
        val userVotes = pollVotes[name].orEmpty().toSet()
        val title = element.selectFirst(".poll-title")?.text()?.takeIf { it.isNotBlank() }
            ?: poll?.title?.takeIf { it.isNotBlank() }
            ?: element.attr("data-poll-question").ifBlank { "投票" }
        return CookedBlock.Poll(
            name = name,
            title = title,
            type = poll?.type ?: element.attr("data-poll-type").ifBlank { "regular" },
            status = poll?.status ?: element.attr("data-poll-status").ifBlank { "open" },
            results = poll?.results ?: element.attr("data-poll-results").ifBlank { "always" },
            options = options,
            userVotes = userVotes,
            voters = poll?.voters ?: options.sumOf { it.votes },
        )
    }

    private fun oneboxBlockOf(element: Element): CookedBlock? {
        val rawUrl = element.attr("data-onebox-url").ifBlank { element.selectFirst("a[href]")?.attr("href").orEmpty() }
        val url = contentUrl(rawUrl) ?: return null
        val videoUrl = mediaLink(url, VIDEO_EXTENSIONS)
        if (videoUrl != null) {
            return CookedBlock.Video(
                url = videoUrl,
                posterUrl = element.selectFirst("img")?.attr("src")?.let(::contentUrl),
                title = element.selectFirst(".title, .onebox-body h1, .onebox-body h2, .onebox-body h3")
                    ?.text()?.takeIf { it.isNotBlank() } ?: "视频",
            )
        }
        val audioUrl = mediaLink(url, AUDIO_EXTENSIONS)
        if (audioUrl != null) {
            return CookedBlock.Audio(
                url = audioUrl,
                title = element.selectFirst(".title, .onebox-body h1, .onebox-body h2, .onebox-body h3")
                    ?.text()?.takeIf { it.isNotBlank() } ?: "音频",
            )
        }
        val imageUrl = mediaLink(url, IMAGE_EXTENSIONS)
        if (imageUrl != null) {
            return CookedBlock.Picture(
                url = imageUrl,
                originalUrl = imageUrl,
                description = element.selectFirst(".title, .onebox-body h1, .onebox-body h2, .onebox-body h3")
                    ?.text()?.takeIf { it.isNotBlank() } ?: "帖子图片",
            )
        }
        val title = element.selectFirst(".title, .onebox-body h1, .onebox-body h2, .onebox-body h3")
            ?.text()?.takeIf { it.isNotBlank() } ?: runCatching { URI(url).host }.getOrNull().orEmpty()
        val description = element.selectFirst(".description, .onebox-body p")?.text()?.takeIf { it.isNotBlank() }
        return CookedBlock.Onebox(url, title, description)
    }

    private fun mediaLink(value: String, extensions: Set<String>): String? {
        val url = contentUrl(value) ?: return null
        val extension = runCatching { URI(url).path.substringAfterLast('.', "").lowercase() }.getOrDefault("")
        return url.takeIf { extension in extensions }
    }

    private fun lazyVideoOf(element: Element): CookedBlock.Onebox? {
        val provider = element.attr("data-provider-name").lowercase()
        val videoId = element.attr("data-video-id").takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) }
        val fallback = videoId?.let {
            when (provider) {
                "youtube" -> "https://www.youtube.com/watch?v=$it"
                "bilibili" -> "https://www.bilibili.com/video/$it"
                "vimeo" -> "https://vimeo.com/$it"
                "tiktok" -> "https://www.tiktok.com/embed/v2/$it"
                else -> null
            }
        }
        val url = element.selectFirst("a.title-link[href], a[href]")?.attr("href")?.let(::contentUrl)
            ?: fallback ?: return null
        return CookedBlock.Onebox(
            url,
            element.attr("data-video-title").ifBlank { element.selectFirst("a")?.text().orEmpty().ifBlank { "外链视频" } },
            provider.takeIf { it.isNotBlank() }?.let { "$it · 打开视频" },
            element.selectFirst("img")?.attr("src")?.let(::contentUrl),
        )
    }

    private fun tableOf(element: Element, inSpoiler: Boolean = false): CookedBlock.Table {
        val htmlRows = element.select("tr").filter { row ->
            row.parents().firstOrNull { it.normalName() == "table" } === element
        }
        val occupiedUntil = mutableListOf<Int>()
        val rows = htmlRows.mapIndexed { rowIndex, row ->
            var column = 0
            row.children().filter { it.normalName() in setOf("td", "th") }.map { cell ->
                val columnSpan = (cell.attr("colspan").toIntOrNull() ?: 1).coerceIn(1, 32)
                while ((column until column + columnSpan).any { (occupiedUntil.getOrNull(it) ?: 0) > rowIndex }) column++
                val rowSpan = (cell.attr("rowspan").toIntOrNull() ?: 1).let {
                    if (it == 0) htmlRows.size - rowIndex else it.coerceIn(1, htmlRows.size - rowIndex)
                }
                while (occupiedUntil.size < column + columnSpan) occupiedUntil += 0
                for (index in column until column + columnSpan) occupiedUntil[index] = rowIndex + rowSpan
                CookedBlock.TableCell(blocks(cell.childNodes(), inSpoiler), column, columnSpan, rowSpan, cell.normalName() == "th")
                    .also { column += columnSpan }
            }
        }
        val caption = element.children().firstOrNull { it.normalName() == "caption" }
            ?.childNodes()?.flatMap { inline(it, inSpoiler = inSpoiler) }.orEmpty()
        val explicitHeaders = htmlRows.takeWhile { it.parent()?.normalName() == "thead" }.size
        val headerRows = if (explicitHeaders > 0) explicitHeaders
            else if (rows.firstOrNull()?.let { row -> row.isNotEmpty() && row.all { it.header } } == true) 1 else 0
        return CookedBlock.Table(rows, occupiedUntil.size.coerceAtLeast(1), caption, headerRows)
    }

    private fun blocks(nodes: List<Node>, inSpoiler: Boolean = false): List<CookedBlock> {
        val output = mutableListOf<CookedBlock>()
        val pending = mutableListOf<InlineText>()
        fun flush() {
            if (pending.any { it.text.isNotBlank() || it.emojiUrl != null }) output += CookedBlock.Paragraph(pending.toList())
            pending.clear()
        }
        for (node in nodes) {
            val element = node as? Element
            if (element != null && (isLightboxMeta(element) || element.hasClass("quote-controls"))) continue
            if (!inSpoiler && element != null && isSpoilerElement(element) && isBlockSpoilerElement(element)) {
                flush()
                val children = extractSpoilerChildren(element)
                if (children.isNotEmpty()) {
                    val id = "$headingPrefix-spoiler-${spoilerOrdinal++}"
                    output += CookedBlock.Spoiler(id, children)
                }
                continue
            }
            if (element?.hasClass("d-image-grid") == true) {
                flush()
                val pictures = element.select(CONTENT_IMAGES).mapNotNull(::pictureBlockOf)
                if (pictures.isNotEmpty()) {
                    val columns = (element.attr("data-columns").toIntOrNull() ?: if (pictures.size >= 6) 3 else 2).coerceIn(1, 3)
                    output += CookedBlock.ImageGrid(pictures, columns)
                }
                continue
            }
            if (element?.hasClass("lazy-video-container") == true) {
                flush()
                lazyVideoOf(element)?.let(output::add)
                continue
            }
            if (element?.hasClass("video-placeholder-container") == true) {
                flush()
                val url = contentUrl(element.attr("data-video-src").ifBlank { element.attr("data-original-video-src") })
                if (url != null) {
                    output += CookedBlock.Video(
                        url = url,
                        posterUrl = contentUrl(element.attr("data-thumbnail-src").ifBlank { element.attr("data-poster-src") }),
                        title = element.attr("title").ifBlank { "视频" },
                    )
                }
                continue
            }
            if (element?.hasClass("poll") == true) {
                flush()
                pollBlockOf(element)?.let(output::add)
                continue
            }
            if (element?.hasClass("onebox") == true) {
                flush()
                if (element.normalName() == "img") {
                    pictureBlockOf(element)?.let(output::add)
                } else if (
                    element.hasClass("video-onebox") ||
                    element.hasClass("audio-onebox") ||
                    element.select("video, audio, .video-placeholder-container, .lazy-video-container").isNotEmpty()
                ) {
                    output += blocks(element.childNodes(), inSpoiler)
                } else if (element.normalName() != "aside" && element.select(CONTENT_IMAGES).isNotEmpty()) {
                    element.select(CONTENT_IMAGES).mapNotNullTo(output, ::pictureBlockOf)
                } else {
                    oneboxBlockOf(element)?.let(output::add)
                }
                continue
            }
            if (element != null && (element.hasClass("lightbox-wrapper") || element.hasClass("lightbox"))) {
                flush()
                element.select(CONTENT_IMAGES).mapNotNullTo(output, ::pictureBlockOf)
                continue
            }
            when (element?.normalName()) {
                "script", "style", "noscript" -> Unit
                "svg" -> {
                    val pic = svgBlockOf(element)
                    if (pic != null) {
                        flush()
                        output += pic
                    } else {
                        pending += inline(element, inSpoiler = inSpoiler)
                    }
                }
                "iframe" -> {
                    flush()
                    val src = contentUrl(element.attr("src").ifBlank { element.attr("data-src") })
                    if (src != null) {
                        val parsedUri = runCatching { URI(src) }.getOrNull()
                        val host = parsedUri?.host?.removePrefix("www.")?.lowercase().orEmpty()
                        val path = parsedUri?.path?.lowercase().orEmpty()
                        val isMiniApp = (host == Config.HOST || host.endsWith(".${Config.HOST}")) &&
                            (path == "/apps" || path.startsWith("/apps/") ||
                                path == "/apps-sandbox" || path.startsWith("/apps-sandbox/"))
                        val title = element.attr("title").ifBlank {
                            when {
                                isMiniApp -> "L 站轻应用"
                                host.contains("bilibili.com") -> "Bilibili 嵌入视频"
                                host.contains("youtube.com") || host.contains("youtube-nocookie.com") -> "YouTube 嵌入视频"
                                host.contains("vimeo.com") -> "Vimeo 嵌入视频"
                                else -> "嵌入内容 (${host.ifBlank { "点击打开" }})"
                            }
                        }
                        val desc = if (isMiniApp) "点击进入微信小程序模式交互体验" else "点击打开嵌入内容"
                        output += CookedBlock.Onebox(src, title, desc)
                    }
                }
                "video", "audio" -> {
                    flush()
                    val source = if (contentUrl(element.attr("src")) != null) element
                        else element.select("source[src]").firstOrNull { contentUrl(it.attr("src")) != null }
                    val url = source?.attr("src")?.let(::contentUrl)
                        ?: element.selectFirst("a[href]")?.attr("href")?.let(::contentUrl)
                    if (url != null) {
                        val rawType = source?.attr("type")?.substringBefore(';')?.trim()?.lowercase().orEmpty()
                        val ext = runCatching { URI(url).path.substringAfterLast('.', "").lowercase() }.getOrDefault("")
                        val isProgressiveExt = ext in (VIDEO_EXTENSIONS - "m3u8") || ext in AUDIO_EXTENSIONS
                        val mimeType = rawType.takeIf {
                            it.startsWith("audio/") || it.startsWith("video/") ||
                                (!isProgressiveExt && (it == "application/x-mpegurl" || it == "application/vnd.apple.mpegurl" || it == "application/dash+xml"))
                        }
                        val w = element.attr("width").toIntOrNull()?.takeIf { it > 0 } ?: 0
                        val h = element.attr("height").toIntOrNull()?.takeIf { it > 0 } ?: 0
                        output += if (element.normalName() == "audio") CookedBlock.Audio(
                            url, element.attr("title").ifBlank { "音频" }, mimeType,
                        ) else CookedBlock.Video(
                            url = url,
                            posterUrl = contentUrl(element.attr("poster")),
                            title = element.attr("title").ifBlank { "视频" },
                            mimeType = mimeType,
                            width = w,
                            height = h,
                        )
                    }
                }
                "a" -> {
                    val href = mediaLink(element.attr("href"), VIDEO_EXTENSIONS)
                    val audio = mediaLink(element.attr("href"), AUDIO_EXTENSIONS)
                    val image = if (!element.hasClass("attachment") && !element.hasAttr("download")) {
                        mediaLink(element.attr("href"), IMAGE_EXTENSIONS)
                    } else null
                    val innerPictures = element.select(CONTENT_IMAGES).mapNotNull(::pictureBlockOf) +
                        element.select("svg").mapNotNull(::svgBlockOf)
                    val isMediaOrAttachment = href != null || audio != null || image != null ||
                        element.hasClass("attachment") || element.hasAttr("download")
                    if (innerPictures.isNotEmpty() && (element.text().isBlank() || !isMediaOrAttachment)) {
                        flush()
                        output += innerPictures
                        val caption = inline(
                            element.clone().apply { select("$CONTENT_IMAGES, svg").remove() },
                            inSpoiler = inSpoiler,
                        )
                        if (caption.any { it.text.isNotBlank() }) {
                            output += CookedBlock.Paragraph(caption)
                        }
                    } else if (href != null) {
                        flush()
                        output += CookedBlock.Video(href, title = element.text().ifBlank { "播放视频" })
                    } else if (audio != null) {
                        flush()
                        output += CookedBlock.Audio(audio, element.text().ifBlank { "音频" })
                    } else if (image != null) {
                        flush()
                        output += CookedBlock.Picture(url = image, originalUrl = image, description = element.text().ifBlank { "帖子图片" })
                    } else {
                        if ((element.hasClass("badge-category__wrapper") || element.hasClass("hashtag-cooked")) &&
                            pending.lastOrNull()?.let { it.text.lastOrNull()?.isWhitespace() == false || (it.text.isEmpty() && it.emojiUrl != null) } == true
                        ) {
                            pending += InlineText("  ")
                        }
                        pending += inline(element, inSpoiler = inSpoiler)
                    }
                }
                "details" -> {
                    flush()
                    val id = "$headingPrefix-details-${detailsOrdinal++}"
                    val summary = element.children().firstOrNull { it.normalName() == "summary" }
                    output += CookedBlock.Details(
                        id,
                        summary?.childNodes()?.flatMap { inline(it, inSpoiler = inSpoiler) }
                            ?.takeIf { it.any { run -> run.text.isNotBlank() } }
                            ?: listOf(InlineText("展开详情")),
                        blocks(element.childNodes().filterNot { it === summary }, inSpoiler),
                        element.hasAttr("open"),
                    )
                }
                "pre" -> {
                    flush()
                    val language = if (isMermaidPre(element)) CookedBlock.Code.MERMAID_LANGUAGE else null
                    output += CookedBlock.Code(element.wholeText().trimEnd(), language = language)
                }
                "blockquote" -> { flush(); output += CookedBlock.Quote(blocks(element.childNodes(), inSpoiler)) }
                "aside" -> {
                    flush()
                    if (element.hasClass("onebox")) {
                        if (
                            element.hasClass("video-onebox") ||
                            element.hasClass("audio-onebox") ||
                            element.select("video, audio, .video-placeholder-container, .lazy-video-container").isNotEmpty()
                        ) {
                            output += blocks(element.childNodes(), inSpoiler)
                        } else {
                            oneboxBlockOf(element)?.let(output::add)
                        }
                    } else {
                        val children = blocks(element.childNodes(), inSpoiler)
                        output += if (element.hasClass("quote")) listOf(CookedBlock.Quote(children)) else children
                    }
                }
                "ul", "ol" -> {
                    flush()
                    output += CookedBlock.ListBlock(
                        element.children().filter { it.normalName() == "li" }.map { blocks(it.childNodes(), inSpoiler) },
                        if (element.normalName() == "ol") element.attr("start").toIntOrNull() ?: 1 else null,
                    )
                }
                "hr" -> { flush(); output += CookedBlock.Divider }
                "table" -> {
                    flush()
                    output += tableOf(element, inSpoiler)
                }
                "img" -> {
                    if (isInlineImage(element)) pending += inline(element, inSpoiler = inSpoiler)
                    else {
                        flush()
                        val pic = pictureBlockOf(element)
                        if (pic != null) output += pic
                        else pending += InlineText(element.attr("alt"))
                    }
                }
                "h1", "h2", "h3", "h4" -> {
                    flush()
                    val title = element.text().trim()
                    if (title.isNotBlank()) {
                        val anchor = element.id().ifBlank { "$headingPrefix-${headingOrdinal++}" }
                        output += CookedBlock.Heading(element.normalName().last().digitToInt(), title, anchor)
                    }
                }
                "p", "div", "section", "article", "summary", "figure", "figcaption", "h5", "h6" -> {
                    if (element.normalName() == "div" && element.hasClass("mermaid")) {
                        flush()
                        element.wholeText().trim().takeIf { it.isNotEmpty() }?.let { source ->
                            output += CookedBlock.Code(source, language = CookedBlock.Code.MERMAID_LANGUAGE)
                        }
                        continue
                    }
                    if (!inSpoiler && element.normalName() == "p") {
                        val significant = element.childNodes().filterNot { it is TextNode && it.wholeText.isBlank() }
                        val onlySpoiler = significant.singleOrNull() as? Element
                        if (onlySpoiler != null && isSpoilerElement(onlySpoiler)) {
                            flush()
                            val children = extractSpoilerChildren(onlySpoiler)
                            if (children.isNotEmpty()) {
                                val id = "$headingPrefix-spoiler-${spoilerOrdinal++}"
                                output += CookedBlock.Spoiler(id, children)
                            }
                            continue
                        }
                    }
                    flush()
                    output += blocks(element.childNodes(), inSpoiler)
                }
                else -> {
                    if (element != null && hasBlockMediaOrContainer(element)) {
                        flush()
                        output += blocks(element.childNodes(), inSpoiler)
                    } else pending += inline(node, inSpoiler = inSpoiler)
                }
            }
        }
        flush()
        return output
    }

    private fun inline(
        node: Node,
        style: InlineText = InlineText(""),
        inSpoiler: Boolean = false,
    ): List<InlineText> {
        if (node is TextNode) return listOf(style.copy(text = node.text()))
        if (node !is Element) return emptyList()
        if (isLightboxMeta(node) || node.hasClass("quote-controls")) return emptyList()
        val baseStyle = if (!inSpoiler && isSpoilerElement(node) && style.spoilerId == null) {
            style.copy(spoilerId = "$headingPrefix-spoiler-${spoilerOrdinal++}")
        } else {
            style
        }
        val updated = when (node.normalName()) {
            "script", "style", "noscript" -> return emptyList()
            "br" -> return listOf(baseStyle.copy(text = "\n"))
            "strong", "b" -> baseStyle.copy(bold = true)
            "em", "i" -> baseStyle.copy(italic = true)
            "code" -> baseStyle.copy(code = true)
            "a" -> {
                val resolvedHref = contentUrl(node.attr("href"))
                val attachment = node.hasClass("attachment") ||
                    node.hasAttr("download") ||
                    (resolvedHref != null && isDownloadableAttachmentUrl(resolvedHref))
                baseStyle.copy(href = resolvedHref, isAttachment = baseStyle.isAttachment || attachment)
            }
            "svg" -> {
                val svgMarkup = prepareInlineBadgeSvg(node) ?: return emptyList()
                return listOf(
                    baseStyle.copy(text = "", emojiUrl = "inline-svg://${svgMarkup.hashCode()}", inlineSvg = svgMarkup),
                    baseStyle.copy(text = " "),
                )
            }
            "img" -> {
                val imgUrl = contentUrl(node.attr("src"))
                return if (imgUrl != null && isInsideInlineBadgeOrHeader(node)) {
                    listOf(
                        baseStyle.copy(text = node.attr("alt"), emojiUrl = imgUrl),
                        baseStyle.copy(text = " "),
                    )
                } else {
                    listOf(baseStyle.copy(text = node.attr("alt"), emojiUrl = imgUrl))
                }
            }
            "span", "s", "del", "u", "small", "sup", "sub", "mark", "kbd" -> baseStyle
            else -> {
                if (reported.add(node.normalName())) onUnknown(node.normalName())
                baseStyle
            }
        }
        return node.childNodes().flatMap { inline(it, updated, inSpoiler) }
    }
}
