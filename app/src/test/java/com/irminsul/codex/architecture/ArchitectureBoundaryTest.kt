package com.irminsul.codex.architecture

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Source-level guards for stable domain and presentation boundaries. */
class ArchitectureBoundaryTest {
    @Test
    fun domainHasNoPlatformOrOuterLayerDependencies() {
        assertNoForbiddenLines(
            packageName = "domain",
            rules = listOf(
                Regex("""^\s*import\s+android(?:\.|$)"""),
                Regex("""^\s*import\s+androidx\.(?:room|compose|lifecycle)(?:\.|$)"""),
                Regex("""^\s*import\s+(?:okhttp3|retrofit2|okio)(?:\.|$)"""),
                Regex("""^\s*import\s+java\.net(?:\.|$)"""),
                Regex("""^\s*import\s+com\.irminsul\.codex\.(?:presentation|integration)(?:\.|$)""")
            )
        )
    }

    @Test
    fun presentationDoesNotOwnPersistenceNetworkOrCredentialInfrastructure() {
        assertNoForbiddenLines(
            packageName = "presentation",
            rules = listOf(
                Regex("""^\s*import\s+android\.content\.(?:SharedPreferences|ContentResolver)\b"""),
                Regex("""^\s*import\s+androidx\.room(?:\.|$)"""),
                Regex("""^\s*import\s+(?:okhttp3|retrofit2)(?:\.|$)"""),
                Regex("""^\s*import\s+java\.net\.(?:HttpURLConnection|URL)\b"""),
                Regex("""^\s*import\s+com\.irminsul\.codex\.integration(?:\.|$)"""),
                Regex("""\b(?:SharedPreferences|ContentResolver|HttpURLConnection|OkHttpClient|AndroidKeyStore)\b"""),
                Regex("""\b(?:getSharedPreferences|openConnection|openOutputStream)\s*\(""")
            )
        )
    }

    private fun assertNoForbiddenLines(packageName: String, rules: List<Regex>) {
        val sourceRoot = locateSourceRoot()
        val directory = File(sourceRoot, packageName)
        assertTrue("Production package does not exist: ${directory.absolutePath}", directory.isDirectory)
        val sourceFiles = directory.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("No Kotlin source files found under ${directory.absolutePath}", sourceFiles.isNotEmpty())
        val violations = sourceFiles.flatMap { file ->
            file.readLines().mapIndexedNotNull { index, line ->
                if (line.trimStart().startsWith("//")) return@mapIndexedNotNull null
                if (rules.any { it.containsMatchIn(line) }) "${file.relativeTo(sourceRoot).path}:${index + 1}: ${line.trim()}" else null
            }
        }
        assertTrue("Architecture boundary violations:\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    private fun locateSourceRoot(): File {
        val start = File(System.getProperty("user.dir")).absoluteFile
        generateSequence(start) { it.parentFile }.forEach { ancestor ->
            val moduleRoot = File(ancestor, "src/main/java/com/irminsul/codex")
            if (moduleRoot.isDirectory) return moduleRoot
            val repositoryRoot = File(ancestor, "app/src/main/java/com/irminsul/codex")
            if (repositoryRoot.isDirectory) return repositoryRoot
        }
        throw AssertionError("Could not locate app/src/main/java/com/irminsul/codex from ${start.absolutePath}")
    }
}
