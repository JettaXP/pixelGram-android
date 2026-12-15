package com.pixelgram.android

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.account.Accounts
import com.pixelgram.android.td.TdClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AccountsTest {
    @Test fun delayedProfileUpdateAndLogoutStayWithOriginalAccount() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val prefs = context.getSharedPreferences("accounts", Application.MODE_PRIVATE)
        prefs.edit().putString("ids", "0,1").putInt("active", 0).commit()
        val old = TdClient(context, this, offline = true)
        prefs.edit().putInt("active", 1).commit()
        val current = TdClient(context, this, offline = true)
        Accounts.remember(context, current.accountId, "Beta", "2", 22)
        Accounts.remember(context, old.accountId, "Alpha", "1", 11)
        Accounts.forgetActive(context, old.accountId)
        assertEquals(1, Accounts.active(context))
        assertEquals(listOf("Alpha", "Beta"), Accounts.all(context).map { it.name })
        assertEquals(listOf(11L, 22L), Accounts.all(context).map { it.userId })
    }
}
