package com.mccal.folio

import com.mccal.folio.market.MarketPrefs

/**
 * Which version of the Market's guide to show. The guide is four cards (what a package is, where packages come from,
 * Get/update/undo, and a page for people coming from iOS); the first time the Market opens it ends on the Featured
 * style question as well.
 */
internal enum class MarketGuideMode {
    /** The first open: the four cards, then "Choose how Featured looks". */
    FULL,
    /** Someone who already saw the older two-step welcome: the four cards once, without the style question. */
    CARDS,
    /** Opened again from Featured: the four cards, ending on Done. Back on the first card closes it. */
    REOPENED;

    /** How many steps there are, for the dots and the "n of 4" label. */
    val steps: Int get() = if (this == FULL) CARDS_COUNT + 1 else CARDS_COUNT

    /** Whether the last step is the Featured style question rather than a card. */
    val asksStyle: Boolean get() = this == FULL

    companion object {
        const val CARDS_COUNT = 4
    }
}

/** When the guide shows itself, and what finishing it remembers. Kept apart from the screen so it can be tested plainly. */
internal object MarketGuide {
    /** What to show when the Market opens: the whole welcome, the cards alone, or nothing. */
    fun onOpen(prefs: MarketPrefs): MarketGuideMode? = when {
        !prefs.introductionSeen -> MarketGuideMode.FULL
        !prefs.packageGuideSeen -> MarketGuideMode.CARDS
        else -> null
    }

    /** Finishing or skipping, from any card, means the guide never opens by itself again. */
    fun finish(prefs: MarketPrefs) {
        prefs.introductionSeen = true
        prefs.packageGuideSeen = true
    }
}
