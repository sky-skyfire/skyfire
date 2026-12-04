package com.skyfire.piano

import com.skyfire.piano.data.CloudException
import com.skyfire.piano.data.CloudHttpPolicy
import com.skyfire.piano.data.CloudPlugin
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudHttpPolicyTest {

    private fun plugin(base: String) = CloudPlugin(
        id = "policy-test",
        name = "policy-test",
        api = "http",
        base = base,
        indexPath = "/list.json",
        songPath = "/song.json",
    )

    @Test
    fun `HTTPS 永远放行，HTTP 默认拒绝`() {
        CloudHttpPolicy.allowHttp = false
        CloudHttpPolicy.ensure(plugin("https://cloud.example.com"))

        assertThrows(CloudException::class.java) {
            CloudHttpPolicy.ensure(plugin("http://cloud.example.com"))
        }
    }

    @Test
    fun `base 校验按开关接受 HTTP 或 HTTPS`() {
        assertTrue(CloudPlugin.baseAllowed("https://cloud.example.com", false))
        assertFalse(CloudPlugin.baseAllowed("http://cloud.example.com", false))
        assertTrue(CloudPlugin.baseAllowed("http://cloud.example.com", true))
        assertFalse(CloudPlugin.baseAllowed("http://cloud.example.com/some-path", true))
    }

    @Test
    fun `打开开关后 HTTP 放行，关闭后立即恢复拒绝`() {
        val http = plugin("http://cloud.example.com")
        try {
            CloudHttpPolicy.allowHttp = true
            CloudHttpPolicy.ensure(http)

            CloudHttpPolicy.allowHttp = false
            assertThrows(CloudException::class.java) {
                CloudHttpPolicy.ensure(http)
            }
        } finally {
            CloudHttpPolicy.allowHttp = false
        }
    }
}
