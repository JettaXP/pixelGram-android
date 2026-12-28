package com.pixelgram.android.feature.chat

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import com.pixelgram.android.settings.ChatVariable
import com.pixelgram.android.settings.ChatVariables
import org.drinkless.tdlib.TdApi

enum class Format { Bold, Italic, Underline, Strike, Mono, Code, Spoiler, Quote, Link, Date }

@Immutable
data class VariableSpan(val start: Int, val end: Int, val replacement: String, val mono: Boolean)

@Immutable
data class RichDraft(
    val value: TextFieldValue = TextFieldValue(),
    val entities: List<TdApi.TextEntity> = emptyList(),
    val variables: List<VariableSpan> = emptyList(),
) {
    val text: String get() = value.text

    fun edit(next: TextFieldValue): RichDraft {
        val old = value.text
        val new = next.text
        if (old == new) return copy(value = next)
        var prefix = 0
        val limit = minOf(old.length, new.length)
        while (prefix < limit && old[prefix] == new[prefix]) prefix++
        var suffix = 0
        while (suffix < limit - prefix && old[old.length - 1 - suffix] == new[new.length - 1 - suffix]) suffix++
        val removedEnd = old.length - suffix
        val delta = new.length - old.length
        val moved = entities.mapNotNull { e ->
            val start = e.offset
            val end = e.offset + e.length
            val newStart = when {
                start < prefix -> start
                start >= removedEnd -> start + delta
                else -> prefix
            }.coerceIn(0, new.length)
            val newEnd = when {
                end <= prefix -> end
                end >= removedEnd -> end + delta
                else -> prefix
            }.coerceIn(newStart, new.length)
            if (newEnd <= newStart) null else TdApi.TextEntity(newStart, newEnd - newStart, e.type)
        }
        val kept = variables.mapNotNull { span ->
            when {
                span.end <= prefix -> span
                span.start >= removedEnd -> span.copy(start = span.start + delta, end = span.end + delta)
                else -> null
            }
        }
        return RichDraft(next, moved, kept)
    }

    internal fun variableQuery(settings: ChatVariables): TextRange? {
        if (!value.selection.collapsed || settings.entries.isEmpty()) return null
        val cursor = value.selection.start
        var start = text.lastIndexOf(settings.trigger, cursor - settings.trigger.length)
        while (start > 0 && !text[start - 1].isWhitespace()) start = text.lastIndexOf(settings.trigger, start - 1)
        if (start < 0) return null
        if (variables.any { it.start < cursor && it.end > start }) return null
        if (entities.any { it.type is TdApi.TextEntityTypeCustomEmoji && it.offset < cursor && it.offset + it.length > start }) return null
        return TextRange(start, cursor)
    }

    internal fun insertVariable(range: TextRange, trigger: String, entry: ChatVariable): RichDraft {
        val token = trigger + entry.name
        val tail = text.substring(range.end)
        val space = if (tail.isEmpty() || !tail.first().isWhitespace() && tail.first() !in ".,!?;:)") " " else ""
        val end = range.start + token.length
        val next = text.substring(0, range.start) + token + space + tail
        val updated = edit(TextFieldValue(next, TextRange(end + space.length)))
        val span = VariableSpan(range.start, end, entry.text, entry.mono)
        return updated.copy(variables = (updated.variables + span).sortedBy { it.start })
    }

    internal fun expanded(limit: Int): RichDraft? {
        if (variables.isEmpty()) return takeIf { text.trim().length <= limit }
        val length = text.length.toLong() + variables.sumOf { it.replacement.length.toLong() - (it.end - it.start) }
        if (length > limit.toLong() + text.length) return null
        val result = StringBuilder()
        val markup = mutableListOf<TdApi.TextEntity>()
        var cursor = 0
        for (span in variables) {
            result.append(text, cursor, span.start)
            val offset = result.length
            result.append(span.replacement)
            if (span.mono) markup += TdApi.TextEntity(offset, span.replacement.length, TdApi.TextEntityTypeCode())
            cursor = span.end
        }
        result.append(text, cursor, text.length)
        if (result.trim().length > limit) return null
        for (entity in entities) {
            val end = entity.offset + entity.length
            var mappedStart = entity.offset
            var shift = 0
            for (span in variables) {
                if (span.start >= end) break
                val delta = span.replacement.length - (span.end - span.start)
                if (span.end <= entity.offset) {
                    mappedStart += delta
                } else if (span.mono || span.start < entity.offset || span.end > end) {
                    val mappedEnd = span.start + shift
                    if (mappedStart < mappedEnd) markup += TdApi.TextEntity(mappedStart, mappedEnd - mappedStart, entity.type)
                    mappedStart = mappedEnd + span.replacement.length
                }
                shift += delta
            }
            if (mappedStart < end + shift) markup += TdApi.TextEntity(mappedStart, end + shift - mappedStart, entity.type)
        }
        return of(result.toString(), markup.sortedBy { it.offset })
    }

    fun has(format: Format, range: TextRange = value.selection): Boolean {
        val start = range.min.coerceIn(0, text.length)
        val end = range.max.coerceIn(start, text.length)
        if (start == end) return false
        return entities.any { it.matches(format) && it.offset <= start && it.offset + it.length >= end }
    }

    fun hasFormatting(markdown: Boolean, range: TextRange = value.selection): Boolean {
        val start = if (range.collapsed) 0 else range.min.coerceIn(0, text.length)
        val end = if (range.collapsed) text.length else range.max.coerceIn(start, text.length)
        if (start == end) return false
        if (entities.any { it.type !is TdApi.TextEntityTypeCustomEmoji && it.length > 0 && it.offset + it.length > start && it.offset < end }) {
            return true
        }
        if (!markdown) return false
        val slice = text.substring(start, end)
        return MarkdownPatterns.any { it.containsMatchIn(slice) }
    }

    fun toggle(format: Format, url: String? = null, range: TextRange = value.selection): RichDraft {
        if (range.collapsed) return this
        val start = range.min.coerceIn(0, value.text.length)
        val end = range.max.coerceIn(start, value.text.length)
        if (start == end) return this
        val active = has(format, TextRange(start, end))
        val rest = mutableListOf<TdApi.TextEntity>()
        for (e in entities) {
            if (!e.matches(format)) {
                rest += e
                continue
            }
            val s = e.offset
            val t = e.offset + e.length
            if (t <= start || s >= end) {
                rest += e
                continue
            }
            if (s < start) rest += TdApi.TextEntity(s, start - s, e.type)
            if (t > end) rest += TdApi.TextEntity(end, t - end, e.type)
        }
        if (!active) rest += TdApi.TextEntity(start, end - start, format.type(url))
        return copy(entities = rest.sortedBy { it.offset })
    }

    fun clearFormatting(markdown: Boolean = false, range: TextRange = value.selection): RichDraft {
        val start = if (range.collapsed) 0 else range.min.coerceIn(0, value.text.length)
        val end = if (range.collapsed) value.text.length else range.max.coerceIn(start, value.text.length)
        if (start == end) return this
        val clearedEntities = entities.flatMap { e ->
            if (e.type is TdApi.TextEntityTypeCustomEmoji || e.length <= 0 || e.offset + e.length <= start || e.offset >= end) {
                listOf(e)
            } else {
                buildList {
                    if (e.offset < start) add(TdApi.TextEntity(e.offset, start - e.offset, e.type))
                    if (e.offset + e.length > end) add(TdApi.TextEntity(end, e.offset + e.length - end, e.type))
                }
            }
        }
        val base = copy(entities = clearedEntities)
        if (!markdown) return base
        val slice = value.text.substring(start, end)
        val stripped = stripMarkdown(slice)
        if (stripped == slice) return base
        val newText = value.text.replaceRange(start, end, stripped)
        val newSelection = if (range.collapsed) {
            TextRange(value.selection.start.coerceIn(0, newText.length))
        } else {
            TextRange(start, start + stripped.length)
        }
        return base.edit(TextFieldValue(newText, newSelection))
    }

    fun insert(piece: String, entity: TdApi.TextEntityType? = null): RichDraft {
        val sel = value.selection
        val newText = value.text.replaceRange(sel.min, sel.max, piece)
        val next = edit(TextFieldValue(newText, TextRange(sel.min + piece.length)))
        return if (entity == null) next else next.copy(entities = (next.entities + TdApi.TextEntity(sel.min, piece.length, entity)).sortedBy { it.offset })
    }

    fun formatted(): TdApi.FormattedText {
        val raw = value.text
        val lead = raw.length - raw.trimStart().length
        val body = raw.trim()
        val list = entities.mapNotNull { e ->
            val s = (e.offset - lead).coerceIn(0, body.length)
            val t = (e.offset + e.length - lead).coerceIn(0, body.length)
            if (t <= s) null else TdApi.TextEntity(s, t - s, e.type)
        }
        return TdApi.FormattedText(body, list.toTypedArray())
    }

    companion object {
        fun of(text: String, entities: List<TdApi.TextEntity>): RichDraft = RichDraft(TextFieldValue(text, TextRange(text.length)), entities)
    }
}

