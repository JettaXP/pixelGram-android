package com.pixelgram.android.pixel

import android.app.Application
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, shadows = [PixelRemoteBannerTest.NoRemoteNetwork::class])
class PixelRemoteBannerTest {
    @get:Rule val temporary = TemporaryFolder()
    private val scopes = mutableListOf<CoroutineScope>()
    private val context by lazy {
        object : ContextWrapper(ApplicationProvider.getApplicationContext<Application>()) {
            override fun getFilesDir() = File(temporary.root, "files").apply { mkdirs() }
        }
    }
    private val directory get() = File(context.filesDir, "banners").apply { mkdirs() }
    private val metadata get() = File(directory, "own-banners.tsv")

    @Implements(PixelRemote::class, isInAndroidSdk = false)
    class NoRemoteNetwork {
        @Implementation fun refresh() {}
    }

    @After fun close() {
        scopes.forEach { it.cancel() }
    }

    @Test fun savedBannerSurvivesRestartAndRepeatedStaleIndexReplies() = runBlocking {
        File(directory, "index.json").writeText("""{"42":"aaaa"}""")
        val old = File(directory, "42-aaaa.jpg").apply { writeText("old remote") }
        val source = temporary.newFile("upload.jpg").apply { writeText("saved banner") }
        val remote = remote()
        remote.want(42)
        assertEquals(old, remote.banners.value[42])
        remote.setBanner(42, source)
        val saved = requireNotNull(remote.banners.value[42])
        assertNotEquals(source, saved)
        assertEquals("saved banner", saved.readText())
        assertEquals(File(directory, "own"), saved.parentFile)
        source.delete()
        repeat(3) {
            remote.parseIndex("""{"42":"aaaa"}""")
            remote.want(42)
            assertEquals(saved, remote.banners.value[42])
        }
        val restarted = remote()
        restarted.want(42)
        assertEquals(saved, restarted.banners.value[42])
        restarted.parseIndex("{}")
        assertEquals(saved, restarted.banners.value[42])
        assertTrue(saved.isFile)
        assertTrue(metadata.readText().contains("42\taaaa\t"))
    }

    @Test fun newRemoteHashReconcilesOnlyAfterItsImageIsAvailable() = runBlocking {
        File(directory, "index.json").writeText("""{"42":"aaaa"}""")
        val source = temporary.newFile("upload.jpg").apply { writeText("own banner") }
        val remote = remote()
        remote.setBanner(42, source)
        val saved = requireNotNull(remote.banners.value[42])
        val confirmed = File(directory, "42-bbbb.jpg").apply { writeText("confirmed remote") }
        remote.parseIndex("""{"42":"bbbb"}""")
        assertEquals(confirmed, remote.banners.value[42])
        assertFalse(metadata.readText().contains("42\t"))
        assertMetadata()
        assertFalse(saved.exists())
        assertTrue(confirmed.isFile)
    }

    @Test fun removalTombstoneSurvivesRestartAndOldHashesUntilAFreshIndexConfirmsIt() = runBlocking {
        File(directory, "index.json").writeText("""{"42":"aaaa"}""")
        File(directory, "42-aaaa.jpg").writeText("old banner")
        val remote = remote()
        remote.want(42)
        remote.setBanner(42, null)
        assertNull(remote.banners.value[42])
        assertEquals("42\taaaa\t-\n", metadata.readText())
        val restarted = remote()
        restarted.want(42)
        restarted.parseIndex("""{"42":"aaaa"}""")
        assertNull(restarted.banners.value[42])
        File(directory, "42-bbbb.jpg").writeText("another stale banner")
        restarted.parseIndex("""{"42":"bbbb"}""")
        assertNull(restarted.banners.value[42])
        restarted.parseIndex("{}", reconcile = false)
        assertTrue(metadata.readText().contains("42\t"))
        restarted.parseIndex("{}")
        assertEquals("", metadata.readText())
        assertMetadata()
        assertNull(restarted.banners.value[42])
    }

