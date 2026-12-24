package com.mccal.folio

import java.io.File

/**
 * The main app's Kotlin files for the source-scanning guard tests. It walks the whole tree, so moving files into subfolders
 * later can't hide them from a check, and it fails if it finds almost nothing, so a moved folder can't switch a guard off.
 */
object SourceFiles {
    val repoRoot: File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }

    /** Every `.kt` file under the app's main package folder, subfolders included. */
    fun mainKotlin(): List<File> {
        val files = File(repoRoot, "app/src/main/java/com/mccal/folio").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        check(files.size > 100) { "expected more than 100 main source files, found ${files.size}" }
        return files
    }
}
