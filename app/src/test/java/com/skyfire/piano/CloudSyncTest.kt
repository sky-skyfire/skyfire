package com.skyfire.piano

import com.skyfire.piano.data.CloudSync
import org.junit.Assert.assertEquals
import org.junit.Test

class CloudSyncTest {

    @Test
    fun `没有缓存必须拉全量`() {
        assertEquals(
            CloudSync.Plan.Fetch(null),
            CloudSync.plan(false, true, null, null),
        )
        assertEquals(
            CloudSync.Plan.Fetch(null),
            CloudSync.plan(false, false, null, "rev1"),
        )
    }

    @Test
    fun `没有版本接口保持旧行为`() {
        assertEquals(
            CloudSync.Plan.Fetch(null),
            CloudSync.plan(true, false, "static", null),
        )
    }

    @Test
    fun `版本相同只读缓存`() {
        assertEquals(
            CloudSync.Plan.UseCache,
            CloudSync.plan(true, true, "60753-1-2", "60753-1-2"),
        )
    }

    @Test
    fun `版本接口失败时先用缓存`() {
        assertEquals(
            CloudSync.Plan.UseCache,
            CloudSync.plan(true, true, "60753-1-2", null),
        )
    }

    @Test
    fun `版本不同才拉全量并带回版本号`() {
        assertEquals(
            CloudSync.Plan.Fetch("60753-9-9"),
            CloudSync.plan(true, true, "60753-1-2", "60753-9-9"),
        )
    }
}
