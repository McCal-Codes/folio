package com.mccal.folio.market

/**
 * The three files a source publishes: the signed `entry.json`, the `index.json` it pins, and the signed `revoked.json`.
 * See docs/sdk/format-v1.md; the schemas are `entry.schema.json`, `index.schema.json` and `revoked.schema.json`.
 */
data class SourceEntry(val keyId: String, val timestamp: Long, val maxAge: Long, val index: FileRef) {
    /** The moment this entry stops being fresh; after it, Folio shows "Couldn't refresh" and keeps the cached index. */
    val staleAfter: Long get() = timestamp + maxAge

    companion object {
        const val MAX_CHARS = 4 * 1024
        const val MAX_INDEX_BYTES = 8 * 1024 * 1024
        val KEY_ID = Regex("^[0-9A-F]{16}\\z")
        private val TIMESTAMPS = 0L..4102444800L // up to 2100-01-01, matching the schema

        fun parse(text: String): ParseResult<SourceEntry> {
            val p = Problems()
            val json = parseStrictObject(text, MAX_CHARS, p) ?: return p.result { error("unreachable") }
            val f = Fields(json, "", p, setOf("\$schema", "format", "keyId", "timestamp", "maxAge", "index"))
            f.anyString("\$schema")
            f.formatOne()
            val keyId = f.string("keyId", true, KEY_ID, 16, "must be 16 uppercase hex characters")
            val timestamp = f.long("timestamp", true, TIMESTAMPS)
            // At least an hour, at most 30 days: a source can't freeze its index for longer than that.
            val maxAge = f.long("maxAge", true, 3600L..2592000L)
            val index = f.obj("index", true, setOf("path", "sha256", "size"))?.let(FileRef::read)
            return p.result { SourceEntry(keyId!!, timestamp!!, maxAge!!, index!!) }
        }
    }
}

/** A file pinned by path, hash and size, so a swapped file is refused before it's parsed. */
data class FileRef(val path: String, val sha256: String, val size: Int) {
    companion object {
        val SHA256 = Regex("^[0-9a-f]{64}\\z")

        internal fun read(f: Fields): FileRef? {
            val path = f.string("path", true, SAFE_PATH, MAX_PATH, "must be a relative path inside the source")
            val sha256 = f.string("sha256", true, SHA256, 64, "must be 64 lowercase hex characters")
            val size = f.long("size", true, 1L..SourceEntry.MAX_INDEX_BYTES.toLong())
            return if (path != null && sha256 != null && size != null) FileRef(path, sha256, size.toInt()) else null
        }
    }
}

/** A source's package list. Duplicated ids are kept as they come: a source may offer several versions of a package. */
data class RepoIndex(
    val name: LocalizedText,
    val description: LocalizedText?,
    val icon: String?,
    val issuesUrl: String?,
    val featured: List<FeaturedItem>,
    val packages: List<IndexPackage>,
    /** The source's banner carousel (0.7.0 beta 9), or null when it has none or the one it has can't be read. */
    val banners: SourceBanners? = null,
) {
    companion object {
        const val MAX_CHARS = 8 * 1024 * 1024
        const val MAX_PACKAGES = 5000
        const val MAX_FEATURED = 12

        fun parse(text: String): ParseResult<RepoIndex> {
            val p = Problems()
            val json = parseStrictObject(text, MAX_CHARS, p) ?: return p.result { error("unreachable") }
            val f = Fields(json, "", p, setOf("\$schema", "format", "name", "description", "icon", "issuesUrl", "featured", "packages", "banners"))
            f.anyString("\$schema")
            f.formatOne()
            val name = f.text("name", true)
            val description = f.text("description", false)
            val icon = f.string("icon", false, SAFE_PATH, MAX_PATH, "must be a relative path inside the source")
            val issuesUrl = f.string("issuesUrl", false, HTTPS_URL, MAX_URL, "must be an https:// link")
            val featured = f.objects("featured", false, maxItems = MAX_FEATURED)?.map { (i, item) ->
                val e = f.child(item, "${f.where("featured")}[$i]", setOf("package", "label", "image"))
                FeaturedItem(
                    packageId = e.string("package", true, PackageManifest.ID, PackageManifest.MAX_ID, "must be a package id"),
                    label = e.text("label", false),
                    image = e.string("image", false, SAFE_PATH, MAX_PATH, "must be a relative path inside the source"),
                )
            }
            val packages = f.objects("packages", true, maxItems = MAX_PACKAGES)?.mapNotNull { (i, item) ->
                IndexPackage.read(f, i, item)
            }
            val banners = if (json.has("banners")) SourceBanners.read(json.opt("banners"), p.ignored) else null
            return p.result {
                RepoIndex(name!!, description, icon, issuesUrl, featured.orEmpty().map { it.copy(packageId = it.packageId!!) }, packages!!, banners)
            }
        }
    }
}

