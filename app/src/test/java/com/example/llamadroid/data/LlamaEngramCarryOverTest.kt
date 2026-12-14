package com.example.llamadroid.data

import com.example.llamadroid.service.ram.GgufModelShapeReader.TableInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LlamaEngramCarryOverTest {
    private val dims = listOf(1024L, 248320L)
    private val table = TableInfo(dims, 1)

    private fun carry(
        binding: Boolean = false, missing: Boolean = true, exists: Boolean = true,
        expected: List<Long>? = dims, info: TableInfo? = table
    ) = LlamaEngramCarryOver.shouldCarry(binding, missing, exists, expected, info)

    @Test fun carriesWhenDimsMatch() = assertTrue(carry())
    @Test fun acceptsPaddedTable() = assertTrue(carry(info = TableInfo(listOf(1024L, 248320L + 100), 1)))
    @Test fun existingBindingWins() = assertFalse(carry(binding = true))
    @Test fun ownShardPresentNoCarry() = assertFalse(carry(missing = false))
    @Test fun missingFileNoCarry() = assertFalse(carry(exists = false))
    @Test fun dimsMismatchNoCarry() = assertFalse(carry(info = TableInfo(listOf(512L, 248320L), 1)))
    @Test fun unknownExpectedNoCarry() = assertFalse(carry(expected = null))
    @Test fun multiTensorFileNoCarry() = assertFalse(carry(info = TableInfo(dims, 3)))
}
