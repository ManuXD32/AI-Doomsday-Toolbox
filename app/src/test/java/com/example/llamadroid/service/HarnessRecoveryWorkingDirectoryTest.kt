package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Test

class HarnessRecoveryWorkingDirectoryTest {
    private val root = "/workspace/projects"

    @Test fun projectFolderInsideTheProjectsMountIsUsed() {
        assertEquals("$root/demo", harnessRecoveryWorkingDirectory("$root/demo", root))
        assertEquals("$root/demo/src", harnessRecoveryWorkingDirectory("$root/demo/src/", root))
        assertEquals(root, harnessRecoveryWorkingDirectory(root, root))
    }

    @Test fun anythingElseFallsBackToTheProjectsRoot() {
        assertEquals(root, harnessRecoveryWorkingDirectory(null, root))
        assertEquals(root, harnessRecoveryWorkingDirectory("", root))
        assertEquals(root, harnessRecoveryWorkingDirectory("/etc", root))
        assertEquals(root, harnessRecoveryWorkingDirectory("/workspace/projects-evil", root))
        assertEquals(root, harnessRecoveryWorkingDirectory("$root/../etc", root))
        assertEquals(root, harnessRecoveryWorkingDirectory("$root/a\nb", root))
    }
}
