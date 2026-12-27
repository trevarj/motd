package io.github.trevarj.motd.data.repo

/** Small bounded HTML-head scanner. It never interprets body markup or executes page content. */
internal object LinkPreviewHtmlScanner {
    private const val MAX_TAG_CHARS = 16 * 1024
    private const val MAX_ATTRIBUTE_CHARS = 8 * 1024
    private const val MAX_ATTRIBUTES = 64
    private const val MAX_TITLE_CHARS = 8 * 1024
    private const val MAX_VALUES_PER_KEY = 8
    private val METADATA_KEYS =
        setOf(
            "og:title",
            "og:description",
            "og:image",
            "og:image:url",
            "og:image:secure_url",
            "og:type",
            "og:video",
            "twitter:title",
            "twitter:description",
            "twitter:image",
            "twitter:image:src",
            "twitter:player",
            "twitter:card",
            "description",
        )
    private val ITEM_PROPERTIES = setOf("name", "headline", "description", "image")

    fun scan(html: String): Head = Head().apply { advance(html) }

    class Head {
        private val values = mutableMapOf<String, MutableList<String>>()
        private var cursor = 0
        private var tagStart = -1
        private var quote: Char? = null
        private var comment = false
        private var rawEnd: String? = null
        private var rawStart = 0
        var charset: String? = null
            private set
        var complete = false
            private set

        operator fun get(name: String): List<String> = values[name].orEmpty()

        fun advance(html: CharSequence) {
            while (!complete && cursor < html.length) {
                if (comment) {
                    val end = html.indexOf("-->", cursor)
                    if (end < 0) {
                        cursor = maxOf(cursor, html.length - 2)
                        return
                    }
                    comment = false
                    cursor = end + 3
                    continue
                }
                val closingTag = rawEnd
                if (closingTag != null) {
                    val close = html.indexOf(closingTag, cursor, ignoreCase = true)
                    if (close < 0 || close + closingTag.length == html.length) {
                        cursor = maxOf(cursor, html.length - closingTag.length)
                        return
                    }
                    if (!html[close + closingTag.length].isTagDelimiter()) {
                        cursor = close + closingTag.length
                        continue
                    }
                    if (closingTag == "</title") {
                        val title = html.substring(rawStart, minOf(close, rawStart + MAX_TITLE_CHARS))
                        if ('<' !in title) add("title", title)
                    }
                    rawEnd = null
                    cursor = close
                }
                if (tagStart < 0) {
                    val start = html.indexOf('<', cursor)
                    if (start < 0 || html.length - start < 4) {
                        cursor = if (start < 0) html.length else start
                        return
                    }
                    if (html.startsWith("<!--", start)) {
                        comment = true
                        cursor = start + 4
                        continue
                    }
                    tagStart = start
                    cursor = start + 1
                }
                while (cursor < html.length) {
                    val char = html[cursor++]
                    when {
                        quote != null -> {
                            if (char == quote) quote = null
                        }

                        char == '"' || char == '\'' -> {
                            quote = char
                        }

                        char == '>' -> {
                            processTag(html, tagStart, cursor - 1)
                            tagStart = -1
                            break
                        }
                    }
                }
            }
        }

        private fun processTag(
            html: CharSequence,
            start: Int,
            end: Int,
        ) {
            val closing = html[start + 1] == '/'
            val nameStart = start + if (closing) 2 else 1
            var nameEnd = nameStart
            while (nameEnd < end && html[nameEnd].isLetterOrDigit()) nameEnd++
            if (!html[nameEnd].isTagDelimiter() || nameEnd - nameStart > 6) return
            val name = html.substring(nameStart, nameEnd).lowercase()
            if (closing) {
                if (name == "head") complete = true
                return
            }
            when (name) {
                "body" -> {
                    complete = true
                }

                "script", "style", "title" -> {
                    rawEnd = "</$name"
                    rawStart = end + 1
                }

                "meta", "link" -> {
                    if (end - start < MAX_TAG_CHARS) readFields(name, attributes(html, nameEnd, end))
                }
            }
        }

        private fun readFields(
            name: String,
            attributes: Map<String, String>,
        ) {
            if (name == "meta") {
                charset = charset ?: attributes["charset"]?.trim()?.takeIf(String::isNotEmpty)
                if (charset == null && attributes["http-equiv"].equals("content-type", ignoreCase = true)) {
                    val content = attributes["content"].orEmpty()
                    val marker = content.indexOf("charset=", ignoreCase = true)
                    if (marker >= 0) charset = content.substring(marker + 8).substringBefore(';').trim('"', '\'', ' ')
                }
                val key = attributes["property"]?.trim()?.lowercase()?.takeIf { it in METADATA_KEYS } ?: attributes["name"]?.trim()?.lowercase()
                if (key != null && key in METADATA_KEYS) add(key, attributes["content"])
            } else if (attributes["rel"]?.tokens()?.any { it.equals("image_src", ignoreCase = true) } == true) {
                add("image_src", attributes["href"])
            }
            val properties = attributes["itemprop"] ?: return
            for (token in properties.tokens()) {
                val property = token.lowercase()
                if (property !in ITEM_PROPERTIES) continue
                if (name == "meta") {
                    add("itemprop:$property", attributes["content"])
                } else if (property == "image") {
                    add("itemprop:image", attributes["href"])
                }
            }
        }

        private fun add(
            key: String,
            value: String?,
        ) {
            if (value.isNullOrBlank()) return
            val candidates = values.getOrPut(key) { mutableListOf() }
            if (candidates.size < MAX_VALUES_PER_KEY) candidates += value
        }
    }

    private fun String.tokens(): Sequence<String> = splitToSequence(' ', '\t', '\r', '\n', '\u000C')

    private fun Char.isTagDelimiter(): Boolean = isWhitespace() || this == '>' || this == '/'

    private fun attributes(
        html: CharSequence,
        start: Int,
        end: Int,
    ): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        var cursor = start
        while (cursor < end && result.size < MAX_ATTRIBUTES) {
            while (cursor < end && (html[cursor].isWhitespace() || html[cursor] == '/')) cursor++
            val nameStart = cursor
            while (cursor < end && isAttributeNameChar(html[cursor])) cursor++
            if (cursor == nameStart) {
                cursor++
                continue
            }
            val name = html.substring(nameStart, minOf(cursor, nameStart + MAX_ATTRIBUTE_CHARS)).lowercase()
            while (cursor < end && html[cursor].isWhitespace()) cursor++
            if (cursor >= end || html[cursor] != '=') continue
            cursor++
            while (cursor < end && html[cursor].isWhitespace()) cursor++
            if (cursor >= end) break
            val quote = html[cursor].takeIf { it == '"' || it == '\'' }
            if (quote != null) cursor++
            val valueStart = cursor
            val valueLimit = minOf(end, valueStart + MAX_ATTRIBUTE_CHARS)
            if (quote != null) {
                while (cursor < valueLimit && html[cursor] != quote) cursor++
            } else {
                while (cursor < valueLimit && isUnquotedValueChar(html[cursor])) cursor++
            }
            result.putIfAbsent(name, html.substring(valueStart, cursor))
            if (cursor == valueLimit && cursor < end) break
            if (quote != null && cursor < end && html[cursor] == quote) cursor++
        }
        return result
    }

    private fun isAttributeNameChar(char: Char): Boolean = !char.isWhitespace() && char != '=' && char != '>' && char != '/' && char != '"' && char != '\'' && char != '<'

    private fun isUnquotedValueChar(char: Char): Boolean = !char.isWhitespace() && char != '"' && char != '\'' && char != '`' && char != '<' && char != '>'
}
