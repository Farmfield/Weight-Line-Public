package se.farmfield.weightline.report

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import se.farmfield.weightline.zepp.ZeppSession

@RunWith(AndroidJUnit4::class)
class ZeppSessionStoreTest {
    @Test fun tokenRoundTripsEncryptedAndDisconnectRemovesIt() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ZeppSessionStore(context)
        val previous = store.load()
        val session = ZeppSession("synthetic-zepp-session-token", "synthetic-zepp-user", "SE")
        try {
            store.save(session)
            assertEquals(session, store.load())
            val encrypted = context.getSharedPreferences("weightline_secure_tokens", Context.MODE_PRIVATE)
                .getString("zepp_web_session_v1", "").orEmpty()
            assertTrue(encrypted.contains(":"))
            assertFalse(encrypted.contains(session.token))
            assertFalse(encrypted.contains(session.userId))
            store.clear()
            assertNull(store.load())
        } finally {
            if (previous == null) store.clear() else store.save(previous)
        }
    }
}