private val MarkdownPatterns = listOf(
    Regex("```([\\s\\S]+?)```"),
    Regex("`([^`\\n]+)`"),
    Regex("\\*\\*([^*\\n]+)\\*\\*"),
    Regex("__([^_\\n]+)__"),
    Regex("~~([^~\\n]+)~~"),
    Regex("\\|\\|([^|\\n]+)\\|\\|"),
    Regex("\\[([^\\]\\n]+)]\\([^)\\s]+\\)"),
)

private fun stripMarkdown(input: String): String {
    var current = input
    while (true) {
        var next = current
        for (pattern in MarkdownPatterns) {
            next = pattern.replace(next) { it.groupValues[1] }
        }
        if (next == current) return current
        current = next
    }
}

private fun TdApi.TextEntity.matches(format: Format): Boolean = when (format) {
    Format.Bold -> type is TdApi.TextEntityTypeBold
    Format.Italic -> type is TdApi.TextEntityTypeItalic
    Format.Underline -> type is TdApi.TextEntityTypeUnderline
    Format.Strike -> type is TdApi.TextEntityTypeStrikethrough
    Format.Mono -> type is TdApi.TextEntityTypeCode
    Format.Code -> type is TdApi.TextEntityTypePre || type is TdApi.TextEntityTypePreCode
    Format.Date -> type is TdApi.TextEntityTypeDateTime
    Format.Spoiler -> type is TdApi.TextEntityTypeSpoiler
    Format.Quote -> type is TdApi.TextEntityTypeBlockQuote
    Format.Link -> type is TdApi.TextEntityTypeTextUrl
}

