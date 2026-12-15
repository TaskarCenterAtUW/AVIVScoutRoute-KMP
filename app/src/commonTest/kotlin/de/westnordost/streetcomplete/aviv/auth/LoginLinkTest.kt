package de.westnordost.streetcomplete.aviv.auth

import de.westnordost.streetcomplete.aviv.workspace.Environment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class LoginLinkTest {

    @Test fun `portal links of all environments`() {
        assertEquals(
            LoginLink.Valid(Environment.PROD, "abc"),
            parseLoginLink("https://portal.tdei.us/app-link/?code=abc&env=prod")
        )
        assertEquals(
            LoginLink.Valid(Environment.STAGE, "abc"),
            parseLoginLink("https://portal-stage.tdei.us/app-link/?code=abc&env=stage")
        )
        assertEquals(
            LoginLink.Valid(Environment.DEV, "abc"),
            parseLoginLink("https://portal-dev.tdei.us/app-link?env=DEV&code=abc")
        )
    }

    @Test fun `environment falls back to the one of the host`() {
        assertEquals(
            LoginLink.Valid(Environment.STAGE, "abc"),
            parseLoginLink("https://portal-stage.tdei.us/app-link/?code=abc")
        )
    }

    @Test fun `avivscr links`() {
        assertEquals(LoginLink.Valid(Environment.DEV, "abc"), parseLoginLink("avivscr://?env=dev&code=abc"))
        assertEquals(LoginLink.Valid(Environment.STAGE, "abc"), parseLoginLink("avivscr://login?code=abc&env=stage"))
        assertEquals(LoginLink.Valid(Environment.PROD, "abc"), parseLoginLink("avivscr://?code=abc"))
    }

    @Test fun `code is decoded`() {
        assertEquals(
            LoginLink.Valid(Environment.PROD, "a.b-c_d+e/f="),
            parseLoginLink("https://portal.tdei.us/app-link/?code=a.b-c_d%2Be%2Ff%3D&env=prod#x")
        )
    }

    @Test fun `without code`() {
        assertEquals(LoginLink.WithoutCode, parseLoginLink("https://portal.tdei.us/app-link/?env=prod"))
        assertEquals(LoginLink.WithoutCode, parseLoginLink("https://portal.tdei.us/app-link/?code=&env=prod"))
        assertEquals(LoginLink.WithoutCode, parseLoginLink("avivscr://"))
    }

    @Test fun `invalid`() {
        assertEquals(LoginLink.Invalid, parseLoginLink("avivscr://?code=abc&env=moon"))
        assertEquals(LoginLink.Invalid, parseLoginLink("avivscr://?code=%zz&env=dev"))
    }

    @Test fun `a code is never sent to another environment than its host's`() {
        assertEquals(LoginLink.Invalid, parseLoginLink("https://portal-dev.tdei.us/app-link/?code=abc&env=prod"))
        assertEquals(LoginLink.Invalid, parseLoginLink("https://portal.tdei.us/app-link/?code=abc&env=stage"))
    }

    @Test fun `other links`() {
        for (uri in listOf(
            "",
            "geo:47.6,-122.3",
            "streetcomplete://s?q=1",
            "https://streetcomplete.app/s?q=1",
            "https://portal.tdei.us/login?code=abc",
            "https://portal.tdei.us/app-linked?code=abc",
            "https://evil.example/app-link/?code=abc",
            "https://portal.tdei.us.evil.example/app-link/?code=abc",
            "https://portal.tdei.us@evil.example/app-link/?code=abc",
            "http://portal.tdei.us/app-link/?code=abc",
        )) {
            assertNull(parseLoginLink(uri), uri)
            assertFalse(isLoginLink(uri), uri)
        }
    }

    @Test fun `toString doesn't contain the code`() {
        assertFalse("secret" in LoginLink.Valid(Environment.DEV, "secret").toString())
    }
}
