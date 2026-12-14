package com.example.llamadroid.ui.agent.harness

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class HarnessSessionDrawerModelTest {
    private val zone: ZoneId = ZoneOffset.UTC
    private val now = LocalDate.of(2026, 12, 2).atStartOfDay(zone).toInstant().toEpochMilli() + 12 * 3_600_000L
    private val day = 24 * 3_600_000L

    private fun s(
        id: String,
        title: String = id,
        project: String = "proj",
        at: Long? = now,
        running: Boolean = false,
        archived: Boolean = false,
    ) = HarnessSessionUiState(
        id = id, title = title, projectFolder = project, backendLabel = "Local",
        updatedAtMs = at, isRunning = running, isArchived = archived,
    )

    private val attention = mapOf("n" to HarnessSessionAttentionUi(questions = 1))

    @Test
    fun countsExcludeArchivedFromAll() {
        val list = listOf(s("a", running = true), s("n"), s("z", archived = true))
        val counts = harnessDrawerCounts(list, attention)
        assertEquals(HarnessDrawerCounts(all = 2, running = 1, needsYou = 1, archived = 1), counts)
    }

    @Test
    fun filtersAndSearch() {
        val list = listOf(s("a", title = "Alpha", running = true), s("n", project = "docs-site"), s("z", archived = true))
        fun f(filter: HarnessDrawerFilter, q: String = "") =
            harnessDrawerFilter(list, attention, filter, q, HarnessDrawerSort.RECENT).map { it.id }
        assertEquals(listOf("a", "n"), f(HarnessDrawerFilter.ALL))
        assertEquals(listOf("a"), f(HarnessDrawerFilter.RUNNING))
        assertEquals(listOf("n"), f(HarnessDrawerFilter.NEEDS_YOU))
        assertEquals(listOf("z"), f(HarnessDrawerFilter.ARCHIVED))
        assertEquals(listOf("a"), f(HarnessDrawerFilter.ALL, "alp"))
        assertEquals(listOf("n"), f(HarnessDrawerFilter.ALL, "DOCS"))
    }

    @Test
    fun sortRecentAndTitle() {
        val list = listOf(s("old", title = "b", at = now - 3 * day), s("new", title = "C"), s("none", title = "a", at = null))
        assertEquals(
            listOf("new", "old", "none"),
            harnessDrawerFilter(list, emptyMap(), HarnessDrawerFilter.ALL, "", HarnessDrawerSort.RECENT).map { it.id },
        )
        assertEquals(
            listOf("none", "old", "new"),
            harnessDrawerFilter(list, emptyMap(), HarnessDrawerFilter.ALL, "", HarnessDrawerSort.TITLE).map { it.id },
        )
    }

    @Test
    fun bucketsTodayYesterdayDateAndUnknownLast() {
        val list = listOf(s("t"), s("y", at = now - day), s("d", at = now - 5 * day), s("u", at = null))
        val groups = harnessDrawerGroups(list, HarnessDrawerSort.RECENT, now, zone)
        assertEquals(
            listOf(
                HarnessDrawerBucket.Today,
                HarnessDrawerBucket.Yesterday,
                HarnessDrawerBucket.Date(LocalDate.of(2026, 11, 27)),
                HarnessDrawerBucket.Unknown,
            ),
            groups.map { it.bucket },
        )
    }

    @Test
    fun titleSortIsFlat() {
        val groups = harnessDrawerGroups(listOf(s("a"), s("b", at = null)), HarnessDrawerSort.TITLE, now, zone)
        assertEquals(listOf(HarnessDrawerBucket.Flat), groups.map { it.bucket })
    }

    private val withChat = HarnessProjectUi("p1", "Alpha", "/a", "Local", threadIds = setOf("c1"))
    private val empty = HarnessProjectUi("p2", "Beta", "/b", "Local")

    @Test
    fun emptyProjectsStayListedInProjectGrouping() {
        val ordered = listOf(s("c1"))
        val groups = harnessDrawerProjectGroups(ordered, listOf(withChat, empty), includeEmptyProjects = true)
        assertEquals(listOf("p1", "p2"), groups.map { (it.bucket as HarnessDrawerBucket.Project).id })
        assertEquals(emptyList<String>(), groups[1].sessions.map { it.id })
        // Default keeps the old behaviour: no empty groups.
        assertEquals(1, harnessDrawerProjectGroups(ordered, listOf(withChat, empty)).size)
        // No sessions at all still lists every project when asked to.
        assertEquals(2, harnessDrawerProjectGroups(emptyList(), listOf(withChat, empty), true).size)
    }

    @Test
    fun emptyProjectGroupsOnlyForUnfilteredOverview() {
        val sessions = listOf(s("c1"))
        val projects = listOf(withChat, empty)
        val groups = harnessDrawerEmptyProjectGroups(sessions, projects, HarnessDrawerFilter.ALL, "")
        assertEquals(listOf("p2"), groups.map { (it.bucket as HarnessDrawerBucket.Project).id })
        assertEquals(emptyList<HarnessDrawerGroup>(), harnessDrawerEmptyProjectGroups(sessions, projects, HarnessDrawerFilter.RUNNING, ""))
        assertEquals(emptyList<HarnessDrawerGroup>(), harnessDrawerEmptyProjectGroups(sessions, projects, HarnessDrawerFilter.ALL, "x"))
    }
}
