package com.irminsul.codex.architecture

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source-level guards for the repository's documented layer boundaries.
 * Keep these checks small and dependency-free so they run with the JVM test suite.
 */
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
                Regex("""^\s*import\s+com\.irminsul\.codex\.(?:data|presentation|integration)(?:\.|$)""")
            )
        )
    }

    @Test
    fun prohibitedDependencyFixtureIsRejectedByTheGuardMatcher() {
        val fixtureSources = listOf(
            "fixture/PreferencesAccess.kt" to "import android.content.SharedPreferences",
            "fixture/NetworkAccess.kt" to "val connection = URL(endpoint).openConnection() as HttpURLConnection"
        )
        val fixtureRules = listOf(
            Regex("""^\s*import\s+android\.content\.SharedPreferences\b"""),
            Regex("""\b(?:HttpURLConnection|openConnection)\b""")
        )

        val violations = findViolations(fixtureSources, fixtureRules)

        assertEquals(2, violations.size)
        assertTrue(violations.any { it.contains("PreferencesAccess.kt") })
        assertTrue(violations.any { it.contains("NetworkAccess.kt") })
    }

    @Test
    fun dataDoesNotDependOnPresentation() {
        assertNoForbiddenLines(
            packageName = "data",
            rules = listOf(
                Regex("""^\s*import\s+com\.irminsul\.codex\.presentation(?:\.|$)""")
            )
        )
    }

    @Test
    fun presentationDoesNotOwnInfrastructureOrRawNetworkAccess() {
        assertNoForbiddenLines(
            packageName = "presentation",
            rules = listOf(
                Regex("""^\s*import\s+android\.content\.SharedPreferences\b"""),
                Regex("""^\s*import\s+android\.content\.ContentResolver\b"""),
                Regex("""^\s*import\s+androidx\.room(?:\.|$)"""),
                Regex("""^\s*import\s+(?:okhttp3|retrofit2)(?:\.|$)"""),
                Regex("""^\s*import\s+java\.net\.(?:HttpURLConnection|URL)\b"""),
                Regex("""^\s*import\s+org\.json\.(?:JSONObject|JSONArray)\b"""),
                Regex("""^\s*import\s+com\.irminsul\.codex\.integration(?:\.|$)"""),
                Regex("""\b(?:SharedPreferences|ContentResolver|HttpURLConnection|OkHttpClient|AndroidKeyStore)\b"""),
                Regex("""\b(?:getSharedPreferences|openConnection|openOutputStream)\s*\("""),
                Regex("""\bassets\.open\s*\(""")
            )
        )
    }

    private fun assertNoForbiddenLines(packageName: String, rules: List<Regex>) {
        val sourceRoot = locateSourceRoot()
        val directory = File(sourceRoot, packageName)
        assertTrue("Production package does not exist: ${directory.absolutePath}", directory.isDirectory)

        val sourceFiles = directory.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .toList()
        assertTrue("No Kotlin source files found under ${directory.absolutePath}", sourceFiles.isNotEmpty())

        val sourceLines = sourceFiles.flatMap { file ->
            file.readLines().mapIndexed { index, line ->
                "${file.relativeTo(sourceRoot).path}:${index + 1}" to line
            }
        }
        val violations = findViolations(sourceLines, rules)

        assertTrue(
            "Architecture boundary violations found:\\n${violations.joinToString("\\n")}",
            violations.isEmpty()
        )
    }

    private fun findViolations(
        sourceLines: List<Pair<String, String>>,
        rules: List<Regex>
    ): List<String> = sourceLines.mapNotNull { (location, line) ->
        if (line.trimStart().startsWith("//")) return@mapNotNull null
        if (rules.any { it.containsMatchIn(line) }) "$location: ${line.trim()}" else null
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
