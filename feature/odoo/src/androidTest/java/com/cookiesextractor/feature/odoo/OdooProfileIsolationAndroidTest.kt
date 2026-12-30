package com.cookiesextractor.feature.odoo

import android.os.Build
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.cookiesextractor.core.platform.WebViewProfileNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Live Chromium ProfileStore isolation acceptance test for Stage 2b.
 *
 * NOTE: Requires a real Android device or emulator with a WebView supporting
 * [WebViewFeature.MULTI_PROFILE]. Compiling this test does NOT prove isolation;
 * it must be executed via `./gradlew :feature:odoo:connectedDebugAndroidTest`
 * and pass on-device before Stage 2b can be marked complete.
 */
@RunWith(AndroidJUnit4::class)
class OdooProfileIsolationAndroidTest {

    private val xUrl = "https://x.com"
    private val odooUrl = "https://azeez-tech.com"

    @Test
    fun realChromiumProfilesAreStrictlyIsolatedAndSurviveRecreate() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext

        var multiProfileSupported = false
        instrumentation.runOnMainSync {
            multiProfileSupported = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        }
        assumeTrue(
            "Device WebView does not support MULTI_PROFILE (API ${Build.VERSION.SDK_INT}); cannot verify isolation.",
            multiProfileSupported,
        )

        var cmWebView: WebView? = null
        var odooWebView: WebView? = null
        try {
            // 1. Bind two real WebViews to "cm_primary" and "odoo_19"
            var cmCookieManager: CookieManager? = null
            var odooCookieManager: CookieManager? = null
            instrumentation.runOnMainSync {
                cmWebView = WebView(context).also {
                    WebViewCompat.setProfile(it, WebViewProfileNames.COOKIE_MANAGER_PRIMARY)
                    cmCookieManager = WebViewCompat.getProfile(it).cookieManager
                    cmCookieManager!!.setAcceptCookie(true)
                }
                odooWebView = WebView(context).also {
                    WebViewCompat.setProfile(it, WebViewProfileNames.ODOO_19)
                    odooCookieManager = WebViewCompat.getProfile(it).cookieManager
                    odooCookieManager!!.setAcceptCookie(true)
                }
            }
            assertNotNull(cmCookieManager)
            assertNotNull(odooCookieManager)

            // Seed distinct cookies in each profile
            setCookieBlocking(instrumentation, cmCookieManager!!, xUrl, "auth_token=cm_test_token; Path=/; Secure")
            setCookieBlocking(instrumentation, odooCookieManager!!, odooUrl, "session_id=odoo_test_session; Path=/; Secure")

            assertTrue(getCookieBlocking(instrumentation, cmCookieManager!!, xUrl).orEmpty().contains("auth_token=cm_test_token"))
            assertTrue(getCookieBlocking(instrumentation, odooCookieManager!!, odooUrl).orEmpty().contains("session_id=odoo_test_session"))
            // Cross-profile read must not leak
            assertNull(getCookieBlocking(instrumentation, cmCookieManager!!, odooUrl))
            assertNull(getCookieBlocking(instrumentation, odooCookieManager!!, xUrl))

            // 2. Clear Cookie Manager profile -> Odoo session must survive
            removeAllCookiesBlocking(instrumentation, cmCookieManager!!)
            assertNull(getCookieBlocking(instrumentation, cmCookieManager!!, xUrl))
            assertTrue(getCookieBlocking(instrumentation, odooCookieManager!!, odooUrl).orEmpty().contains("session_id=odoo_test_session"))

            // 3. Re-seed Cookie Manager, clear Odoo profile -> Cookie Manager session must survive
            setCookieBlocking(instrumentation, cmCookieManager!!, xUrl, "auth_token=cm_test_token_2; Path=/; Secure")
            removeAllCookiesBlocking(instrumentation, odooCookieManager!!)
            assertNull(getCookieBlocking(instrumentation, odooCookieManager!!, odooUrl))
            assertTrue(getCookieBlocking(instrumentation, cmCookieManager!!, xUrl).orEmpty().contains("auth_token=cm_test_token_2"))

            // 4. Destroy & recreate WebViews (same process check; true cold-start requires manual/kill test)
            instrumentation.runOnMainSync {
                cmWebView?.destroy()
                odooWebView?.destroy()
                cmWebView = null
                odooWebView = null

                val cmAgain = ProfileStore.getInstance()
                    .getOrCreateProfile(WebViewProfileNames.COOKIE_MANAGER_PRIMARY)
                    .cookieManager
                val odooAgain = ProfileStore.getInstance()
                    .getOrCreateProfile(WebViewProfileNames.ODOO_19)
                    .cookieManager
                assertEquals(
                    true,
                    cmAgain.getCookie(xUrl)?.contains("auth_token=cm_test_token_2") == true,
                )
                assertTrue(odooAgain.getCookie(odooUrl).isNullOrEmpty())
            }
        } finally {
            instrumentation.runOnMainSync {
                cmWebView?.destroy()
                odooWebView?.destroy()
            }
        }
    }

    private fun setCookieBlocking(
        instrumentation: android.app.Instrumentation,
        cm: CookieManager,
        url: String,
        value: String,
    ) {
        val latch = CountDownLatch(1)
        instrumentation.runOnMainSync {
            cm.setCookie(url, value) {
                cm.flush()
                latch.countDown()
            }
        }
        assertTrue("Timed out waiting for setCookie", latch.await(5, TimeUnit.SECONDS))
    }

    private fun removeAllCookiesBlocking(
        instrumentation: android.app.Instrumentation,
        cm: CookieManager,
    ) {
        val latch = CountDownLatch(1)
        instrumentation.runOnMainSync {
            cm.removeAllCookies {
                cm.flush()
                latch.countDown()
            }
        }
        assertTrue("Timed out waiting for removeAllCookies", latch.await(5, TimeUnit.SECONDS))
    }

    private fun getCookieBlocking(
        instrumentation: android.app.Instrumentation,
        cm: CookieManager,
        url: String,
    ): String? {
        var result: String? = null
        instrumentation.runOnMainSync {
            result = cm.getCookie(url)
        }
        return result
    }
}
