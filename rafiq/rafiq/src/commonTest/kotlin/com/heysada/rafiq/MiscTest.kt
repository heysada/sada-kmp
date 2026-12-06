package com.heysada.rafiq

import com.heysada.rafiq.chat.linkHost
import com.heysada.rafiq.chat.shownValue
import com.heysada.rafiq.net.resolveUrl
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MiscTest {
    @Test
    fun fileLinksResolveAgainstTheBase() {
        assertEquals("https://a.example/v1/chats/files/x", resolveUrl("https://a.example/api", "/v1/chats/files/x"))
        assertEquals("https://a.example/api/v1/chats/files/x", resolveUrl("https://a.example/api/", "v1/chats/files/x"))
        assertEquals("https://cdn.example/x.png", resolveUrl("https://a.example", "https://cdn.example/x.png"))
    }

    @Test
    fun aRecordsIsoTimeReadsAsADateAndTime() {
        assertEquals("at 2026-10-16T04:39:50.064192Z", shownValue("2026-10-16T04:39:50.064192Z") { "at $it" })
        assertEquals("at 2026-10-15T21:59:27.099946Z", shownValue("2026-10-15 21:59:27.099946+00:00") { "at $it" })
        assertEquals("2026-10-16", shownValue("2026-10-16") { "never" })
        assertEquals("Yes", shownValue("Yes") { "never" })
    }

    @Test
    fun aRecordsWebAddressShowsAsItsHost() {
        assertEquals("facebook.com", linkHost("https://www.facebook.com/f.hidarh?comment_id=Y29t"))
        assertNull(linkHost("javascript:alert(1)"))
        assertNull(linkHost("Yes"))
    }
}
