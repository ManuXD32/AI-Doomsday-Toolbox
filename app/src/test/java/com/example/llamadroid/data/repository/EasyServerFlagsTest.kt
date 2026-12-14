package com.example.llamadroid.data.repository

import org.junit.Assert.assertEquals
import org.junit.Test

class EasyServerFlagsTest {
    @Test fun `flags are added once when missing`() {
        assertEquals("--slots --metrics", withEasyServerFlags(null))
        assertEquals("--foo 1 --slots --metrics", withEasyServerFlags("--foo 1"))
        assertEquals("--metrics --slots", withEasyServerFlags("--metrics"))
    }

    @Test fun `existing flags are not duplicated and duplicates collapse`() {
        assertEquals("--slots --metrics", withEasyServerFlags("--slots --metrics"))
        assertEquals("--slots --metrics", withEasyServerFlags("--slots --metrics --slots --metrics"))
        assertEquals("--a --slots -b 2 --metrics", collapseEasyServerFlags("--a --slots -b 2 --metrics --slots"))
    }

    @Test fun `collapse leaves blank and unrelated flags alone`() {
        assertEquals(null, collapseEasyServerFlags(null))
        assertEquals("--foo bar", collapseEasyServerFlags("--foo bar"))
    }
}
