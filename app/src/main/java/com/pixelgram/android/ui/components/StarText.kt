package com.pixelgram.android.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.pixelgram.android.R

@Composable
fun StarText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    textAlign: TextAlign? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
) {
    if ('⭐' !in text) {
        Text(
            text = text,
            modifier = modifier,
            color = color,
            style = style,
            textAlign = textAlign,
            overflow = overflow,
            softWrap = softWrap,
            maxLines = maxLines,
        )
        return
    }
    val annotated = remember(text) {
        buildAnnotatedString {
            var i = 0
            while (i < text.length) {
                val star = text.indexOf('⭐', i)
                if (star < 0) {
                    append(text, i, text.length)
                    break
                }
                if (star > i) append(text, i, star)
                appendInlineContent(StarInlineId, "⭐")
                i = star + 1
                if (i < text.length && text[i] == '\uFE0F') i++
            }
        }
    }
    val fallbackSize = LocalTextStyle.current.fontSize
    val baseSize = style.fontSize.takeIf { it.isSpecified }
        ?: fallbackSize.takeIf { it.isSpecified }
        ?: DefaultStarSize
    val iconSize = baseSize * StarIconScale
    val inline = remember(iconSize) {
        mapOf(
            StarInlineId to InlineTextContent(
                Placeholder(iconSize, iconSize, PlaceholderVerticalAlign.TextCenter),
            ) {
                Image(
                    painter = painterResource(R.drawable.tg_star_small),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                )
            },
        )
    }
    Text(
        text = annotated,
        modifier = modifier,
        color = color,
        style = style,
        textAlign = textAlign,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        inlineContent = inline,
    )
}

private const val StarInlineId = "tg_star"
private const val StarIconScale = 1.15f
private val DefaultStarSize = 14.sp
