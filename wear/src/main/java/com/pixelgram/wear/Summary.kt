package com.pixelgram.wear

import org.drinkless.tdlib.TdApi as T

internal fun summary(content: T.MessageContent?, russian: Boolean = false): String {
    fun text(en: String, ru: String) = if (russian) ru else en
    return when (content) {
    is T.MessageText -> content.text.text
    is T.MessagePhoto -> content.caption?.text.orEmpty().ifBlank { text("Photo", "Фото") }
    is T.MessageVideo -> content.caption?.text.orEmpty().ifBlank { text("Video", "Видео") }
    is T.MessageVoiceNote -> text("Voice · ${content.voiceNote.duration}s", "Голосовое · ${content.voiceNote.duration} с")
    is T.MessagePoll -> content.poll.question.text
    is T.MessagePinMessage -> text("Message pinned", "Сообщение закреплено")
    is T.MessageChatAddMembers -> text("Members joined", "Участники вступили")
    is T.MessageChatDeleteMember -> text("Member left or was removed", "Участник вышел или был удалён")
    is T.MessageChatJoinByLink, is T.MessageChatJoinByRequest -> text("New member joined", "Новый участник вступил")
    is T.MessageChatChangeTitle -> text("Chat renamed to ${content.title}", "Новое название: ${content.title}")
    is T.MessageChatChangePhoto -> text("Chat photo changed", "Фото чата изменено")
    is T.MessageChatDeletePhoto -> text("Chat photo removed", "Фото чата удалено")
    is T.MessageBasicGroupChatCreate -> text("Group created", "Группа создана")
    is T.MessageSupergroupChatCreate -> text("Chat created", "Чат создан")
    is T.MessageContactRegistered -> text("Joined Telegram", "Теперь в Telegram")
    is T.MessageCall -> text("Call", "Звонок")
    is T.MessageScreenshotTaken -> text("Screenshot taken", "Сделан снимок экрана")
    is T.MessageChatSetBackground -> text("Background changed", "Фон изменён")
    is T.MessageChatSetTheme -> text("Theme changed", "Тема изменена")
    is T.MessageChatSetMessageAutoDeleteTime -> text("Auto-delete settings changed", "Настройки автоудаления изменены")
    is T.MessageChatUpgradeTo, is T.MessageChatUpgradeFrom -> text("Group upgraded", "Группа преобразована")
    is T.MessageVideoChatStarted -> text("Video chat started", "Видеочат начался")
    is T.MessageVideoChatEnded -> text("Video chat ended", "Видеочат завершён")
    is T.MessageSticker -> text("Sticker ${content.sticker.emoji}", "Стикер ${content.sticker.emoji}")
    is T.MessageDocument -> content.document.fileName
    is T.MessageAudio -> content.audio.title
    is T.MessageAnimation -> "GIF"
    is T.MessageVideoNote -> text("Video message", "Видеосообщение")
    null -> ""
    else -> text("Open on phone", "Откройте на телефоне")
}
}
