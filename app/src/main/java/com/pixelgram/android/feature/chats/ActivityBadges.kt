package com.pixelgram.android.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Favorite
import com.pixelgram.android.ui.components.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pixelgram.android.R

@Composable
internal fun ActivityBadges(mentions: Int, reactions: Int, muted: Boolean) {
    if (mentions <= 0 && reactions <= 0) return
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (mention in listOf(true, false)) {
            if ((if (mention) mentions else reactions) <= 0) continue
            Surface(
                shape = CircleShape,
                color = if (muted) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                contentColor = if (muted) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(20.dp),
            ) {
                androidx.compose.foundation.layout.Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                    Icon(if (mention) Icons.Rounded.AlternateEmail else Icons.Rounded.Favorite,
                        stringResource(if (mention) R.string.folders_mentions else R.string.admin_reactions), Modifier.size(14.dp))
                }
            }
        }
    }
}
