package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A release Folio installs only what an approved developer signed (owner decision, 14 Dec 2026), whichever way a
 * package arrives: from a source, as an update, staged for a batch, as a shared file, or out of a backup. Folio Dev,
 * which passes no list, keeps installing unsigned work.
 */
class ApprovedDevelopersTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
    private val cabinetDir = File(root, "docs/sdk/source/packages/cabinet")
    private val id = "com.mccal.folio.cabinet"

    private val approvedDev = newKeyPair()
    private val stranger = newKeyPair()
    private val developers = ApprovedDevelopers(listOf(publicKey(approvedDev)))

    /** Applies everything and remembers it, so a refusal can be shown to have touched nothing. */
    private class Host : PackageHost {
        override val capabilities: Set<Capability> = Capability.entries.toSet()
        val applied = mutableListOf<PackageChange>()
        override fun apply(change: PackageChange): String {
            applied += change
            return "before"
        }
        override fun restore(change: PackageChange, snapshot: String) {}
    }

    private class Phone(developers: ApprovedDevelopers?, val store: InstalledStore = InstalledStore(MemoryStore())) {
        val host = Host()
        val installer = PackageInstaller(store, host, authors = AuthorTrust(MemoryStore()), developers = developers)
    }

    private fun newKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    private fun publicKey(pair: KeyPair) = Base64.getEncoder().encodeToString(pair.public.encoded)

    private fun sign(pair: KeyPair, payload: String) = Base64.getEncoder().encodeToString(
        Signature.getInstance(SourceKey.ALGORITHM).run {
            initSign(pair.private)
            update(payload.toByteArray())
            sign()
        },
    )

    private fun version(text: String) = requireNotNull(DebVersion.parse(text))

    /** Cabinet's files at [version], as a package carries them. */
    private fun files(version: String = "1.0.0"): Map<String, ByteArray> = listOf("manifest.json", "depiction.json", "tweaks.json")
        .associateWith { name ->
            var text = File(cabinetDir, name).readText()
            if (name == "manifest.json") text = text.replace(Regex("\"version\": \"[0-9.]+\""), "\"version\": \"$version\"")
            text.toByteArray()
        }

    /** [files] with a `signature.json` inside, the way a developer signs a package they share as a file. */
    private fun signedFiles(pair: KeyPair, version: String = "1.0.0"): Map<String, ByteArray> {
        val files = files(version)
        val signature = sign(pair, AuthorSignature.filesPayload(id, version(version), files))
        return files + (AuthorSignature.FILE to """{"key": "${publicKey(pair)}", "signature": "$signature"}""".toByteArray())
    }

    private fun zip(files: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** A source's listing for [bytes], signed by [by] (or naming [by]'s key over a signature from [signedWith]). */
    private fun listing(bytes: ByteArray, by: KeyPair?, signedWith: KeyPair? = by, version: String = "1.0.0", sha256: String? = sha256Hex(bytes)) =
        IndexPackage(
            id = id, version = version(version), url = "packages/cabinet.foliopkg", sha256 = sha256, size = bytes.size,
            provenance = null, manifest = null,
            signedBy = by?.let { AuthorSignature(publicKey(it), sign(signedWith!!, AuthorSignature.payload(id, version(version), sha256Hex(bytes)))) },
        )

    private fun refused(result: InstallResult) {
        assertTrue("expected a refusal for an unapproved developer, got $result", result is InstallResult.Failed && result.reason == InstallResult.Reason.UNAPPROVED)
    }

    @Test fun `Folio Dev, with no list, installs unsigned work as before`() {
        val phone = Phone(developers = null)
        assertTrue(phone.installer.install(zip(files()), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
    }

    @Test fun `an unsigned file is refused, and nothing on Home or in the list changes`() {
        val phone = Phone(developers)
        refused(phone.installer.install(zip(files()), origin = InstalledPackage.Origin.FILE))
        assertTrue(phone.host.applied.isEmpty())
        assertNull(phone.store.find(id))
    }

    @Test fun `a file an approved developer signed installs`() {
        val phone = Phone(developers)
        assertTrue(phone.installer.install(zip(signedFiles(approvedDev)), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
    }

    @Test fun `a file signed by anyone else is refused`() {
        refused(Phone(developers).installer.install(zip(signedFiles(stranger)), origin = InstalledPackage.Origin.FILE))
    }

    @Test fun `a listing an approved developer signed installs, and one nobody signed does not`() {
        val bytes = zip(files())
        assertTrue(Phone(developers).installer.install(bytes, expected = listing(bytes, approvedDev)) is InstallResult.Installed)
        refused(Phone(developers).installer.install(bytes, expected = listing(bytes, by = null)))
        refused(Phone(developers).installer.install(bytes, expected = listing(bytes, stranger)))
    }

    @Test fun `an approved key named over someone else's signature is refused before anything is read`() {
        val bytes = zip(files())
        val result = Phone(developers).installer.install(bytes, expected = listing(bytes, by = approvedDev, signedWith = stranger))
        assertTrue("$result", result is InstallResult.Failed && result.reason == InstallResult.Reason.AUTHOR)
    }

    @Test fun `an approved key a listing names without a checksum to check it over counts for nothing`() {
        val bytes = zip(files())
        refused(Phone(developers).installer.install(bytes, expected = listing(bytes, approvedDev, sha256 = null)))
    }

    @Test fun `a package installed before the rule keeps working but gets no unsigned update`() {
        val store = InstalledStore(MemoryStore())
        val before = Phone(developers = null, store = store)
        assertTrue(before.installer.install(zip(files("1.0.0")), origin = InstalledPackage.Origin.FILE) is InstallResult.Installed)
        val now = Phone(developers, store = store)
        val update = zip(files("1.0.1"))
        refused(now.installer.updateKeepingSettings(update, expected = listing(update, by = null, version = "1.0.1")))
        refused(now.installer.install(update, expected = listing(update, by = null, version = "1.0.1")))
        assertEquals(version("1.0.0"), store.find(id)?.version)
        assertTrue(store.find(id)?.enabled == true)
    }

    @Test fun `staging for a batch or an automatic update refuses the same way`() {
        val bytes = zip(files())
        val staged = Phone(developers).installer.stage(bytes, expected = listing(bytes, by = null))
        assertTrue("$staged", staged is PackageInstaller.StageResult.Stop)
        refused((staged as PackageInstaller.StageResult.Stop).result)
        assertTrue(Phone(developers).installer.stage(bytes, expected = listing(bytes, approvedDev)) is PackageInstaller.StageResult.Ok)
    }

    @Test fun `a backup from another phone brings an unsigned package back off, and Try Again can't turn it on`() {
        val old = Phone(developers = null)
        old.installer.install(zip(files()), origin = InstalledPackage.Origin.FILE)
        val backup = old.store.export()

        val phone = Phone(developers)
        val restored = phone.installer.restoreBackup(backup, "couldn't put it back", unapprovedReason = "not approved") {}!!
        assertEquals(listOf(id), restored.failed.map { it.id })
        val record = requireNotNull(phone.store.find(id))
        assertFalse(record.enabled)
        assertEquals(InstalledPackage.OffCause.UNAPPROVED, record.offCause)
        assertEquals("not approved", record.disabledReason)
        assertTrue(phone.host.applied.isEmpty())
        assertFalse(phone.installer.enable(id))
        assertTrue(phone.host.applied.isEmpty())
    }

    @Test fun `an unsigned package a backup carries no manifest for is held as unapproved, not as needing a check`() {
        // A backup from before backups carried manifests: "needs a check" would let a manifest found later turn it on.
        val old = Phone(developers = null)
        old.installer.install(zip(files()), origin = InstalledPackage.Origin.FILE)
        val bare = org.json.JSONObject(old.store.export()).apply { remove("manifests") }.toString()
        val phone = Phone(developers)
        phone.installer.restoreBackup(bare, "couldn't put it back", unapprovedReason = "not approved") {}!!
        val record = requireNotNull(phone.store.find(id))
        assertFalse(record.enabled)
        assertEquals(InstalledPackage.OffCause.UNAPPROVED, record.offCause)
        assertEquals("not approved", record.disabledReason)
        val manifest = String(files().getValue("manifest.json"))
        assertFalse(phone.installer.enable(id, manifestText = manifest))
        assertTrue(phone.host.applied.isEmpty())
    }

    @Test fun `a held package goes back on when an approved copy of the same version is got again`() {
        val old = Phone(developers = null)
        old.installer.install(zip(files()), origin = InstalledPackage.Origin.FILE)
        val phone = Phone(developers)
        phone.installer.restoreBackup(old.store.export(), "couldn't put it back") {}!!
        assertFalse(requireNotNull(phone.store.find(id)).enabled)
        // What Get Again does: the same version, from a listing an approved developer signed.
        val bytes = zip(files())
        val result = phone.installer.install(bytes, expected = listing(bytes, by = approvedDev), origin = InstalledPackage.Origin.FOLIO_SOURCE)
        assertTrue("$result", result is InstallResult.Installed)
        val record = requireNotNull(phone.store.find(id))
        assertTrue(record.enabled)
        assertEquals(null, record.offCause)
        assertTrue(phone.host.applied.isNotEmpty())
    }

    @Test fun `restoring the same backup again doesn't make a held package this phone's own`() {
        val old = Phone(developers = null)
        old.installer.install(zip(files()), origin = InstalledPackage.Origin.FILE)
        val backup = old.store.export()
        val phone = Phone(developers)
        phone.installer.restoreBackup(backup, "couldn't put it back") {}!!
        phone.installer.restoreBackup(backup, "couldn't put it back") {}!!
        val record = requireNotNull(phone.store.find(id))
        assertFalse(record.enabled)
        assertEquals(InstalledPackage.OffCause.UNAPPROVED, record.offCause)
        assertFalse(phone.installer.enable(id))
        assertTrue(phone.host.applied.isEmpty())
    }

    @Test fun `a package the backup had off is held off too, whatever the file says turned it off`() {
        val old = Phone(developers = null)
        old.installer.install(zip(files()), origin = InstalledPackage.Origin.FILE)
        assertTrue(old.installer.disable(id, "crashed", InstalledPackage.OffCause.CRASH))
        val phone = Phone(developers)
        phone.installer.restoreBackup(old.store.export(), "couldn't put it back") {}!!
        assertEquals(InstalledPackage.OffCause.UNAPPROVED, phone.store.find(id)?.offCause)
        assertFalse(phone.installer.enable(id))
        assertTrue(phone.host.applied.isEmpty())
    }

    @Test fun `a backup that says an unsigned package was pulled can't make it this phone's own`() {
        // "Pulled" is the file's word too: held as unapproved, and an edited copy of the same backup that has it on
        // doesn't put it on as this phone's own.
        val old = Phone(developers = null)
        old.installer.install(zip(files()), origin = InstalledPackage.Origin.FILE)
        assertTrue(old.installer.disable(id, "pulled", InstalledPackage.OffCause.PULLED))
        val backup = old.store.export()
        val phone = Phone(developers)
        phone.installer.restoreBackup(backup, "couldn't put it back", unapprovedReason = "not approved") {}!!
        assertEquals(InstalledPackage.OffCause.UNAPPROVED, phone.store.find(id)?.offCause)
        val on = org.json.JSONObject(backup).apply {
            val packages = getJSONArray("packages")
            for (i in 0 until packages.length()) packages.getJSONObject(i).put("enabled", true)
        }.toString()
        phone.installer.restoreBackup(on, "couldn't put it back") {}!!
        assertFalse(requireNotNull(phone.store.find(id)).enabled)
        assertTrue(phone.host.applied.isEmpty())
    }

    @Test fun `a package a restore held off as pulled isn't this phone's own once the pull is lifted`() {
        val old = Phone(developers = null)
        old.installer.install(zip(files()), origin = InstalledPackage.Origin.FILE)
        val backup = old.store.export()
        val phone = Phone(developers)
        val pulled = object : PackageInstaller.RestoreChecks {
            override fun pulled(record: InstalledPackage): String? = "pulled"
        }
        phone.installer.restoreBackup(backup, "couldn't put it back", checks = pulled) {}!!
        assertEquals(InstalledPackage.OffCause.PULLED, phone.store.find(id)?.offCause)
        phone.installer.restoreBackup(backup, "couldn't put it back") {}!!
        assertFalse(requireNotNull(phone.store.find(id)).enabled)
        assertTrue(phone.host.applied.isEmpty())
    }

    @Test fun `a backup's copy under Folio's own name that isn't Folio's copy is held off as unapproved`() {
        val old = Phone(developers = null)
        old.installer.install(zip(files("1.0.1")), origin = InstalledPackage.Origin.FILE)
        val shipped = (old.installer.read(zip(files("1.0.0"))) as PackageInstaller.ReadResult.Ok).pkg
        val phone = Phone(developers)
        phone.installer.restoreBackup(old.store.export(), "couldn't put it back", checks = object : PackageInstaller.RestoreChecks {
            override fun builtIn(id: String) = shipped.takeIf { id == this@ApprovedDevelopersTest.id }
        }) {}!!
        assertEquals(InstalledPackage.OffCause.UNAPPROVED, phone.store.find(id)?.offCause)
        assertFalse(phone.installer.enable(id))
        assertTrue(phone.host.applied.isEmpty())
    }

    @Test fun `a restore's undo puts this phone's own packages back as they were`() {
        val store = InstalledStore(MemoryStore())
        Phone(developers = null, store = store).installer.install(zip(files()), origin = InstalledPackage.Origin.FILE)
        val mine = store.export()
        val phone = Phone(developers, store = store)
        phone.installer.restoreBackup(mine, "couldn't put it back", fromThisPhone = true) {}!!
        assertTrue(store.find(id)?.enabled == true)
    }

    @Test fun `the list compares keys, not spellings, and an app needs every certificate approved`() {
        val key = publicKey(approvedDev)
        assertTrue(developers.approvesKey("  $key\n"))
        assertFalse(developers.approvesKey(null))
        assertFalse(developers.approvesKey("not base64 at all!"))
        assertFalse(developers.approvesKey(publicKey(stranger)))

        val apps = ApprovedDevelopers(emptyList(), listOf("AB" + "c".repeat(62)))
        assertTrue(apps.approvesApp(setOf("ab" + "c".repeat(62))))
        assertFalse(apps.approvesApp(emptySet()))
        assertFalse(apps.approvesApp(setOf("ab" + "c".repeat(62), "d".repeat(64))))
    }
}
