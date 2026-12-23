package com.pixelgram.android.feature.chat

import org.drinkless.tdlib.TdApi

internal fun richMessageText(content: TdApi.MessageRichMessage): String = pageBlocksText(content.message.blocks).take(4096)

internal fun UiMessage.withPhoto(photo: TdApi.Photo, spoiler: Boolean): UiMessage? {
    val size = photo.displaySize() ?: return null
    return copy(content = TdApi.MessagePhoto(photo, null, TdApi.FormattedText("", emptyArray()), false, spoiler, false),
        mediaFileId = size.photo.id, mediaThumb = photo.minithumbnail?.data, mediaWidth = size.width, mediaHeight = size.height,
        localPath = size.photo.local?.takeIf { it.isDownloadingCompleted && it.path.isNotBlank() }?.path, parts = emptyList())
}

internal fun TdApi.Photo.displaySize(): TdApi.PhotoSize? {
    val usable = sizes.orEmpty().filter { it.photo != null && it.photo.id != 0 }
    return usable.filter { it.width <= 1280 }.maxByOrNull { it.width } ?: usable.minByOrNull { it.width }
}

internal fun UiMessage.richPhotos(): List<UiMessage> {
    val rich = content as? TdApi.MessageRichMessage ?: return emptyList()
    val photos = mutableListOf<UiMessage>()
    fun add(block: TdApi.PageBlock) {
        when (block) {
            is TdApi.PageBlockPhoto -> block.photo?.let { withPhoto(it, block.hasSpoiler) }?.let(photos::add)
            is TdApi.PageBlockCover -> add(block.cover)
            is TdApi.PageBlockCollage -> block.blocks.forEach(::add)
            is TdApi.PageBlockSlideshow -> block.blocks.forEach(::add)
            is TdApi.PageBlockDetails -> block.blocks.forEach(::add)
            is TdApi.PageBlockBlockQuote -> block.blocks.forEach(::add)
            is TdApi.PageBlockEmbeddedPost -> block.blocks.forEach(::add)
            is TdApi.PageBlockList -> block.items.forEach { it.blocks.forEach(::add) }
        }
    }
    rich.message.blocks.forEach(::add)
    return photos
}

private fun pageBlocksText(blocks: Array<TdApi.PageBlock>): String =
    blocks.mapNotNull { blockText(it) }.filter { it.isNotBlank() }.joinToString("\n\n")

private fun blockText(block: TdApi.PageBlock): String? = when (block) {
    is TdApi.PageBlockTitle -> richPlain(block.title)
    is TdApi.PageBlockSubtitle -> richPlain(block.subtitle)
    is TdApi.PageBlockHeader -> richPlain(block.header)
    is TdApi.PageBlockSubheader -> richPlain(block.subheader)
    is TdApi.PageBlockSectionHeading -> richPlain(block.text)
    is TdApi.PageBlockKicker -> richPlain(block.kicker)
    is TdApi.PageBlockParagraph -> richPlain(block.text)
    is TdApi.PageBlockFooter -> richPlain(block.footer)
    is TdApi.PageBlockPreformatted -> richPlain(block.text)
    is TdApi.PageBlockPullQuote -> richPlain(block.text)
    is TdApi.PageBlockBlockQuote -> pageBlocksText(block.blocks)
    is TdApi.PageBlockList -> block.items.joinToString("\n") { "${it.label} ${pageBlocksText(it.blocks)}".trim() }
    is TdApi.PageBlockCover -> blockText(block.cover)
    is TdApi.PageBlockSlideshow -> pageBlocksText(block.blocks) + "\n" + richPlain(block.caption?.text)
    is TdApi.PageBlockCollage -> pageBlocksText(block.blocks) + "\n" + richPlain(block.caption?.text)
    is TdApi.PageBlockEmbeddedPost -> pageBlocksText(block.blocks) + "\n" + richPlain(block.caption?.text)
    is TdApi.PageBlockDetails -> listOf(richPlain(block.header), pageBlocksText(block.blocks)).filter { it.isNotBlank() }.joinToString("\n\n")
    is TdApi.PageBlockPhoto -> richPlain(block.caption?.text)
    is TdApi.PageBlockVideo -> richPlain(block.caption?.text)
    is TdApi.PageBlockAnimation -> richPlain(block.caption?.text)
    is TdApi.PageBlockAudio -> richPlain(block.caption?.text)
    is TdApi.PageBlockVoiceNote -> richPlain(block.caption?.text)
    is TdApi.PageBlockDocument -> richPlain(block.caption?.text)
    else -> null
}

private fun richPlain(rt: TdApi.RichText?): String = when (rt) {
    null -> ""
    is TdApi.RichTextPlain -> rt.text
    is TdApi.RichTexts -> rt.texts.joinToString("") { richPlain(it) }
    is TdApi.RichTextCustomEmoji -> rt.alternativeText
    is TdApi.RichTextMathematicalExpression -> rt.expression
    is TdApi.RichTextReference -> rt.name
    is TdApi.RichTextBold -> richPlain(rt.text)
    is TdApi.RichTextItalic -> richPlain(rt.text)
    is TdApi.RichTextUnderline -> richPlain(rt.text)
    is TdApi.RichTextStrikethrough -> richPlain(rt.text)
    is TdApi.RichTextSpoiler -> richPlain(rt.text)
    is TdApi.RichTextSubscript -> richPlain(rt.text)
    is TdApi.RichTextSuperscript -> richPlain(rt.text)
    is TdApi.RichTextMarked -> richPlain(rt.text)
    is TdApi.RichTextDateTime -> richPlain(rt.text)
    is TdApi.RichTextMention -> richPlain(rt.text)
    is TdApi.RichTextHashtag -> richPlain(rt.text)
    is TdApi.RichTextCashtag -> richPlain(rt.text)
    is TdApi.RichTextBankCardNumber -> richPlain(rt.text)
    is TdApi.RichTextTonAddress -> richPlain(rt.text)
    is TdApi.RichTextBotCommand -> richPlain(rt.text)
    is TdApi.RichTextFixed -> richPlain(rt.text)
    is TdApi.RichTextMentionName -> richPlain(rt.text)
    is TdApi.RichTextUrl -> richPlain(rt.text)
    is TdApi.RichTextEmailAddress -> richPlain(rt.text)
    is TdApi.RichTextPhoneNumber -> richPlain(rt.text)
    is TdApi.RichTextDiff -> richPlain(rt.text)
    is TdApi.RichTextReferenceLink -> richPlain(rt.text)
    is TdApi.RichTextAnchorLink -> richPlain(rt.text)
    else -> ""
}