private fun Format.type(url: String?): TdApi.TextEntityType = when (this) {
    Format.Bold -> TdApi.TextEntityTypeBold()
    Format.Italic -> TdApi.TextEntityTypeItalic()
    Format.Underline -> TdApi.TextEntityTypeUnderline()
    Format.Strike -> TdApi.TextEntityTypeStrikethrough()
    Format.Mono -> TdApi.TextEntityTypeCode()
    Format.Code -> TdApi.TextEntityTypePre()
    Format.Date -> TdApi.TextEntityTypeDateTime((url?.toIntOrNull() ?: 0), null)
    Format.Spoiler -> TdApi.TextEntityTypeSpoiler()
    Format.Quote -> TdApi.TextEntityTypeBlockQuote()
    Format.Link -> TdApi.TextEntityTypeTextUrl(url.orEmpty())
}

class DraftStyles(
    private val entities: List<TdApi.TextEntity>,
    private val accent: Color,
    private val content: Color,
    private val ghost: String? = null,
    private val ghostColor: Color = Color.Gray,
    private val settled: IntRange? = null,
    private val settledColor: Color = Color.Unspecified,
    private val variables: List<VariableSpan> = emptyList(),
    private val reserveEquals: Boolean = false,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val styled = buildAnnotatedString {
            append(text)
            for (e in entities) {
                val start = e.offset.coerceIn(0, text.length)
                val end = (e.offset + e.length).coerceIn(start, text.length)
                if (start == end) continue
                val style = when (e.type) {
                    is TdApi.TextEntityTypeBold -> SpanStyle(fontWeight = FontWeight.Bold)
                    is TdApi.TextEntityTypeItalic -> SpanStyle(fontStyle = FontStyle.Italic)
                    is TdApi.TextEntityTypeUnderline -> SpanStyle(textDecoration = TextDecoration.Underline)
                    is TdApi.TextEntityTypeCode, is TdApi.TextEntityTypePre, is TdApi.TextEntityTypePreCode -> SpanStyle(fontFamily = FontFamily.Monospace, background = content.copy(alpha = 0.1f))
                    is TdApi.TextEntityTypeDateTime -> SpanStyle(color = accent, textDecoration = TextDecoration.Underline)
                    is TdApi.TextEntityTypeSpoiler -> SpanStyle(background = content.copy(alpha = 0.22f))
                    is TdApi.TextEntityTypeBlockQuote -> SpanStyle(background = accent.copy(alpha = 0.14f), color = accent)
                    is TdApi.TextEntityTypeTextUrl -> SpanStyle(color = accent, textDecoration = TextDecoration.Underline)
                    is TdApi.TextEntityTypeCustomEmoji -> SpanStyle(color = Color.Transparent, fontSize = androidx.compose.ui.unit.TextUnit(1.25f, androidx.compose.ui.unit.TextUnitType.Em))
                    else -> null
                }
                if (style != null) addStyle(style, start, end)
            }
            for (span in variables) {
                if (span.end <= text.length) addStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold), span.start, span.end)
            }
            settled?.let { range ->
                val start = range.first.coerceIn(0, text.length)
                val end = (range.last + 1).coerceIn(start, text.length)
                if (start < end) addStyle(SpanStyle(color = settledColor), start, end)
            }
            if (!ghost.isNullOrEmpty()) {
                if (reserveEquals) withStyle(SpanStyle(color = Color.Transparent)) { append('=') }
                withStyle(SpanStyle(color = ghostColor)) { append(ghost) }
            }
        }
        if (ghost.isNullOrEmpty()) return TransformedText(styled, OffsetMapping.Identity)
        val length = text.length
        return TransformedText(
            styled,
            object : OffsetMapping {
                override fun originalToTransformed(offset: Int) = offset
                override fun transformedToOriginal(offset: Int) = offset.coerceAtMost(length)
            },
        )
    }

    override fun equals(other: Any?): Boolean = other is DraftStyles && other.entities == entities && other.accent == accent && other.content == content &&
        other.ghost == ghost && other.ghostColor == ghostColor && other.settled == settled && other.settledColor == settledColor && other.variables == variables && other.reserveEquals == reserveEquals
    override fun hashCode(): Int = (entities.hashCode() * 31 + accent.hashCode()) * 31 + ghost.hashCode()
}

class SelectionToolbar(private val onShow: (SelectionMenu?) -> Unit) : TextToolbar {
    override var status: TextToolbarStatus = TextToolbarStatus.Hidden
        private set

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {
        status = TextToolbarStatus.Shown
        onShow(SelectionMenu(rect, onCopyRequested, onPasteRequested, onCutRequested, onSelectAllRequested))
    }

    override fun hide() {
        status = TextToolbarStatus.Hidden
        onShow(null)
    }
}

class SelectionMenu(
    val rect: Rect,
    val copy: (() -> Unit)?,
    val paste: (() -> Unit)?,
    val cut: (() -> Unit)?,
    val selectAll: (() -> Unit)?,
)
