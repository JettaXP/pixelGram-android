package com.pixelgram.android

import com.pixelgram.android.feature.profile.UsernameDetails
import com.pixelgram.android.feature.profile.loadUsernameDetails
import com.pixelgram.android.feature.profile.normalizeUsername
import com.pixelgram.android.feature.profile.usernameAmount
import com.pixelgram.android.feature.profile.usernameFiat
import com.pixelgram.android.feature.profile.usernameLink
import com.pixelgram.android.feature.profile.usernameOwner
import com.pixelgram.android.feature.profile.usernamePurchasePrice
import com.pixelgram.android.td.StoreSnapshot
import com.pixelgram.android.td.TdException
import com.pixelgram.android.td.UserInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class UsernameCardLogicTest {
    @Test fun linksHaveExactlyOneNormalizedUsername() {
        assertEquals("Alice", normalizeUsername("  @@Alice  "))
        assertEquals("https://t.me/Alice", usernameLink(" @Alice "))
    }

    @Test fun priceUsesRealSmallestCurrencyUnits() {
        assertEquals("12.345678901", usernameAmount(12345678901L, 9, Locale.US))
        assertEquals("\u00a51,234", usernameFiat(1234, "JPY", Locale.US))
        assertEquals("KWD1.234", usernameFiat(1234, "KWD", Locale.US).replace("\u00a0", ""))
        assertEquals("1.25 TON ≈ $123.45", usernamePurchasePrice(TdApi.CollectibleItemInfo(1700000000, "USD", 12345, "TON", 1250000000, ""), Locale.US))
        assertEquals("", usernamePurchasePrice(TdApi.CollectibleItemInfo(0, "", 0, "", 0, ""), Locale.US))
    }

    @Test fun typedOwnerDoesNotConfuseAUserAndChatWithTheSameId() {
        val user = UserInfo(42, "Right user", "", "alice", "", false, 0, 7, premium = false, verified = false, bot = false)
        val snapshot = StoreSnapshot(users = mapOf(42L to user), files = mapOf(7 to "user.png"))
        val chat = TdApi.Chat().apply { id = 42; title = "Right channel" }
        val lookup: (Long) -> TdApi.Chat? = { if (it == 42L) chat else null }
        assertEquals("Right user", usernameOwner(snapshot, TdApi.MessageSenderUser(42), lookup)?.title)
        assertEquals("user.png", usernameOwner(snapshot, TdApi.MessageSenderUser(42), lookup)?.photo)
        assertEquals("Right channel", usernameOwner(snapshot, TdApi.MessageSenderChat(42), lookup)?.title)
        assertNull(usernameOwner(snapshot, TdApi.MessageSenderUser(43), lookup))
    }

    @Test fun ordinaryNamesAndLookupErrorsStayDistinct() = runBlocking {
        for (error in listOf("COLLECTIBLE_NOT_FOUND", "COLLECTIBLE_INVALID")) {
            assertEquals(UsernameDetails.Plain, loadUsernameDetails("@alice") {
                assertEquals("alice", it)
                throw TdException(TdApi.Error(400, error))
            })
        }
        for (error in listOf(TdApi.Error(500, "TIMEOUT"), TdApi.Error(429, "FLOOD_WAIT"), TdApi.Error(400, "UNKNOWN"))) {
            assertEquals(UsernameDetails.Unavailable, loadUsernameDetails("alice") { throw TdException(error) })
        }
        val info = TdApi.CollectibleItemInfo(1700000000, "USD", 12345, "TON", 1250000000, "https://fragment.com/username/alice")
        assertSame(info, (loadUsernameDetails("alice") { info } as UsernameDetails.Collectible).info)
    }

    @Test fun cancelledLookupNeverTurnsIntoAPlainUsername() = runBlocking {
        val cancellation = CancellationException("Name changed")
        try {
            loadUsernameDetails("alice") { throw cancellation }
            fail("Cancellation must reach the sheet")
        } catch (caught: CancellationException) {
            assertSame(cancellation, caught)
        }
    }
}
