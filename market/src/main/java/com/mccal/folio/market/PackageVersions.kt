package com.mccal.folio.market

/**
 * Which versions of one package the Market offers, and what it holds back. Pure rules with no screen and no phone in
 * them, so each can be tested on its own. The screens, the update notice and automatic updates all read these.
 *
 * A source may list several versions of one package ([RepoIndex] keeps duplicated ids as they come). `~beta` sorts
 * below the final version (dpkg), so a tester on a beta moves to the final release by an ordinary update.
 */
object PackageVersions {
    /** A pre-release: `1.1~beta1`. Only a person who turned on "Get betas" for that package is offered one. */
    fun isBeta(version: DebVersion): Boolean = "~beta" in version.text

    /**
     * The listing that stands for the package in a list: the newest, leaving betas out unless [betas] is on. A package
     * that has only betas is still listed (as it always was), so this falls back to the newest of all.
     */
    fun <T> head(listings: List<T>, betas: Boolean, version: (T) -> DebVersion): T? =
        listings.filter { betas || !isBeta(version(it)) }.maxByOrNull(version) ?: listings.maxByOrNull(version)

    /**
     * Whether [candidate] may be offered as an update to [installed]: newer than what is on the phone, a beta only
     * when [betas] is on, and newer than any version the person went back from ([wentBackFrom]). A version gone back
     * from is not offered or installed by itself again until a newer one exists. Turning betas off only stops offers:
     * nothing here ever moves to an older version.
     */
    fun offered(candidate: DebVersion, installed: DebVersion?, betas: Boolean, wentBackFrom: DebVersion?): Boolean =
        installed != null && candidate > installed &&
            (betas || !isBeta(candidate)) &&
            (wentBackFrom == null || candidate > wentBackFrom)

    /** One line of a package page's Versions list. */
    data class Row(
        val version: DebVersion,
        /** The newest version shown, with the betas the person turned on. */
        val newest: Boolean,
        val installed: Boolean,
        val beta: Boolean,
        /** True when "Go back" is offered: older than what is installed, and nothing stops it being installed. */
        val goBack: Boolean,
        /** True when "Update" is offered: newer than what is installed. The only way forward again after going back, until a newer version is out. */
        val update: Boolean = false,
    )

    /** One version the source lists, and whether it could be installed here (downloadable, readable, not pulled, approved, compatible). */
    data class Listed(val version: DebVersion, val installable: Boolean)

    /**
     * The Versions list, newest first, from what the source really lists. A beta is left out unless [betas] is on or
     * it is the installed version. The same version listed twice is one row.
     */
    fun rows(listed: List<Listed>, installed: DebVersion?, betas: Boolean): List<Row> {
        val shown = listed.groupBy { it.version }.map { (version, same) -> Listed(version, same.any { it.installable }) }
            .filter { betas || !isBeta(it.version) || it.version == installed }
            .sortedByDescending { it.version }
        return shown.mapIndexed { i, it ->
            Row(
                version = it.version, newest = i == 0, installed = it.version == installed, beta = isBeta(it.version),
                goBack = installed != null && it.version < installed && it.installable,
                update = installed != null && it.version > installed && it.installable,
            )
        }
    }

    /**
     * Whether the page may say "Your settings: Kept". It is true where an update, or going back, moves a change in
     * place instead of taking it off and putting it on again: a tweak bundle's settings and a page effect's choice
     * ([PackageInstaller.updateKeepingSettings] and the launcher's `canUpdateInPlace`). A theme, a layout or a
     * wallpaper is put on again, so it says nothing about settings rather than promise one.
     */
    fun settingsKept(kinds: Set<PackageKind>): Boolean = PackageKind.TWEAK_BUNDLE in kinds || PackageKind.PAGE_EFFECT in kinds
}
