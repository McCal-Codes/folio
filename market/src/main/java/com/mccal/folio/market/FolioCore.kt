package com.mccal.folio.market

/**
 * Folio itself, as a package a manifest can depend on: `"depends": ["com.mccal.folio (>= 0.7.0~beta.9)"]`.
 *
 * It is a provided package, like dpkg's `firmware`: the running app declares it, and it is never downloaded, stored,
 * listed or removed. Its version is the app's versionName in Debian order, so a package can name a Folio beta, which
 * `minFolio` (three numbers) can't. The id is the same for every build of Folio, because it names the platform, not
 * the app id; the app ids themselves are reserved too, so no source can list a package under any of them.
 */
object FolioCore {
    const val ID = "com.mccal.folio"

    /** Ids no source may list a package under: Folio's own, and the app ids of its other builds. */
    val RESERVED: Set<String> = setOf(ID, "$ID.dev", "$ID.profile")

    private val DEV = Regex("""^(\d+(?:\.\d+){2,3})[.\-]dev(.*)$""")

    /**
     * The app's versionName in Debian order, or null when it can't be read as one (and then nothing that depends on
     * Folio installs). A prerelease sorts below its release: `0.7.0-beta.9` is `0.7.0~beta.9`, a rollback build
     * `0.6.9-rollback.1` is `0.6.9~rollback.1` (it runs old code), and a development build `0.7.0-dev` or `0.7.0.dev`
     * is `0.7.0~dev`. A hotfix such as `0.6.9.2` stays as it is.
     */
    fun version(versionName: String): DebVersion? {
        // Build metadata (Folio Dev's `0.7.1-beta.1+1425`, REL-11) never orders versions, as in SemVer.
        val name = versionName.trim().substringBefore('+')
        val debian = DEV.matchEntire(name)?.let { "${it.groupValues[1]}~dev${it.groupValues[2]}" } ?: name.replaceFirst('-', '~')
        return DebVersion.parse(debian)
    }

    /** A version the way a person reads it: `0.7.0~beta.9` is "0.7.0 beta 9", `0.7.0~dev` is "0.7.0 dev". */
    fun display(version: DebVersion): String =
        version.text.replace(Regex("""~([A-Za-z]+)\.?(\d*)""")) { m -> " " + m.groupValues[1] + (m.groupValues[2].takeIf { it.isNotEmpty() }?.let { " $it" } ?: "") }

    /** The lowest Folio [relations] accept, for "Needs Folio 0.7.0 beta 9 or later", or null when none sets a floor. */
    fun floor(relations: List<PackageRelation>): DebVersion? =
        relations.filter { it.op == PackageRelation.Op.LATER_OR_EQUAL || it.op == PackageRelation.Op.LATER || it.op == PackageRelation.Op.EQUAL }.mapNotNull { it.version }.maxOrNull()
}
