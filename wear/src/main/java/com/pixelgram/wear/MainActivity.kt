package com.pixelgram.wear

import android.app.RemoteInput
import androidx.wear.input.RemoteInputIntentHelper
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.*
import androidx.wear.compose.navigation.*

private data class DemoChat(val title: String, val preview: String, val avatar: Int? = null)

@Composable
private fun ChatAvatar(chat: DemoChat) {
    val colors = MaterialTheme.colorScheme
    val background = when (chat.avatar) {
        R.drawable.ic_bookmark -> colors.secondaryContainer
        R.drawable.ic_pixelgram -> colors.primaryContainer
        else -> colors.tertiaryContainer
    }
    Box(Modifier.size(32.dp).background(background, CircleShape), contentAlignment = Alignment.Center) {
        if (chat.avatar == null) {
            Text(chat.title.take(1), color = colors.onTertiaryContainer)
        } else {
            Icon(
                painterResource(chat.avatar), null, Modifier.size(20.dp),
                tint = if (chat.avatar == R.drawable.ic_bookmark) colors.onSecondaryContainer else colors.onPrimaryContainer,
            )
        }
    }
}

class MainActivity : ComponentActivity() {
    private var reply by mutableStateOf("")
    private val input = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        reply = it.data?.let(RemoteInput::getResultsFromIntent)?.getCharSequence("reply")?.toString().orEmpty()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                val nav = rememberSwipeDismissableNavController()
                val chats = remember { listOf(DemoChat("Saved Messages", "A note for later", R.drawable.ic_bookmark), DemoChat("pixelGram", "Welcome to Wear", R.drawable.ic_pixelgram), DemoChat("Alex", "See you soon")) }
                var selected by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
                AppScaffold {
                    SwipeDismissableNavHost(navController = nav, startDestination = "chats") {
                        composable("chats") {
                            val state = rememberScalingLazyListState(initialCenterItemIndex = 2)
                            ScreenScaffold(scrollState = state) {
                                ScalingLazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 32.dp)) {
                                    item { Text("pixelGram") }
                                    item { Text("Offline demo", style = MaterialTheme.typography.labelSmall) }
                                    items(chats.size) { index ->
                                        val chat = chats[index]
                                        FilledTonalButton(
                                            onClick = {
                                                selected = index
                                                reply = ""
                                                nav.navigate("chat")
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            icon = { ChatAvatar(chat) },
                                            label = { Text(chat.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            secondaryLabel = { Text(chat.preview, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        )
                                    }
                                }
                            }
                        }
                        composable("chat") {
                            val state = rememberScalingLazyListState(initialCenterItemIndex = 2)
                            ScreenScaffold(scrollState = state) {
                                ScalingLazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 32.dp)) {
                                    item { ChatAvatar(chats[selected]) }
                                    item { Text(chats[selected].title) }
                                    item { Text(chats[selected].preview) }
                                    item { Text("Replies stay on this watch.", modifier = Modifier.padding(horizontal = 12.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                                    if (reply.isNotEmpty()) item { Text("Draft: $reply") }
                                    item { Button(onClick = { input.launch(RemoteInputIntentHelper.createActionRemoteInputIntent().also { RemoteInputIntentHelper.putRemoteInputsExtra(it, listOf(RemoteInput.Builder("reply").setLabel("Reply").build())) }) }, label = { Text("Reply") }) }
                                    item { FilledTonalButton(onClick = { reply = "On my way" }, label = { Text("On my way") }) }
                                    item { ChildButton(onClick = { reply = "" }, label = { Text("Clear draft") }) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
