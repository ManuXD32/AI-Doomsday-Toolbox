package com.example.llamadroid.ui.ai.llama.servers

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DragSafeTapTest {
    @Test fun horizontalSwipeIsDrag() = assertTrue(isDragBeyondSlop(700f, 0f, 8f))
    @Test fun smallJitterIsTap() = assertFalse(isDragBeyondSlop(3f, 3f, 8f))
}