    @Test fun usersHaveSeparateSavedFilesAndReplacementGetsANewPath() = runBlocking {
        val remote = remote()
        val source = temporary.newFile("upload.jpg").apply { writeText("first") }
        remote.setBanner(42, source)
        val first = requireNotNull(remote.banners.value[42])
        assertMetadata("42\t-\t${first.name}")
        remote.setBanner(84, source)
        val other = requireNotNull(remote.banners.value[84])
        assertMetadata("42\t-\t${first.name}", "84\t-\t${other.name}")
        assertNotEquals(first, other)
        source.writeText("second")
        remote.setBanner(42, source)
        assertNotEquals(first, remote.banners.value[42])
        val replacement = requireNotNull(remote.banners.value[42])
        assertMetadata("42\t-\t${replacement.name}", "84\t-\t${other.name}")
        assertEquals("second", remote.banners.value[42]?.readText())
        assertEquals("first", other.readText())
        remote.setBanner(42, null)
        assertNull(remote.banners.value[42])
        assertEquals(other, remote.banners.value[84])
        assertTrue(other.isFile)
        assertMetadata("42\t-\t-", "84\t-\t${other.name}")
        val restarted = remote()
        assertNull(restarted.banners.value[42])
        assertEquals(other, restarted.banners.value[84])
    }

    @Test fun failedLocalSavePreservesTheExistingBannerAndMetadata() = runBlocking {
        val remote = remote()
        val source = temporary.newFile("upload.jpg").apply { writeText("saved") }
        remote.setBanner(42, source)
        val saved = remote.banners.value[42]
        val before = metadata.readText()
        assertTrue(runCatching { remote.setBanner(42, File(temporary.root, "missing.jpg")) }.isFailure)
        assertEquals(saved, remote.banners.value[42])
        assertEquals(before, metadata.readText())
    }

    @Test fun failedMetadataCommitPreservesTheBannerAndItsOwnedFile() = runBlocking {
        val remote = remote()
        val source = temporary.newFile("upload.jpg").apply { writeText("saved") }
        remote.setBanner(42, source)
        val saved = requireNotNull(remote.banners.value[42])
        val before = metadata.readText()
        assertTrue(metadata.delete())
        assertTrue(metadata.mkdir())
        val blocker = File(metadata, "blocker").apply { writeText("commit must fail") }
        try {
            source.writeText("replacement")
            for (candidate in listOf(source, null)) {
                val error = runCatching { remote.setBanner(42, candidate) }.exceptionOrNull()
                assertTrue("Commit failure must reach the caller: $error", error is IOException)
                assertEquals(saved, remote.banners.value[42])
                assertEquals("saved", saved.readText())
                assertEquals(setOf(saved), File(directory, "own").listFiles().orEmpty().toSet())
                assertFalse(File(metadata.path + ".new").exists())
            }
        } finally {
            assertTrue(blocker.delete())
            assertTrue(metadata.delete())
            metadata.writeText(before)
        }
        val restarted = remote()
        assertEquals(saved, restarted.banners.value[42])
    }

    @Test fun restartRestoresLegacyBackupAndIgnoresAnUncommittedStagingFile() = runBlocking {
        val remote = remote()
        val source = temporary.newFile("upload.jpg").apply { writeText("saved") }
        remote.setBanner(42, source)
        val saved = requireNotNull(remote.banners.value[42])
        val before = metadata.readText()
        val backup = File(metadata.path + ".bak").apply { writeText(before) }
        metadata.writeText("42\t-\t-\n")
        File(metadata.path + ".new").writeText("42\t-\t-\n")
        val restarted = remote()
        assertEquals(saved, restarted.banners.value[42])
        assertEquals(before, metadata.readText())
        assertFalse(backup.exists())
        assertMetadata("42\t-\t${saved.name}")
    }

    private fun assertMetadata(vararg rows: String) {
        assertEquals(rows.toSet(), metadata.readLines().toSet())
        assertFalse(File(metadata.path + ".new").exists())
    }

    private suspend fun remote(): PixelRemote {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also { scopes += it }
        return PixelRemote(context, scope).also {
            withTimeout(5000) { scope.coroutineContext[Job]!!.children.toList().forEach { child -> child.join() } }
        }
    }
}