/** A banner on Featured. [packageId] is null only while a broken entry is being reported. */
data class FeaturedItem(val packageId: String?, val label: LocalizedText?, val image: String?)

/**
 * A source's banner carousel: the index's optional `banners` (format-v1.md, "Banners"), modeled on Sileo's
 * `sileo-featured.json`. It rides in the index rather than a file of its own because the index is what the signed entry
 * pins by hash, so the banners are signed, fetched and cached with the list and follow its freshness rules, and an older
 * Folio skips the field as one it doesn't know.
 *
 * Read leniently: a banner that can't be read is left out, and a carousel that can't be read at all is null. Either way
 * the problem is reported as skipped, never as an error, so a broken banner can't take the source's packages down with it.
 */
data class SourceBanners(
    /** The size the author drew the banners at, in dp. Folio keeps its shape and fits it to the window. */
    val itemWidth: Int?,
    val itemHeight: Int?,
    /** The corner radius the author wants, in dp; null leaves it to the Market's look. */
    val cornerRadius: Int?,
    val items: List<SourceBanner>,
) {
    /** Width over height, when the author gave a size. */
    val aspect: Float? get() = if (itemWidth != null && itemHeight != null) itemWidth.toFloat() / itemHeight else null

    companion object {
        const val MAX_ITEMS = 12
        val WIDTHS = 100L..1200L
        val HEIGHTS = 50L..800L
        val RADII = 0L..48L

        /** Reads [value]; anything it can't use goes to [skipped] with where it was. */
        internal fun read(value: Any?, skipped: MutableList<String>): SourceBanners? {
            if (value !is org.json.JSONObject) { skipped += "banners: must be an object"; return null }
            val p = Problems()
            val f = Fields(value, "banners", p, setOf("itemSize", "cornerRadius", "items"))
            val size = f.obj("itemSize", false, setOf("width", "height"))
            val width = size?.long("width", true, WIDTHS)?.toInt()
            val height = size?.long("height", true, HEIGHTS)?.toInt()
            val radius = f.long("cornerRadius", false, RADII)?.toInt()
            val raw = f.objects("items", true, minItems = 1, maxItems = MAX_ITEMS)
            // The carousel's own fields have to be right before any banner is; a broken one is skipped whole.
            if (p.errors.isNotEmpty() || raw == null) {
                skipped += p.ignored + p.errors
                return null
            }
            skipped += p.ignored
            val items = raw.mapNotNull { (i, item) -> SourceBanner.read(item, "banners.items[$i]", skipped) }
            return SourceBanners(width, height, radius, items).takeIf { items.isNotEmpty() }
        }
    }
}

/**
 * One banner: a picture on the source, the words for it, and where it goes, either a package this source lists or an
 * https link. [image] is a path on the source like every other picture (format-v1.md, "Pictures"), so a banner can't
 * make the phone call anyone but the source.
 */
data class SourceBanner(val image: String, val title: LocalizedText, val packageId: String?, val url: String?) {
    companion object {
        internal fun read(json: org.json.JSONObject, at: String, skipped: MutableList<String>): SourceBanner? {
            val p = Problems()
            val f = Fields(json, at, p, setOf("image", "title", "package", "url"))
            val image = f.string("image", true, SAFE_PATH, MAX_PATH, "must be a relative path inside the source")
            val title = f.text("title", true)
            val packageId = f.string("package", false, PackageManifest.ID, PackageManifest.MAX_ID, "must be a package id")
            val url = f.string("url", false, HTTPS_URL, MAX_URL, "must be an https:// link")
            if (f.has("package") == f.has("url")) p.errors += "$at needs a package or a url, and only one"
            skipped += p.ignored + p.errors
            return if (p.errors.isEmpty() && image != null && title != null) SourceBanner(image, title, packageId, url) else null
        }
    }
}

/** Where a package was built from, so its page can show "Built from repo @ commit". */
data class Provenance(val repo: String, val commit: String, val workflow: String?)

/**
 * One package in an index: the copy of its manifest, plus where to download it.
 *
 * [manifest] is null when this Folio can't use the package ([needs] says why, for "Needs a newer Folio"); the entry is
 * still listed so the store can show it instead of silently hiding it.
 */
