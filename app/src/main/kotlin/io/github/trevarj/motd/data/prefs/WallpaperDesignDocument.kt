package io.github.trevarj.motd.data.prefs

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okio.Buffer
import okio.source
import java.io.InputStream
import java.nio.charset.CharacterCodingException

internal const val WALLPAPER_DESIGN_FORMAT = "motd-wallpaper"
internal const val WALLPAPER_DESIGN_EXTENSION = ".motd-wallpaper.json"
internal const val MAX_WALLPAPER_DESIGN_BYTES = 512 * 1024
private const val DESIGN_VERSION = 1

internal data class WallpaperDesignDocument(
    val name: String,
    val pattern: WallpaperPattern,
    val imports: List<ImportedWallpaperIcon> = emptyList(),
)

internal fun WallpaperLibrary.wallpaperDesignDocument(id: String): WallpaperDesignDocument {
    val design = requireNotNull(designs.firstOrNull { it.id == id })
    val referenced = imports.filter { asset -> design.pattern.icons.any { it.assetId == asset.id } }
    return WallpaperDesignDocument(design.name, design.pattern, referenced)
}

@Serializable
private data class WallpaperDesignFile(
    val format: String,
    val version: Int,
    val name: String,
    val pattern: WallpaperPattern,
    val imports: List<WallpaperDesignSvg> = emptyList(),
)

// A local motif label can come from the provider's filename. Only send the digest and artwork.
@Serializable
private data class WallpaperDesignSvg(
    val id: String,
    val svg: String,
)

internal fun encodeWallpaperDesign(document: WallpaperDesignDocument): ByteArray {
    document.validate()
    val file =
        WallpaperDesignFile(
            WALLPAPER_DESIGN_FORMAT,
            DESIGN_VERSION,
            document.name,
            document.pattern,
            document.imports.map { WallpaperDesignSvg(it.id, it.svg) },
        )
    val bytes = wallpaperJson.encodeToString(file).encodeToByteArray(throwOnInvalidSequence = true)
    require(bytes.size <= MAX_WALLPAPER_DESIGN_BYTES)
    return bytes
}

internal fun readWallpaperDesignBytes(input: InputStream): ByteArray {
    val source = input.source()
    val buffer = Buffer()
    while (buffer.size <= MAX_WALLPAPER_DESIGN_BYTES) {
        when (source.read(buffer, MAX_WALLPAPER_DESIGN_BYTES + 1L - buffer.size)) {
            -1L -> {
                return buffer.readByteArray()
            }

            0L -> {
                val byte = input.read()
                if (byte < 0) return buffer.readByteArray()
                buffer.writeByte(byte)
            }
        }
    }
    throw IllegalArgumentException("Wallpaper design exceeds byte limit")
}

internal fun decodeWallpaperDesign(bytes: ByteArray): WallpaperDesignDocument {
    require(bytes.size <= MAX_WALLPAPER_DESIGN_BYTES)
    val text =
        try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (error: CharacterCodingException) {
            throw IllegalArgumentException("Wallpaper design is not UTF-8", error)
        }
    val members = checkDesignStructure(text)
    val tree = wallpaperJson.parseToJsonElement(text)
    // JsonObject collapses duplicate keys, including equivalent escaped spellings.
    require(tree.memberCount() == members)
    val file = decodeWallpaperValue<WallpaperDesignFile>(tree)
    require(file.format == WALLPAPER_DESIGN_FORMAT && file.version == DESIGN_VERSION)
    val assets = file.imports.map { ImportedWallpaperIcon(it.id, "SVG ${it.id.takeLast(8)}", it.svg) }
    return WallpaperDesignDocument(file.name, file.pattern, assets).also { it.validate() }
}

private fun WallpaperDesignDocument.validate() {
    require(isWallpaperName(name) && Charsets.UTF_8.newEncoder().canEncode(name))
    require(pattern.icons.size <= MAX_WALLPAPER_ICONS && imports.size <= pattern.icons.size)
    val ids = HashSet<String>(imports.size)
    for (asset in imports) {
        require(ids.add(asset.id) && pattern.icons.any { it.assetId == asset.id })
    }
    validateWallpaperPattern(pattern, ids)
    imports.forEach { WallpaperSvg.validate(it) }
}

private fun checkDesignStructure(text: String): Int {
    val separatorLimit = MAX_WALLPAPER_ICONS * 9 + 64
    var depth = 0
    var members = 0
    var separators = 0
    var quoted = false
    var escaped = false
    for (char in text) {
        if (quoted) {
            require(char >= ' ')
            when {
                escaped -> escaped = false
                char == '\\' -> escaped = true
                char == '"' -> quoted = false
            }
        } else {
            when (char) {
                '"' -> quoted = true
                '{', '[' -> require(++depth <= 6)
                '}', ']' -> require(--depth >= 0)
                ':' -> members++
                ',' -> require(++separators <= separatorLimit)
            }
        }
    }
    return members
}

private fun JsonElement.memberCount(): Int =
    when (this) {
        is JsonObject -> size + values.sumOf { it.memberCount() }
        is JsonArray -> sumOf { it.memberCount() }
        else -> 0
    }
