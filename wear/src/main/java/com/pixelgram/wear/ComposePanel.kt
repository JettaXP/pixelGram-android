package com.pixelgram.wear

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.*

@Composable
internal fun ReplyControls(text: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = text, modifier = Modifier.size(38.dp)) {
            Text("Aa", style = MaterialTheme.typography.labelMedium)
        }
        FilledIconButton(onClick = {}, enabled = false, modifier = Modifier.size(38.dp)) {
            Icon(Icons.Rounded.Mic, tr("Record voice", "Записать голосовое"), Modifier.size(18.dp))
        }
    }
}