data class IndexPackage(
    val id: String,
    val version: DebVersion,
    val url: String?,
    val sha256: String?,
    val size: Int?,
    val provenance: Provenance?,
    val manifest: PackageManifest?,
    val needs: List<String> = emptyList(),
    /** The author's own signature over this package's id, version and bytes, when they published one. */
    val signedBy: AuthorSignature? = null,
    /**
     * For an app: the SHA-256 digests of the certificates it is signed with, lowercase hex, as `apksigner verify
     * --print-certs` prints them. Folio refuses a first install whose APK isn't signed by one of these.
     */
    val signerSha256: Set<String> = emptySet(),
    /** For an app: the lowest versionCode its APK may have. An APK below it is refused. */
    val versionCode: Long? = null,
    /**
     * [manifest] as the list wrote it, for Folio to keep when it checks an installed package against this listing
     * ([InstalledStore.keepManifest]). Null for a listing made in code.
     */
    val manifestText: String? = null,
) {
    /** True when [bytes] are the size and checksum this listing promised (a missing size or checksum promises nothing). */
    fun matches(bytes: ByteArray): Boolean =
        (size == null || bytes.size == size) && (sha256 == null || sha256Hex(bytes) == sha256)

    /** True when Folio has everything it needs to download and install this package. */
    val installable: Boolean get() = manifest != null && url != null && sha256 != null && size != null

    companion object {
        /** The most a listed package may be. An app of its own (`externalApp`) may be larger: see [MAX_APP_BYTES]. */
        const val MAX_PACKAGE_BYTES = 20 * 1024 * 1024

        /**
         * The most a listed app may be (McCal, 2026-10-06, "for now"): a Folio Dev debug build is about 80 MB. Only an
         * `externalApp` listing gets this; a package is still refused above [MAX_PACKAGE_BYTES], so the zip-bomb limits
         * on `.foliopkg` files (T7) are unchanged. An app is read into memory once to check its sha256, so this is
         * bounded by the phone's heap, not by the Market.
         */
        const val MAX_APP_BYTES = 100 * 1024 * 1024

        /** The most signer digests a listing may name: one per key of an APK signed by several. */
        const val MAX_SIGNERS = 8

        /** Android's versionCode is a long; JSON numbers are exact only this far. */
        const val MAX_VERSION_CODE = 9007199254740991L

        /** Why a listed package can't be used here: it names something this Folio doesn't have. */
        const val NEEDS_NEWER_FOLIO = "a newer Folio"
        private val RELATIVE_OR_HTTPS = Regex("^(https://\\S+|(?!/)(?!.*\\.\\.)[A-Za-z0-9._/-]+)\\z")
        private val REPO = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+\\z")
        private val COMMIT = Regex("^[0-9a-f]{7,40}\\z")

        internal fun read(parent: Fields, index: Int, json: org.json.JSONObject): IndexPackage? {
            val at = "${parent.where("packages")}[$index]"
            val f = parent.child(json, at, setOf("id", "version", "url", "sha256", "size", "provenance", "manifest", "signedBy", "signerSha256", "versionCode"))
            val p = parent.problems
            val id = f.string("id", true, PackageManifest.ID, PackageManifest.MAX_ID, "must be a package id")
            val version = PackageManifest.readVersion(f, "version")
            val url = f.string("url", false, RELATIVE_OR_HTTPS, MAX_URL, "must be an https:// link or a relative path")
            val sha256 = f.string("sha256", false, FileRef.SHA256, 64, "must be 64 lowercase hex characters")
            val size = f.long("size", false, 1L..MAX_APP_BYTES.toLong())
            if (f.has("url") != f.has("sha256") || f.has("url") != f.has("size")) {
                p.errors += "$at needs url, sha256 and size together, or none of them"
            }
            val provenance = f.obj("provenance", false, setOf("repo", "commit", "workflow"))?.let { pr ->
                val repo = pr.string("repo", true, REPO, 200, "must look like owner/repo")
                val commit = pr.string("commit", true, COMMIT, 40, "must be a commit hash")
                val workflow = pr.string("workflow", false, maxLength = 200)
                if (repo != null && commit != null) Provenance(repo, commit, workflow) else null
            }
            // The copy of the manifest is parsed with the same reader as the real file inside the package.
            val embedded = if (!f.has("manifest")) null.also { p.errors += "$at.manifest is required" } else {
                when (val parsed = PackageManifest.parse(json.optJSONObject("manifest")?.toString() ?: "")) {
                    is ParseResult.Ok -> {
                        parsed.ignored.forEach { p.ignored += "$at.manifest.$it" }
                        parsed.value
                    }
                    is ParseResult.Unsupported -> null.also { p.ignored += "$at needs a newer Folio (${parsed.needs.joinToString()})" }
                    is ParseResult.Invalid -> null.also { parsed.errors.take(3).forEach { e -> p.errors += "$at.manifest: $e" } }
                }
            }
            if (id != null && version != null && embedded != null) {
                if (embedded.id != id) p.errors += "$at.id doesn't match the manifest's id"
                if (embedded.version != version) p.errors += "$at.version doesn't match the manifest's version"
            }
            // Only an app may be bigger than a package can be: the listing says which it is, so check here, not at download.
            if (size != null && size > MAX_PACKAGE_BYTES && embedded != null && PackageKind.EXTERNAL_APP !in embedded.kinds) {
                p.errors += "$at.size: a package can be at most ${MAX_PACKAGE_BYTES / 1024 / 1024} MB (only an app may be larger)"
            }
            if (id == null || version == null) return null
            val needs = when {
                embedded == null && f.has("manifest") -> listOf(NEEDS_NEWER_FOLIO)
                // A kind this Folio reads but won't install: the listing says so instead of offering Get.
                embedded != null && embedded.kinds.any { it.reserved } -> embedded.kinds.filter { it.reserved }.map { it.id }
                else -> emptyList()
            }
            val signedBy = AuthorSignature.read(f, at)
            if (signedBy != null && sha256 == null) {
                p.errors += "$at.signedBy needs the package's sha256 to sign over"
            }
            val signers = f.strings("signerSha256", false, minItems = 1, maxItems = MAX_SIGNERS, unique = true) { value, where ->
                f.checkString(value, where, FileRef.SHA256, 64, "must be 64 lowercase hex characters")
            }
            val versionCode = f.long("versionCode", false, 1L..MAX_VERSION_CODE)
            if ((f.has("signerSha256") || f.has("versionCode")) && !f.has("url")) {
                p.errors += "$at.signerSha256 and versionCode describe an APK, so they need its url"
            }
            return IndexPackage(
                id, version, url, sha256, size?.toInt(), provenance, embedded, needs, signedBy,
                signerSha256 = signers.orEmpty().toSet(), versionCode = versionCode,
                manifestText = json.optJSONObject("manifest")?.toString()?.takeIf { embedded != null },
            )
        }
    }
}

