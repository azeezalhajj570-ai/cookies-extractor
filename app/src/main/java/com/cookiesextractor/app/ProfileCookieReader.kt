package com.cookiesextractor.app

/**
 * Cookie extraction against an injected header source so tests can prove the
 * in-app path does not hard-code a global jar.
 */
fun interface CookieHeaderSource {
    fun getCookie(url: String): String?
}

class ProfileCookieReader(private val source: CookieHeaderSource) {
    fun flat(url: String?): String = url?.let { source.getCookie(it) }.orEmpty()

    fun structured(loadedUrl: String?, extraUrls: List<String>): String? {
        val sources = listOfNotNull(
            loadedUrl?.let { it to source.getCookie(it) },
        ) + extraUrls.map { it to source.getCookie(it) }
        val cookies = CookieCollector.collect(sources)
        if (cookies.isEmpty()) return null
        return CookieCollector.toJson(cookies)
    }
}
