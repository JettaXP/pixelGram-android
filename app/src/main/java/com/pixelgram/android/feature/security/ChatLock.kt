package com.pixelgram.android.feature.security

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import com.pixelgram.android.ui.components.PressIconButton as IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pixelgram.android.R
import com.pixelgram.android.ui.components.Icon
import com.pixelgram.android.ui.components.SettingsItem
import com.pixelgram.android.ui.components.SettingsSwitch
import com.pixelgram.android.ui.components.segmentPosition
import com.pixelgram.android.ui.components.segmentShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape

object ChatLock {
    private const val Prefs = "pixel_chat_lock"
    var revision by androidx.compose.runtime.mutableIntStateOf(0)
    private val unlocked = java.util.Collections.synchronizedSet(HashSet<Long>())

    private fun prefs(context: Context) = context.getSharedPreferences(Prefs, Context.MODE_PRIVATE)

    fun enabled(context: Context, chatId: Long) = prefs(context).getBoolean("enabled_$chatId", false)
    fun sameAsApp(context: Context, chatId: Long) = prefs(context).getBoolean("same_$chatId", true)
    fun preview(context: Context, chatId: Long) = prefs(context).getBoolean("preview_$chatId", true)
    fun biometricOnly(context: Context, chatId: Long) = prefs(context).getBoolean("bio_$chatId", false)
    fun hasOwnPin(context: Context, chatId: Long) = prefs(context).getString("hash_$chatId", null) != null