/**
 * A signed list of packages (and sources) to turn off, with the reason to show the user. [incompatible] is ADR 0013's
 * breakage found after publishing: versions that don't work with a range of Folio releases.
 */
data class RevocationList(
    val timestamp: Long,
    val packages: List<RevokedPackage>,
    val sources: List<RevokedSource>,
    val incompatible: List<IncompatiblePackage> = emptyList(),
) {
    /** Why [id] at [version] doesn't work with [folio], or null when nothing says so. */
    fun incompatibleReason(id: String, version: DebVersion, folio: FolioVersion): String? = incompatible.firstOrNull { entry ->
        entry.id == id && entry.folio.matches(folio) && entry.versions.any { it == null || DebVersion.parse(it)?.equals(version) == true }
    }?.reason

    /** The reason [id] at [version] is revoked, or null when it isn't. `"*"` in the list means every version. */
    fun reasonFor(id: String, version: DebVersion): String? = packages.firstOrNull { entry ->
        entry.id == id && entry.versions.any { it == null || DebVersion.parse(it)?.equals(version) == true }
    }?.reason

    /**
     * Why a source was pulled. The address is compared with and without its last slash: Folio stores every source
     * address ending in one, and nothing tells a publisher their list has to spell it that way.
     */
    fun reasonForSource(url: String): String? {
        val wanted = url.trimEnd('/')
        return sources.firstOrNull { it.url.trimEnd('/').equals(wanted, ignoreCase = true) }?.reason
    }

    companion object {
        const val MAX_CHARS = 1024 * 1024
        const val MAX_ENTRIES = 5000
        const val MAX_VERSIONS = 64
        private val VERSION_OR_ANY = Regex("^(\\*|([0-9]+:)?[0-9][A-Za-z0-9.+~]*(-[A-Za-z0-9.+~]+)?)\\z")

        fun parse(text: String): ParseResult<RevocationList> {
            val p = Problems()
            val json = parseStrictObject(text, MAX_CHARS, p) ?: return p.result { error("unreachable") }
            val f = Fields(json, "", p, setOf("\$schema", "format", "timestamp", "packages", "sources", "incompatible"))
            f.anyString("\$schema")
            f.formatOne()
            val timestamp = f.long("timestamp", true, 0L..4102444800L)
            val packages = f.objects("packages", true, maxItems = MAX_ENTRIES)?.map { (i, item) ->
                val e = f.child(item, "${f.where("packages")}[$i]", setOf("id", "versions", "reason"))
                val id = e.string("id", true, PackageManifest.ID, PackageManifest.MAX_ID, "must be a package id")
                // null stands for "*": every version of this package.
                val versions = e.strings("versions", true, minItems = 1, maxItems = MAX_VERSIONS) { value, itemAt ->
                    e.checkString(value, itemAt, VERSION_OR_ANY, DebVersion.MAX_LENGTH, "must be a version or *")
                }?.map { if (it == "*") null else it }
                val reason = e.string("reason", true, maxLength = 200)
                RevokedPackage(id.orEmpty(), versions.orEmpty(), reason.orEmpty())
            }
            val sources = f.objects("sources", false, maxItems = MAX_ENTRIES)?.map { (i, item) ->
                val e = f.child(item, "${f.where("sources")}[$i]", setOf("url", "reason"))
                RevokedSource(
                    url = e.string("url", true, HTTPS_URL, MAX_URL, "must be an https:// link").orEmpty(),
                    reason = e.string("reason", true, maxLength = 200).orEmpty(),
                )
            }
            val incompatible = f.objects("incompatible", false, maxItems = MAX_ENTRIES)?.mapNotNull { (i, item) ->
                val e = f.child(item, "${f.where("incompatible")}[$i]", setOf("id", "versions", "folio", "reason"))
                val id = e.string("id", true, PackageManifest.ID, PackageManifest.MAX_ID, "must be a package id")
                val versions = e.strings("versions", true, minItems = 1, maxItems = MAX_VERSIONS) { value, itemAt ->
                    e.checkString(value, itemAt, VERSION_OR_ANY, DebVersion.MAX_LENGTH, "must be a version or *")
                }?.map { if (it == "*") null else it }
                val folio = e.string("folio", true, maxLength = 40)?.let { raw ->
                    FolioRelation.parse(raw) ?: null.also { p.errors += "${e.where("folio")} must look like (>= 0.8.0)" }
                }
                val reason = e.string("reason", true, maxLength = 200)
                if (id != null && versions != null && folio != null && reason != null) IncompatiblePackage(id, versions, folio, reason) else null
            }
            return p.result { RevocationList(timestamp!!, packages!!, sources.orEmpty(), incompatible.orEmpty()) }
        }
    }
}

