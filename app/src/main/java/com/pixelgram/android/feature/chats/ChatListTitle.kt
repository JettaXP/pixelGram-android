package com.pixelgram.android.feature.chats

internal fun chatListTitle(mode: String, firstName: String?, username: String?, app: String, chats: String): String {
    val first = firstName?.trim()?.takeIf { it.isNotEmpty() } ?: app
    return when (mode) {
        "first" -> first
        "user" -> username?.trim()?.removePrefix("@")?.takeIf { it.isNotEmpty() } ?: first
        "chats" -> chats
        else -> mode.substringAfter("text:", "").trim().ifEmpty { app }
    }
}
