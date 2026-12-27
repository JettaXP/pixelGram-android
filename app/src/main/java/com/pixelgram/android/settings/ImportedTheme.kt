package com.pixelgram.android.settings

import java.io.InputStream

internal data class ImportedTheme(
    val accent: Int, val background: Int, val incoming: Int, val outgoing: Int,
    val incomingText: Int, val outgoingText: Int,
) {
    val dark get() = foreground(background) == -1

    fun encode() = listOf(accent, background, incoming, outgoing, incomingText, outgoingText).joinToString(",")

    companion object {
        fun decode(encoded: String): ImportedTheme? {
            val values = encoded.takeIf { it.length in 11..80 }?.split(',') ?: return null
            if (values.size != 6) return null
            val v = values.map { it.toIntOrNull() ?: return null }
            return ImportedTheme(v[0], v[1], v[2], v[3], v[4], v[5])
        }

        private fun foreground(color: Int): Int {
            val brightness = (color shr 16 and 255) * 299 + (color shr 8 and 255) * 587 + (color and 255) * 114
            return if (brightness < 144000) -1 else 0xff161616.toInt()
        }

        fun from(colors: Map<String, Int>, night: Boolean = false): ImportedTheme? {
            fun pick(vararg keys: String) = keys.firstNotNullOfOrNull { colors[it] }
            val bg = pick("chat_wallpaper", "chat_bg", "chat_msg_bg", "background", "bg", "windowBackgroundWhite", "windowBackgroundGray")
            val incoming = pick("chat_inBubble", "in_bubble_bg", "in_bubble")
            val outgoing = pick("chat_outBubble", "out_bubble_bg", "out_bubble")
            val accent = pick("accent", "windowBackgroundWhiteBlueText", "chat_messageLinkIn", "actionBarDefault", "chat_inReplyNameText", "chats_actionBackground")
            if (bg == null && incoming == null && outgoing == null && accent == null) return null
            val dark = (bg ?: incoming)?.let { foreground(it) == -1 } ?: night
            val background = bg ?: if (dark) 0xff161c21.toInt() else 0xffe6edf2.toInt()
            val left = incoming ?: if (dark) 0xff212b31.toInt() else -1
            val right = outgoing ?: if (dark) 0xff2b5278.toInt() else 0xffd9fdd3.toInt()
            return ImportedTheme(
                accent ?: outgoing ?: 0xff478ac9.toInt(), background, left, right,
                pick("chat_messageTextIn", "in_bubble_text") ?: foreground(left),
                pick("chat_messageTextOut", "out_bubble_text") ?: foreground(right),
            )
        }

        fun parse(input: InputStream): ImportedTheme? {
            val colors = mutableMapOf<String, Int>()
            val reader = input.bufferedReader()
            val line = StringBuilder()
            fun accept() {
                val text = line.toString()
                val key = text.substringBefore('=').trim().removePrefix("\uFEFF")
                val raw = text.substringAfter('=', "").trim()
                val hex = raw.removePrefix("#")
                val legacy = key in setOf("bg", "background", "accent", "chat_bg", "chat_msg_bg", "in_bubble_bg", "in_bubble", "in_bubble_text", "out_bubble_bg", "out_bubble", "out_bubble_text")
                val value = when {
                    raw.startsWith('#') || (legacy && !raw.startsWith('-')) ->
                        hex.takeIf { it.length == 6 || it.length == 8 }?.toLongOrNull(16)
                    else -> raw.toLongOrNull()?.takeIf { it in Int.MIN_VALUE.toLong()..0xffffffffL }
                }
                if (key.isNotEmpty() && value != null) colors[key] = value.toInt() or 0xff000000.toInt()
            }
            repeat(1024 * 1024) {
                val next = reader.read()
                if (next == -1 || next == 10) {
                    if (line.toString().trim() == "WPS") return from(colors)
                    accept()
                    if (next == -1) return from(colors)
                    line.clear()
                } else {
                    if (line.length >= 8192) return null
                    line.append(next.toChar())
                }
            }
            return null
        }
    }
}
