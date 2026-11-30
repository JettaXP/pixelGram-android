package com.pixelgram.android.feature.chat

import org.drinkless.tdlib.TdApi

internal fun richMessageText(content: TdApi.MessageRichMessage): String = pageBlocksText(content.message.blocks).take(4096)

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
    is TdApi.PageBlockList -> block.items.joinToString("\n") { it.label }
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
