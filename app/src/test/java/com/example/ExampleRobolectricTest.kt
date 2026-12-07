package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.client.AntigravityLocalClient
import com.example.oauth.OAuthBridgeManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Antigravity", appName)
    }

    @Test
    fun `oauth url validator allows google loopback and rejects untrusted hosts`() {
        val valid = "https://accounts.google.com/o/oauth2/v2/auth?client_id=test&redirect_uri=http%3A%2F%2F127.0.0.1%3A45123%2Foauth%2Fcallback"
        val evilHost = "https://evil.example.com/o/oauth2/v2/auth?client_id=test"
        val evilRedirect = "https://accounts.google.com/o/oauth2/v2/auth?client_id=test&redirect_uri=https%3A%2F%2Fevil.example.com%2Fsteal"

        assertTrue(OAuthBridgeManager.isTrustedOAuthUrl(valid, 45123))
        assertFalse(OAuthBridgeManager.isTrustedOAuthUrl(evilHost, 45123))
        assertFalse(OAuthBridgeManager.isTrustedOAuthUrl(evilRedirect, 45123))
    }

    @Test
    fun `unified diff parser counts additions and deletions accurately`() {
        val client = AntigravityLocalClient()
        val patch = """
            --- a/src/App.kt
            +++ b/src/App.kt
            @@ -1,3 +1,4 @@
             package demo
            -val port = 8080
            +val port = 0
            +val host = "127.0.0.1"
        """.trimIndent()

        val diff = client.parseUnifiedDiff(patch, "fallback.kt")
        assertEquals("src/App.kt", diff.filePath)
        assertEquals(2, diff.additions)
        assertEquals(1, diff.deletions)
    }
}
