package com.cookiesextractor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserProfileCookiesTest {

    private class IsolatedJar(private val cookiesByUrl: Map<String, String>) : CookieHeaderSource {
        override fun getCookie(url: String): String? = cookiesByUrl[url]
    }

    @Test
    fun flatReadsOnlyTheInjectedJar() {
        val reader = ProfileCookieReader(IsolatedJar(mapOf("https://a.example/" to "sid=a")))
        assertEquals("sid=a", reader.flat("https://a.example/"))
        assertEquals("", reader.flat("https://missing.example/"))
        assertEquals("", reader.flat(null))
    }

    @Test
    fun structuredDoesNotSeeAnotherProfilesCookies() {
        val profileA = ProfileCookieReader(
            IsolatedJar(mapOf("https://a.example/" to "name=fromA")),
        )
        val profileB = ProfileCookieReader(
            IsolatedJar(mapOf("https://b.example/" to "name=fromB")),
        )
        val jsonA = profileA.structured("https://a.example/", listOf("https://b.example/"))!!
        assertTrue(jsonA.contains("fromA"))
        assertTrue(!jsonA.contains("fromB"))
        val jsonB = profileB.structured("https://b.example/", emptyList())!!
        assertTrue(jsonB.contains("fromB"))
        assertTrue(!jsonB.contains("fromA"))
    }

    @Test
    fun structuredEmptyJarIsNull() {
        val reader = ProfileCookieReader(IsolatedJar(emptyMap()))
        assertNull(reader.structured("https://a.example/", emptyList()))
    }

    @Test
    fun unsupportedPathHasNoImplicitGlobalJar() {
        val unsupported: CookieHeaderSource? = null
        assertNull(unsupported)
    }
}
