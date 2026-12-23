package com.pixelgram.android.feature.chats

import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pixelgram.android.R
import com.pixelgram.android.td.ChatKind
import com.pixelgram.android.ui.components.Icon

internal val ChatKind.canLeave: Boolean
    get() = this == ChatKind.Channel || this == ChatKind.Group || this == ChatKind.Forum

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ChatRemovalDialog(kinds: List<ChatKind>, names: String, onDismiss: () -> Unit, onConfirm: (Boolean) -> Unit) {
    if (kinds.isEmpty()) return
    val revoke = androidx.compose.runtime.remember(names) { androidx.compose.runtime.mutableStateOf(false) }
    val leaving = kinds.all { it.canLeave }
    val mixed = !leaving && kinds.any { it.canLeave }
    val title = when {
        mixed -> R.string.chat_remove_mixed_title
        leaving && kinds.size > 1 -> R.string.chat_leave_selected_title
        kinds.size > 1 -> R.string.chat_delete_selected_title
        kinds.first() == ChatKind.Channel -> R.string.channel_leave_title
        leaving -> R.string.group_leave_title
        else -> R.string.chat_delete_title
    }
    val action = when {
        mixed -> R.string.chat_remove_mixed
        leaving -> R.string.chat_leave
        else -> R.string.action_delete
    }
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraLarge,
        icon = {
            Surface(shape = MaterialShapes.Cookie12Sided.toShape(), color = colors.errorContainer) {
                Icon(if (leaving) Icons.AutoMirrored.Rounded.Logout else Icons.Rounded.Delete, null,
                    modifier = Modifier.size(64.dp).padding(17.dp), tint = colors.onErrorContainer)
            }
        },
        title = {
            Text(stringResource(title), style = MaterialTheme.typography.headlineSmallEmphasized,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        },
        text = {
            androidx.compose.foundation.layout.Column {
            Text(names, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp).verticalScroll(rememberScrollState()))
            if (kinds.all { it == ChatKind.Private }) androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                androidx.compose.material3.Checkbox(checked = revoke.value, onCheckedChange = { revoke.value = it })
                Text(if (kinds.size == 1) stringResource(R.string.delete_for_user, names) else stringResource(R.string.delete_for_everyone))
            }
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, shapes = ButtonDefaults.shapes(), modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(revoke.value && kinds.all { it == ChatKind.Private }) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)) {
                Text(stringResource(action))
            }
        },
    )
}
