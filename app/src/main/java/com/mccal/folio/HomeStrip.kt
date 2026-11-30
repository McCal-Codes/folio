package com.mccal.folio

import androidx.annotation.StringRes

/**
 * What sits above the dock at rest: the Search button (the default, like iOS), the page dots, or nothing. The dots
 * come back for a moment while you swipe, drag the strip or edit Home, whichever is chosen, so no way to reach a page
 * is lost. Before this there was only a switch for the Search button; its old value is still written beside this one,
 * so going back to an older Folio keeps Home as it was.
 */
enum class HomeStrip(val key: String, @StringRes val label: Int) {
    SEARCH("search", R.string.home_strip_search),
    DOTS("dots", R.string.home_strip_dots),
    NOTHING("nothing", R.string.home_strip_nothing);

    companion object {
        /** The saved choice; a state saved before this existed only knew whether the Search button was on. */
        fun read(saved: String?, legacySearchPill: Boolean): HomeStrip =
            entries.firstOrNull { it.key == saved } ?: if (legacySearchPill) SEARCH else DOTS
    }
}

/** Whether the Search button is what sits above the dock (it also decides if the rail shows its own search control). */
val LauncherState.searchPill get() = homeStrip == HomeStrip.SEARCH

/** What the strip draws this moment. */
internal enum class StripView { PILL, DOTS, EMPTY }

/**
 * [idle] is true when Home is at rest on a page: not editing, dragging, scrubbing or mid swipe. Away from rest the dots
 * show. A phone that chose Nothing but can't use it (a supporter code that ran out while the option was still in
 * beta) shows the dots rather than a strip with no way to tell where you are.
 */
internal fun stripView(strip: HomeStrip, idle: Boolean, nothingOpen: Boolean): StripView {
    val chosen = if (strip == HomeStrip.NOTHING && !nothingOpen) HomeStrip.DOTS else strip
    return when {
        !idle -> StripView.DOTS
        chosen == HomeStrip.SEARCH -> StripView.PILL
        chosen == HomeStrip.NOTHING -> StripView.EMPTY
        else -> StripView.DOTS
    }
}

/** What the bottom strip (the Discover button, the Search pill or page dots, and the library button) shows. */
internal enum class DiscoverStrip { NORMAL, EMPTY, HOME }

/**
 * Whether the side rail draws its Back to Home control: the rail is there outside the App Library and while nothing is being
 * dragged, and while Home is edited it holds Add and Done instead (a rail with the edit controls, or an unfolded window).
 */
internal fun railShowsBackToHome(inLibrary: Boolean, dragging: Boolean, editing: Boolean, editOnRail: Boolean, expanded: Boolean): Boolean =
    !inLibrary && !dragging && !(editing && (editOnRail || expanded))

/**
 * On Google Discover (the page left of Home, in Discover mode) you are already there, so the Discover button and the page list are
 * noise: the strip shows nothing when the rail has Back to Home, and a single Back to Home icon when it does not, so the page
 * always has exactly one. Everywhere else, including Today View on the left, the strip is as it always was.
 */
internal fun discoverStrip(onDiscover: Boolean, railHasBack: Boolean): DiscoverStrip = when {
    !onDiscover -> DiscoverStrip.NORMAL
    railHasBack -> DiscoverStrip.EMPTY
    else -> DiscoverStrip.HOME
}
