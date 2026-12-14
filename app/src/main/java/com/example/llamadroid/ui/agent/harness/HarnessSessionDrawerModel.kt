package com.example.llamadroid.ui.agent.harness

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Pure model for the sessions drawer: filtering, search, sorting and date grouping. */
enum class HarnessDrawerFilter { ALL, RUNNING, NEEDS_YOU, ARCHIVED }

enum class HarnessDrawerSort { RECENT, TITLE }

data class HarnessDrawerCounts(
    val all: Int,
    val running: Int,
    val needsYou: Int,
    val archived: Int,
) {
    fun of(filter: HarnessDrawerFilter): Int = when (filter) {
        HarnessDrawerFilter.ALL -> all
        HarnessDrawerFilter.RUNNING -> running
        HarnessDrawerFilter.NEEDS_YOU -> needsYou
        HarnessDrawerFilter.ARCHIVED -> archived
    }
}

/** Date bucket of a drawer group. [Unknown] (no timestamp) always sorts last; [Flat] is used for title sort. */
sealed interface HarnessDrawerBucket {
    data object Today : HarnessDrawerBucket
    data object Yesterday : HarnessDrawerBucket
    data class Date(val day: LocalDate) : HarnessDrawerBucket
    data object Unknown : HarnessDrawerBucket
    data object Flat : HarnessDrawerBucket
    /** Group-by-project mode: one bucket per project (display name; ids are not shown). */
    data class Project(val id: String, val name: String) : HarnessDrawerBucket
    /** Group-by-project mode: sessions that no known project owns. */
    data object NoProject : HarnessDrawerBucket
}

data class HarnessDrawerGroup(
    val bucket: HarnessDrawerBucket,
    val sessions: List<HarnessSessionUiState>,
)

internal fun harnessDrawerCounts(
    sessions: List<HarnessSessionUiState>,
    attention: Map<String, HarnessSessionAttentionUi>,
): HarnessDrawerCounts {
    val active = sessions.filterNot { it.isArchived }
    return HarnessDrawerCounts(
        all = active.size,
        running = active.count { it.isRunning },
        needsYou = active.count { (attention[it.id]?.total ?: 0) > 0 },
        archived = sessions.count { it.isArchived },
    )
}

internal fun harnessDrawerFilter(
    sessions: List<HarnessSessionUiState>,
    attention: Map<String, HarnessSessionAttentionUi>,
    filter: HarnessDrawerFilter,
    query: String,
    sort: HarnessDrawerSort,
): List<HarnessSessionUiState> {
    val needle = query.trim()
    val filtered = sessions.filter { session ->
        val matchesFilter = when (filter) {
            HarnessDrawerFilter.ALL -> !session.isArchived
            HarnessDrawerFilter.RUNNING -> !session.isArchived && session.isRunning
            HarnessDrawerFilter.NEEDS_YOU -> !session.isArchived && (attention[session.id]?.total ?: 0) > 0
            HarnessDrawerFilter.ARCHIVED -> session.isArchived
        }
        matchesFilter && (needle.isEmpty() ||
            session.title.contains(needle, ignoreCase = true) ||
            session.projectFolder.contains(needle, ignoreCase = true))
    }
    return when (sort) {
        HarnessDrawerSort.RECENT -> filtered.sortedByDescending { it.updatedAtMs ?: Long.MIN_VALUE }
        HarnessDrawerSort.TITLE -> filtered.sortedBy { it.title.lowercase() }
    }
}

internal fun harnessDrawerBucket(
    updatedAtMs: Long?,
    nowMs: Long,
    zone: ZoneId,
): HarnessDrawerBucket {
    if (updatedAtMs == null) return HarnessDrawerBucket.Unknown
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val day = Instant.ofEpochMilli(updatedAtMs).atZone(zone).toLocalDate()
    return when {
        day == today -> HarnessDrawerBucket.Today
        day == today.minusDays(1) -> HarnessDrawerBucket.Yesterday
        else -> HarnessDrawerBucket.Date(day)
    }
}

/** Groups already-ordered sessions by date bucket (RECENT) or one flat group (TITLE). Unknown goes last. */
internal fun harnessDrawerGroups(
    ordered: List<HarnessSessionUiState>,
    sort: HarnessDrawerSort,
    nowMs: Long,
    zone: ZoneId,
): List<HarnessDrawerGroup> {
    if (ordered.isEmpty()) return emptyList()
    if (sort == HarnessDrawerSort.TITLE) return listOf(HarnessDrawerGroup(HarnessDrawerBucket.Flat, ordered))
    val groups = LinkedHashMap<HarnessDrawerBucket, MutableList<HarnessSessionUiState>>()
    ordered.forEach { groups.getOrPut(harnessDrawerBucket(it.updatedAtMs, nowMs, zone)) { mutableListOf() }.add(it) }
    val unknown = groups.remove(HarnessDrawerBucket.Unknown)
    val result = groups.map { HarnessDrawerGroup(it.key, it.value) }.toMutableList()
    if (unknown != null) result += HarnessDrawerGroup(HarnessDrawerBucket.Unknown, unknown)
    return result
}

/** Sessions owned by [project] (all sessions when null). */
internal fun harnessDrawerProjectSessions(
    sessions: List<HarnessSessionUiState>,
    project: HarnessProjectUi?,
): List<HarnessSessionUiState> = if (project == null) sessions else sessions.filter(project::containsThread)

/** Project display name for a session: the owning project's title, else the last path segment of its folder. */
internal fun harnessDrawerProjectName(
    session: HarnessSessionUiState,
    projects: List<HarnessProjectUi>,
): String = projects.firstOrNull { it.containsThread(session) }?.title?.takeIf { it.isNotBlank() }
    ?: session.projectFolder.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').ifBlank { session.projectFolder }

/**
 * Groups already-ordered sessions by owning project, in the project list order (the list is already
 * sorted by title); sessions without a project come last. Row order inside a group is preserved.
 * With [includeEmptyProjects] a project that owns no session still gets an (empty) group so its
 * "+" stays reachable.
 */
internal fun harnessDrawerProjectGroups(
    ordered: List<HarnessSessionUiState>,
    projects: List<HarnessProjectUi>,
    includeEmptyProjects: Boolean = false,
): List<HarnessDrawerGroup> {
    if (ordered.isEmpty() && !includeEmptyProjects) return emptyList()
    val remaining = ordered.toMutableList()
    val result = mutableListOf<HarnessDrawerGroup>()
    projects.forEach { project ->
        val owned = remaining.filter(project::containsThread)
        if (owned.isNotEmpty() || includeEmptyProjects) {
            remaining.removeAll(owned.toSet())
            result += HarnessDrawerGroup(HarnessDrawerBucket.Project(project.id, project.title), owned)
        }
    }
    if (remaining.isNotEmpty()) result += HarnessDrawerGroup(HarnessDrawerBucket.NoProject, remaining)
    return result
}

/**
 * Empty project groups to append below date-ordered or flat lists. Only for the unfiltered
 * overview: an active filter or search would otherwise list projects that cannot match it.
 */
internal fun harnessDrawerEmptyProjectGroups(
    scopedSessions: List<HarnessSessionUiState>,
    projects: List<HarnessProjectUi>,
    filter: HarnessDrawerFilter,
    query: String,
): List<HarnessDrawerGroup> {
    if (filter != HarnessDrawerFilter.ALL || query.isNotBlank()) return emptyList()
    return projects
        .filter { project -> scopedSessions.none(project::containsThread) }
        .map { HarnessDrawerGroup(HarnessDrawerBucket.Project(it.id, it.title), emptyList()) }
}
