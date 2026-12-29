package com.skyfire.piano.ui

import com.skyfire.piano.platform.LauncherIcon
import com.skyfire.piano.platform.LauncherIcons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherIconsTest {

    @Test
    fun `四套图标一共八个别名且不重复`() {
        val aliases = LauncherIcons.allAliasClasses()
        assertEquals(8, aliases.size)
        assertEquals(8, aliases.toSet().size)
    }

    @Test
    fun `动态取色和静态版指向不同的别名`() {
        LauncherIcons.all.forEach { icon ->
            val dynamic = LauncherIcons.aliasFor(icon.id, true)
            val static = LauncherIcons.aliasFor(icon.id, false)
            assertNotEquals(dynamic, static)
            assertTrue(static.endsWith("Static"))
            assertTrue(dynamic.endsWith("MainActivityAlias${icon.aliasSuffix}"))
        }
    }

    @Test
    fun `未知 id 回落到默认图标`() {
        assertEquals("default", LauncherIcons.find("nope").id)
        assertEquals("default", LauncherIcons.find(null).id)
    }
}
