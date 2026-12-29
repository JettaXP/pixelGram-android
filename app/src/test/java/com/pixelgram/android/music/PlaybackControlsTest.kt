package com.pixelgram.android.music

import android.app.Application
import android.os.Bundle
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PlaybackControlsTest {
    private fun withSession(check: (MediaSession) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val player = ExoPlayer.Builder(context).build()
        try {
            val session = MediaSession.Builder(context, player).setCallback(PlaybackControls).build()
            try {
                check(session)
            } finally {
                session.release()
            }
        } finally {
            player.release()
        }
    }

    private fun controller(trusted: Boolean, version: Int) =
        MediaSession.ControllerInfo.createTestOnlyControllerInfo(
            "test.external.controller", 123, 12345, version, 0, trusted, Bundle.EMPTY, true,
        )

    @Test fun externalTransportWorksWithoutQueueEditing() = withSession { session ->
        for (version in listOf(MediaSession.ControllerInfo.LEGACY_CONTROLLER_VERSION, 1)) {
            val remote = controller(false, version)
            val defaults = MediaSession.ConnectionResult.AcceptedResultBuilder(session, remote).build()
            assertFalse(defaults.availablePlayerCommands.contains(Player.COMMAND_PLAY_PAUSE))
            val result = PlaybackControls.onConnectAsync(session, remote).get()
            assertTrue(result.isAccepted)
            assertEquals(defaults.availableSessionCommands, result.availableSessionCommands)
            val commands = result.availablePlayerCommands
            for (command in listOf(
                Player.COMMAND_PLAY_PAUSE, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SEEK_BACK,
                Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            )) assertTrue("Missing command $command", commands.contains(command))
            assertFalse(commands.contains(Player.COMMAND_CHANGE_MEDIA_ITEMS))
            assertFalse(commands.contains(Player.COMMAND_SET_MEDIA_ITEM))
            assertFalse(commands.contains(Player.COMMAND_SET_VOLUME))
        }
    }

    @Test fun trustedControllerKeepsDefaultCommands() = withSession { session ->
        val remote = controller(true, 1)
        val defaults = MediaSession.ConnectionResult.AcceptedResultBuilder(session, remote).build()
        val result = PlaybackControls.onConnectAsync(session, remote).get()
        assertEquals(defaults.availablePlayerCommands, result.availablePlayerCommands)
        assertEquals(defaults.availableSessionCommands, result.availableSessionCommands)
    }
}