    private fun hash(salt: String, pin: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest((salt + pin).toByteArray())
            .joinToString("") { "%02x".format(it) }

    fun setOwnPin(context: Context, chatId: Long, pin: String) {
        val salt = java.util.UUID.randomUUID().toString()
        prefs(context).edit().putString("salt_$chatId", salt).putString("hash_$chatId", hash(salt, pin)).apply()
        revision++
    }

    fun clearOwnPin(context: Context, chatId: Long) {
        prefs(context).edit().remove("salt_$chatId").remove("hash_$chatId").apply()
        revision++
    }

    fun checkOwnPin(context: Context, chatId: Long, pin: String): Boolean {
        val p = prefs(context)
        val salt = p.getString("salt_$chatId", null) ?: return false
        return p.getString("hash_$chatId", null) == hash(salt, pin)
    }

    fun setEnabled(context: Context, chatId: Long, value: Boolean) {
        prefs(context).edit().putBoolean("enabled_$chatId", value).apply()
        if (!value) unlocked.remove(chatId)
        revision++
    }

    fun setSameAsApp(context: Context, chatId: Long, value: Boolean) {
        prefs(context).edit().putBoolean("same_$chatId", value).apply()
        revision++
    }

    fun setPreview(context: Context, chatId: Long, value: Boolean) {
        prefs(context).edit().putBoolean("preview_$chatId", value).apply()
        revision++
    }

    fun setBiometricOnly(context: Context, chatId: Long, value: Boolean) {
        prefs(context).edit().putBoolean("bio_$chatId", value).apply()
        revision++
    }

    fun isLocked(context: Context, chatId: Long) = enabled(context, chatId) && chatId !in unlocked

    fun unlock(chatId: Long) {
        unlocked.add(chatId)
        revision++
    }

    fun relock(chatId: Long) {
        unlocked.remove(chatId)
        revision++
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatLockScreen(navigator: com.pixelgram.android.nav.Navigator, chatId: Long) {
    val collapse = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            androidx.compose.material3.MediumFlexibleTopAppBar(
                scrollBehavior = collapse,
                title = { Text(stringResource(R.string.chat_lock)) },
                navigationIcon = { IconButton(onClick = navigator::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            ChatLockContent(chatId)
        }
    }
}

@Composable
private fun ChatLockContent(chatId: Long) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(ChatLock.enabled(context, chatId)) }
    var sameAsApp by remember { mutableStateOf(ChatLock.sameAsApp(context, chatId)) }
    var preview by remember { mutableStateOf(ChatLock.preview(context, chatId)) }
    var biometricOnly by remember { mutableStateOf(ChatLock.biometricOnly(context, chatId)) }
    var settingPin by remember { mutableStateOf(false) }
    val appHasPasscode = remember { PasscodeLock.enabled(context) }
    Column(Modifier.padding(horizontal = 16.dp).animateContentSize(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 380f)), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            val rows = ArrayList<@Composable () -> Unit>()
            rows += {
                SettingsSwitch(stringResource(R.string.chat_lock), enabled, { value ->
                    enabled = value
                    ChatLock.setEnabled(context, chatId, value)
                }, com.pixelgram.android.ui.components.segmentPosition(0, if (enabled) 5 else 1), icon = Icons.Rounded.Lock)
            }
            if (enabled) {
                if (appHasPasscode) rows += {
                    SettingsSwitch(stringResource(R.string.chat_lock_same), sameAsApp, { value ->
                        sameAsApp = value
                        ChatLock.setSameAsApp(context, chatId, value)
                    }, com.pixelgram.android.ui.components.segmentPosition(1, 5))
                }
                if (!sameAsApp) rows += {
                    val own = ChatLock.hasOwnPin(context, chatId)
                    SettingsItem(
                        title = stringResource(R.string.chat_lock_configure),
                        position = com.pixelgram.android.ui.components.segmentPosition(2, 5),
                        icon = Icons.Rounded.Key,
                        onClick = { settingPin = true },
                        trailing = {
                            Icon(
                                if (own) Icons.Rounded.CheckCircle else Icons.Rounded.Key,
                                null,
                                Modifier.size(20.dp),
                                tint = if (own) Color(0xFF34C759) else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                }
                rows += {
                    SettingsSwitch(
                        stringResource(R.string.chat_lock_biometric),
                        biometricOnly,
                        { value ->
                            biometricOnly = value
                            ChatLock.setBiometricOnly(context, chatId, value)
                        },
                        com.pixelgram.android.ui.components.segmentPosition(if (sameAsApp) 3 else 2, if (sameAsApp) 5 else 4),
                        subtitle = stringResource(R.string.chat_lock_biometric_sub),
                        icon = Icons.Rounded.Fingerprint,
                    )
                }
                rows += {
                    SettingsSwitch(
                        stringResource(R.string.chat_lock_preview),
                        preview,
                        { value ->
                            preview = value
                            ChatLock.setPreview(context, chatId, value)
                        },
                        com.pixelgram.android.ui.components.segmentPosition(if (sameAsApp) 4 else 3, if (sameAsApp) 5 else 4),
                        icon = Icons.Rounded.Visibility,
                    )
                }
            }
            rows.forEach { it() }
        }
        if (settingPin) {
            ChatPinSetup(chatId, onDone = { settingPin = false })
        }
}

@Composable
private fun ChatPinSetup(chatId: Long, onDone: () -> Unit) {
    val context = LocalContext.current
    var stage by remember { mutableStateOf(0) }
    var entered by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        PinPad(
            if (stage == 0) stringResource(R.string.passcode_new) else stringResource(R.string.passcode_repeat),
            if (error) stringResource(R.string.passcode_mismatch) else stringResource(R.string.passcode_hint),
            error,
            entered.length,
            false,
            onDigit = { d ->
                error = false
                if (entered.length < 12) entered += d
            },
            onDelete = { entered = entered.dropLast(1) },
            onEnter = {
                if (entered.length < 4) {
                    error = true
                    entered = ""
                    return@PinPad
                }
                if (stage == 0) {
                    first = entered
                    entered = ""
                    stage = 1
                } else {
                    if (entered == first) {
                        ChatLock.setOwnPin(context, chatId, entered)
                        onDone()
                    } else {
                        error = true
                        entered = ""
                        stage = 0
                    }
                }
            },
            onBiometric = {},
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatUnlockSheet(chatId: Long, onUnlocked: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var entered by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val useApp = PasscodeLock.enabled(context) && ChatLock.sameAsApp(context, chatId)
    val configured = useApp || ChatLock.hasOwnPin(context, chatId)
    val chatName = com.pixelgram.android.LocalGraph.current.store.chat(chatId)?.title
    val unlockTitle = chatName?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.chat_unlock_title, it) } ?: stringResource(R.string.passcode_unlock_title)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        if (configured) {
            PinPad(
                unlockTitle,
                if (error) stringResource(R.string.passcode_wrong) else null,
                error,
                entered.length,
                false,
                onDigit = { d ->
                    error = false
                    if (entered.length < 12) entered += d
                },
                onDelete = { entered = entered.dropLast(1) },
                onEnter = {
                    val ok = if (useApp) PasscodeLock.check(context, entered) else ChatLock.checkOwnPin(context, chatId, entered)
                    if (ok) {
                        ChatLock.unlock(chatId)
                        onUnlocked()
                    } else {
                        error = true
                        entered = ""
                    }
                },
                onBiometric = {
                    showBiometric(context) {
                        ChatLock.unlock(chatId)
                        onUnlocked()
                    }
                },
            )
        } else {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.Fingerprint, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.chat_lock_biometric_sub), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(stringResource(R.string.passcode_fingerprint), color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
