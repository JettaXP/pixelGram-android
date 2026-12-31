package com.pixelgram.android.calls

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.pixelgram.android.R
import com.pixelgram.android.ui.components.Avatar
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val acceptColor = Color(0xff97e8a3)
private val endColor = Color(0xffff897e)

@Composable
internal fun VoiceScreen(session: VoiceSession, name: String, path: String?, thumb: ByteArray?, buttons: Boolean,
    answer: () -> Unit, end: () -> Unit, speaker: () -> Unit, message: () -> Unit, camera: () -> Unit = {}, share: () -> Unit = {}) {
    val incoming = session.phase == Phase.Incoming
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val height = maxHeight
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = height)
                .padding(horizontal = 24.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(height * .045f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Call, null, Modifier.size(18.dp))
                    Status(session)
                }
                Text(name, Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
                Text("pixelGram", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(30.dp))
                val local = session.source
                val remote = session.remote.visible
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (remote) Video(session.remote, false, Modifier.fillMaxWidth().height(height * .38f))
                    else if (local == null || local.screen) Avatar(name, session.user, path, thumb, 146.dp)
                    if (local != null && !local.screen) key(local) {
                        Video(local.frames, local.front,
                            if (remote) Modifier.align(Alignment.BottomEnd).size(92.dp, 132.dp)
                            else Modifier.fillMaxWidth().height(height * .33f), overlay = remote)
                    }
                }
                Spacer(Modifier.weight(1f).heightIn(min = 24.dp))
                if (incoming) {
                    FilledTonalButton(onClick = message) {
                        Icon(Icons.Rounded.ChatBubbleOutline, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.voice_message))
                    }
                    Spacer(Modifier.height(38.dp))
                    if (buttons) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Action(Icons.Rounded.CallEnd, R.string.voice_decline, endColor, end)
                            Action(Icons.Rounded.Call, R.string.voice_answer, acceptColor, answer)
                        }
                    } else AnswerSlider(answer, end)
                } else if (!session.finished) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Toggle(Icons.Rounded.MicOff, R.string.voice_mute, session.muted) {
                            session.muted = !session.muted
                            session.engine?.mute(session.muted)
                        }
                        Toggle(Icons.Rounded.VolumeUp, R.string.voice_speaker, session.speaker, speaker)
                    }
                    if (session.phase == Phase.Active) {
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            if (local?.screen != true) {
                                Toggle(Icons.Rounded.Videocam, R.string.voice_video, local != null, camera)
                                if (local != null) Toggle(Icons.Rounded.Cameraswitch, R.string.voice_flip, !local.front, local::flip)
                            }
                            Toggle(Icons.Rounded.ScreenShare, if (local?.screen == true) R.string.voice_stop else R.string.voice_screen,
                                local?.screen == true, share)
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    Button(onClick = end, Modifier.size(156.dp, 60.dp), colors = ButtonDefaults.buttonColors(endColor, Color.Black)) {
                        Icon(Icons.Rounded.CallEnd, stringResource(R.string.voice_end))
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun Status(session: VoiceSession) {
    if (session.phase == Phase.Active) {
        var time by remember { mutableIntStateOf(session.seconds()) }
        LaunchedEffect(session) { while (true) { time = session.seconds(); delay(500) } }
        Text("%02d:%02d".format(time / 60, time % 60))
    } else Text(stringResource(when (session.phase) {
        Phase.Incoming -> if (session.video) R.string.voice_video_incoming else R.string.voice_incoming
        Phase.Calling -> R.string.voice_calling
        Phase.Ringing -> R.string.voice_ringing
        Phase.Connecting -> R.string.voice_connecting
        Phase.Failed -> R.string.voice_failed
        else -> R.string.voice_ended
    }))
}

@Composable
private fun Toggle(icon: ImageVector, label: Int, active: Boolean, click: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconToggleButton(active, { click() }, Modifier.size(68.dp, 60.dp),
            shape = if (active) RoundedCornerShape(16.dp) else CircleShape) { Icon(icon, stringResource(label)) }
        Text(stringResource(label), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun Action(icon: ImageVector, label: Int, color: Color, click: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Button(onClick = click, Modifier.size(84.dp, 68.dp), colors = ButtonDefaults.buttonColors(color, Color.Black)) {
            Icon(icon, stringResource(label))
        }
        Text(stringResource(label), Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun AnswerSlider(answer: () -> Unit, end: () -> Unit) {
    var drag by remember { mutableFloatStateOf(0f) }
    val resting by animateFloatAsState(drag)
    val decline = stringResource(R.string.voice_decline)
    val accept = stringResource(R.string.voice_answer)
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Box(Modifier.fillMaxWidth().height(92.dp).padding(10.dp).semantics {
            customActions = listOf(CustomAccessibilityAction(accept) { answer(); true }, CustomAccessibilityAction(decline) { end(); true })
        }.pointerInput(Unit) {
            val range = (size.width - 86.dp.toPx()).coerceAtLeast(1f) / 2f
            detectHorizontalDragGestures(onDragCancel = { drag = 0f }, onDragEnd = {
                if (drag > range * .62f) answer() else if (drag < -range * .62f) end()
                drag = 0f
            }) { change, dx -> change.consume(); drag = (drag + dx).coerceIn(-range, range) }
        }, contentAlignment = Alignment.Center) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(decline, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(86.dp))
                Text(accept, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
            }
            Surface(Modifier.offset { IntOffset((if (drag == 0f) resting else drag).roundToInt(), 0) }.size(86.dp, 68.dp),
                shape = CircleShape, color = if (drag < 0) endColor else if (drag > 0) acceptColor else Color.White) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(if (drag < 0) Icons.Rounded.CallEnd else Icons.Rounded.Call, null, tint = if (drag < 0) Color.Black else Color(0xff146834))
                }
            }
        }
    }
}

@Composable
private fun Video(frames: Frames, mirror: Boolean, modifier: Modifier, overlay: Boolean = false) {
    key(overlay) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { context ->
                org.webrtc.SurfaceViewRenderer(context).apply {
                    setZOrderMediaOverlay(overlay)
                    init(null, null)
                    setScalingType(org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                    frames.attach(this)
                }
            },
            modifier = modifier,
            update = { it.setMirror(mirror) },
            onRelease = { frames.attach(null); it.release() }
        )
    }
}
