package com.pixelgram.android.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PhonelinkSetup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.feature.auth.codeSubtitle
import com.pixelgram.android.feature.auth.describe
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChangeNumber(graph: AppGraph, back: () -> Unit) {
    val snapshot by graph.store.snapshot.collectAsState()
    val old = snapshot.users[snapshot.meId]?.phone.orEmpty()
    var editing by remember { mutableStateOf(false) }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf<TdApi.AuthenticationCodeInfo?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun submit(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                action()
            } catch (e: Exception) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.change_number)) }, navigationIcon = {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(Icons.Rounded.PhonelinkSetup, null, Modifier.padding(28.dp).size(80.dp))
            }
            val info = sent
            if (!editing) {
                Text("+${com.pixelgram.android.util.formatPhone(old)}", style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.change_number_info), textAlign = TextAlign.Center)
                Button(onClick = { editing = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.change_number)) }
                TextButton(onClick = back) { Text(stringResource(R.string.keep_number)) }
            } else if (info == null) {
                OutlinedTextField(phone, { phone = it.filter(Char::isDigit).take(15) }, enabled = !busy, singleLine = true,
                    label = { Text(stringResource(R.string.auth_phone_number)) }, prefix = { Text("+") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                Button(enabled = !busy && phone.length >= 5 && phone != old, onClick = {
                    submit {
                        val options = TdApi.PhoneNumberAuthenticationSettings().apply { authenticationTokens = emptyArray() }
                        sent = graph.td.send(TdApi.SendPhoneNumberCode("+$phone", options, TdApi.PhoneNumberCodeTypeChange()))
                    }
                }) { Text(stringResource(R.string.action_next)) }
            } else {
                val (method, length) = info.type.describe()
                Text(codeSubtitle(method, "+$phone"), textAlign = TextAlign.Center)
                OutlinedTextField(code, { code = it.takeIf { length <= 0 } ?: it.take(length) }, enabled = !busy, singleLine = true,
                    label = { Text(stringResource(R.string.auth_code_title)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Button(enabled = !busy && code.isNotBlank(), onClick = { submit { graph.td.send(TdApi.CheckPhoneNumberCode(code)); back() } }) {
                    Text(stringResource(R.string.change_number))
                }
                if (info.nextType != null) {
                    var seconds by remember(info) { mutableIntStateOf(info.timeout) }
                    LaunchedEffect(info) { while (seconds > 0) { delay(1000); seconds-- } }
                    TextButton(enabled = !busy && seconds <= 0, onClick = {
                        submit { sent = graph.td.send(TdApi.ResendPhoneNumberCode(TdApi.ResendCodeReasonUserRequest())); code = "" }
                    }) { Text(if (seconds > 0) stringResource(R.string.auth_resend_in, seconds / 60, seconds % 60) else stringResource(R.string.resend_number_code)) }
                }
            }
            if (busy) LinearProgressIndicator()
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}
