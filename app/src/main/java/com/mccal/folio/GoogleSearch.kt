package com.mccal.folio

import android.app.SearchManager
import android.content.Intent
import android.os.Bundle

/** Public search entry point; no query is submitted and no private Google component is named. */
internal fun googleSearchIntent() = Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH)
    .setPackage(DiscoverClient.GOOGLE_PACKAGE)
    .putExtra(SearchManager.QUERY, "")
    .putExtra(SearchManager.APP_DATA, Bundle().apply { putString("source", "launcher-search") })

/** Whether the Google app answers Folio's search hand-off, so setup only asks what Search opens where there is a choice to make. */
internal fun googleSearchAvailable(context: android.content.Context): Boolean =
    runCatching { context.packageManager.resolveActivity(googleSearchIntent(), 0) != null }.getOrDefault(false)
