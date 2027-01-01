package app.hushpod

import org.junit.Assert.assertEquals
import org.junit.Test

class ListenAddressTest {
    @Test
    fun theWebPlayerUsesTheSameServerAsTheApp() {
        assertEquals("play.hushpod.app", listenAddress("https://api.hushpod.app"))
        assertEquals("play.hushpod.app", listenAddress(" https://API.hushpod.app/ "))
        assertEquals("beta.hushpod.app", listenAddress("https://staging.example.workers.dev"))
        assertEquals("beta.hushpod.app", listenAddress("http://api.hushpod.app.example.com"))
        assertEquals("beta.hushpod.app", listenAddress(""))
    }
}