/** [versions] of [id] don't work with the Folio releases [folio] matches; a null version means every version. */
data class IncompatiblePackage(val id: String, val versions: List<String?>, val folio: FolioRelation, val reason: String)

/** `(>= 0.8.0)`: a Folio release range, with dpkg's operators. `0.8` is read as `0.8.0`. */
data class FolioRelation(val op: PackageRelation.Op, val version: FolioVersion) {
    fun matches(folio: FolioVersion): Boolean {
        val c = folio.compareTo(version)
        return when (op) {
            PackageRelation.Op.EARLIER -> c < 0
            PackageRelation.Op.EARLIER_OR_EQUAL -> c <= 0
            PackageRelation.Op.EQUAL -> c == 0
            PackageRelation.Op.LATER_OR_EQUAL -> c >= 0
            PackageRelation.Op.LATER -> c > 0
        }
    }

    override fun toString() = "(${op.token} $version)"

    companion object {
        private val PATTERN = Regex("^\\((<<|<=|=|>=|>>) ([0-9]{1,9}\\.[0-9]{1,9}(?:\\.[0-9]{1,9})?)\\)\\z")

        fun parse(text: String): FolioRelation? {
            val (token, raw) = PATTERN.find(text)?.destructured ?: return null
            val version = FolioVersion.parse(if (raw.count { it == '.' } == 1) "$raw.0" else raw) ?: return null
            return FolioRelation(PackageRelation.Op.entries.first { it.token == token }, version)
        }
    }
}

/** [versions] holds the revoked versions; a null entry means every version. */
data class RevokedPackage(val id: String, val versions: List<String?>, val reason: String)

data class RevokedSource(val url: String, val reason: String)
