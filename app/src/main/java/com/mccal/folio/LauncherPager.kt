package com.mccal.folio

import androidx.compose.foundation.pager.PagerState

/**
 * Home/drop indices stay zero based; Discover is logical page -1. [iconHold] hears of every animated scroll, so one
 * across several pages holds the icons still ([IconEffectHold.jump]).
 */
internal class LauncherPager(val state: PagerState, private val firstHome: Int, private val iconHold: IconEffectHold? = null) {
    val currentPage get() = state.currentPage - firstHome
    val settledPage get() = state.settledPage - firstHome
    /** Where the pager is between pages, in Home pages (2.25 is a quarter of the way from page 2 to page 3). Read it when drawing, not in composition. */
    val position get() = state.currentPage + state.currentPageOffsetFraction - firstHome
    fun requestScrollToPage(page: Int) = state.requestScrollToPage(page + firstHome)
    suspend fun scrollToPage(page: Int) = state.scrollToPage(page + firstHome)
    suspend fun animateScrollToPage(page: Int) {
        val target = page + firstHome
        if (iconHold == null) state.animateScrollToPage(target) else iconHold.jump(target) { state.animateScrollToPage(target) }
    }
}

/**
 * The native pager page that keeps the same logical page when the page left of Home appears or goes away (the Google app's answer about
 * Discover can arrive after Home has started), so the person stays on the Home page they were on instead of jumping one page.
 */
internal fun nativePageAfterFirstHomeChange(currentNativePage: Int, oldFirstHome: Int, newFirstHome: Int, nativePageCount: Int): Int =
    (currentNativePage + newFirstHome - oldFirstHome).coerceIn(0, (nativePageCount - 1).coerceAtLeast(0))
