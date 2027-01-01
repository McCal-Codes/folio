package com.mccal.folio

import androidx.compose.foundation.pager.PagerState

/**
 * Home/drop indices stay zero based; Discover is logical page -1. [iconHold] hears of every animated scroll, so one
 * across several pages holds the icons still ([IconEffectHold.jump]).
 */
internal class LauncherPager(val state: PagerState, private val firstHome: Int, private val iconHold: IconEffectHold? = null,
    private val bandsState: androidx.compose.runtime.MutableState<HomeBands> = androidx.compose.runtime.mutableStateOf(HomeBands())) {
    /** How Home pages sit in the pager: one slot each, or (a widget-page window) two for a page with widgets. See [HomeBands]. */
    var bands: HomeBands
        get() = bandsState.value
        set(value) { bandsState.value = value }
    private val slot get() = state.currentPage - firstHome
    val currentPage get() = bands.pageOf(slot)
    val settledPage get() = bands.pageOf(state.settledPage - firstHome)
    /** Where the pager is between pages, in Home pages (2.25 is a quarter of the way from page 2 to page 3). Read it when drawing, not in composition. */
    val position get() = bands.positionOf(state.currentPage + state.currentPageOffsetFraction - firstHome)
    fun requestScrollToPage(page: Int) = state.requestScrollToPage(bands.slotOf(page) + firstHome)
    suspend fun scrollToPage(page: Int) = state.scrollToPage(bands.slotOf(page) + firstHome)
    suspend fun animateScrollToPage(page: Int) {
        val target = bands.slotOf(page) + firstHome
        if (iconHold == null) state.animateScrollToPage(target) else iconHold.jump(target) { state.animateScrollToPage(target) }
    }
    /**
     * A drag held at the window's edge turns one pager page, [edge] -1 or 1, among Home pages 0 to [lastPage]: through a page's widget
     * rows too, where they have a page of their own. False when there is no page that way.
     */
    suspend fun turnTowardEdge(edge: Int, lastPage: Int): Boolean {
        val next = (slot + edge).coerceIn(bands.slotOf(0, widgets = true), bands.slotOf(lastPage))
        if (next == slot) return false
        state.animateScrollToPage(next + firstHome)
        return true
    }
}

/** Whether Home [page] has anything in its widget rows (rows 0 and 1): an app, a folder or a widget. */
fun widgetRowsUsed(page: Int, slots: List<String?>, widgets: List<WidgetPlacement>): Boolean =
    (0 until 2 * GRID_COLUMNS).any { slots.getOrNull(homeCellIndex(page, it)) != null } || widgets.any { it.page == page && it.row < 2 }

/**
 * The pager page that keeps the person on the same Home page (and on its widget rows, if they were there and still have a page of
 * their own) when the slots change from [old] to [new]: a fold to the cover, a widget added to a page's first rows.
 */
fun slotAfterBandsChange(slot: Int, old: HomeBands, new: HomeBands): Int {
    val page = old.pageOf(slot)
    return new.slotOf(page, widgets = old.bandOf(slot) == HomeBand.WIDGETS)
}

/** What a Home pager page draws: the whole page, or on a widget-page window ([HomeGeometry.widgetPage]) its widget rows or its app rows. */
enum class HomeBand { ALL, WIDGETS, APPS }

/**
 * Pager slots (counted from the first Home page; Discover is -1) for Home pages and what follows them (the App Library). With no
 * [split], each Home page is one slot and a slot is its page. On a widget-page window [split] has one flag per Home page shown: a
 * page with something in its widget rows takes two slots, those rows and then its app rows; any other page one, its app rows.
 */
data class HomeBands(val split: List<Boolean> = emptyList()) {
    val banded get() = split.isNotEmpty()
    private fun extrasBefore(page: Int) = (0 until minOf(page, split.size)).count { split[it] }
    /** The slot of [page]'s app rows (or its widget rows, with [widgets], where they have their own). */
    fun slotOf(page: Int, widgets: Boolean = false): Int =
        if (page < 0) page else page + extrasBefore(page) + if (page < split.size && split[page] && !widgets) 1 else 0
    fun pageOf(slot: Int): Int {
        if (slot < 0 || !banded) return slot
        var start = 0
        split.forEachIndexed { page, two ->
            val width = if (two) 2 else 1
            if (slot < start + width) return page
            start += width
        }
        return split.size + (slot - start)
    }
    fun bandOf(slot: Int): HomeBand {
        if (!banded || slot < 0) return HomeBand.ALL
        val page = pageOf(slot)
        if (page >= split.size) return HomeBand.ALL
        return if (split[page] && slot == slotOf(page, widgets = true)) HomeBand.WIDGETS else HomeBand.APPS
    }
    /** Slots taken by [homePages] Home pages. */
    fun homeSlots(homePages: Int) = homePages + extrasBefore(homePages)
    /** A position between slots as one between Home pages: turning from a page's widget rows to its app rows stays on that page. */
    fun positionOf(slotPosition: Float): Float {
        if (!banded) return slotPosition
        val before = kotlin.math.floor(slotPosition).toInt()
        val from = pageOf(before)
        return from + (pageOf(before + 1) - from) * (slotPosition - before)
    }
}

/**
 * The native pager page that keeps the same logical page when the page left of Home appears or goes away (the Google app's answer about
 * Discover can arrive after Home has started), so the person stays on the Home page they were on instead of jumping one page.
 */
internal fun nativePageAfterFirstHomeChange(currentNativePage: Int, oldFirstHome: Int, newFirstHome: Int, nativePageCount: Int): Int =
    (currentNativePage + newFirstHome - oldFirstHome).coerceIn(0, (nativePageCount - 1).coerceAtLeast(0))
