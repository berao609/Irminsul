package com.irminsul.codex.domain.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class StructuredTextFormatHandlersTest {
    private val budget = VaultExtractionBudget(
        maxInputBytes = 16 * 1024,
        maxOutputCharacters = 8 * 1024,
        maxElapsedMillis = 2_000
    )

    @Test fun registryResolvesCommonStructuredTextFormats() {
        val registry = BuiltinVaultFormatHandlers.registry()
        assertEquals(VaultExtractionFormat.XML, registry.resolve("feed.xml", null)?.format)
        assertEquals(VaultExtractionFormat.YAML, registry.resolve("settings.yml", null)?.format)
        assertEquals(VaultExtractionFormat.TOML, registry.resolve("config.toml", null)?.format)
        assertEquals(VaultExtractionFormat.SQL, registry.resolve("schema.sql", null)?.format)
        assertEquals(VaultExtractionFormat.INI, registry.resolve("app.ini", null)?.format)
        assertEquals(VaultExtractionFormat.PROPERTIES, registry.resolve("app.properties", null)?.format)
        assertEquals(VaultExtractionFormat.LOG, registry.resolve("service.log", null)?.format)
        assertEquals(VaultExtractionFormat.JSONL, registry.resolve("events.ndjson", null)?.format)
    }

    @Test fun structuredTextPreservesLineProvenanceAndNeverExecutesSource() = runBlocking {
        val source = VaultExtractionSource("sql-1", "schema.sql", "text/sql", "rev-1", null)
        val sql = "-- schema migration\nDROP TABLE IF EXISTS users;\nCREATE TABLE users(id INTEGER);"
        val handler = BuiltinVaultFormatHandlers.registry().resolve("schema.sql", "text/sql")!!

        val result = handler.extract(source, ByteArrayInputStream(sql.toByteArray()), budget)

        assertEquals(VaultExtractionFormat.SQL, result.format)
        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertEquals(listOf(1L, 2L, 3L), result.blocks.map { it.location?.lineStart })
        assertTrue(result.blocks.any { it.text.contains("DROP TABLE") })
        assertEquals("sql-source", result.blocks.first().semanticRole)
    }

    @Test fun xmlAndYamlRemainInertLinePreservingSource() = runBlocking {
        val registry = BuiltinVaultFormatHandlers.registry()
        val xml = """<!DOCTYPE x [<!ENTITY secret SYSTEM "file:///private">]><x>&secret;</x>"""
        val xmlResult = registry.resolve("unsafe.xml", null)!!.extract(
            VaultExtractionSource("xml-1", "unsafe.xml", "application/xml", "rev-1", null),
            ByteArrayInputStream(xml.toByteArray()),
            budget
        )
        val yaml = "defaults:\n  retries: 3\n  endpoint: https://example.invalid"
        val yamlResult = registry.resolve("settings.yaml", null)!!.extract(
            VaultExtractionSource("yaml-1", "settings.yaml", "application/yaml", "rev-1", null),
            ByteArrayInputStream(yaml.toByteArray()),
            budget
        )

        assertEquals(VaultExtractionState.COMPLETE, xmlResult.state)
        assertTrue(xmlResult.blocks.single().text.contains("file:///private"))
        assertEquals(listOf(1L, 2L, 3L), yamlResult.blocks.map { it.location?.lineStart })
        assertTrue(yamlResult.blocks.any { it.text.contains("retries: 3") })
    }

    @Test fun jsonLinesParsesEachRecordAndRetainsLineNumbers() = runBlocking {
        val source = VaultExtractionSource("events-1", "events.jsonl", "application/x-ndjson", "rev-1", null)
        val jsonl = """{"id":1,"name":"alpha"}
{"id":2,"name":"beta"}"""
        val handler = BuiltinVaultFormatHandlers.registry().resolve("events.jsonl", null)!!

        val result = handler.extract(source, ByteArrayInputStream(jsonl.toByteArray()), budget)

        assertEquals(VaultExtractionFormat.JSONL, result.format)
        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertTrue(result.blocks.any { it.text.endsWith("[number]: 1") && it.location?.lineStart == 1L })
        assertTrue(result.blocks.any { it.text.endsWith("[number]: 2") && it.location?.lineStart == 2L })
    }

    @Test fun malformedJsonLinesProducePartialResultWithoutDiscardingValidRecords() = runBlocking {
        val source = VaultExtractionSource("events-2", "events.ndjson", "application/x-ndjson", "rev-1", null)
        val jsonl = """{"id":1}
{broken json}
{"id":3}"""
        val result = BuiltinVaultFormatHandlers.registry().resolve("events.ndjson", null)!!
            .extract(source, ByteArrayInputStream(jsonl.toByteArray()), budget)

        assertEquals(VaultExtractionState.PARTIAL, result.state)
        assertTrue(result.blocks.any { it.text.endsWith("[number]: 1") })
        assertTrue(result.blocks.any { it.text.endsWith("[number]: 3") })
        assertTrue(result.warnings.any { it.contains("line 2") })
    }

    @Test fun jsonRejectsStringTokensLargerThanTheConfiguredTokenBudget() = runBlocking {
        val source = VaultExtractionSource("json-token", "token.json", "application/json", "rev-1", null)
        val result = BuiltinVaultFormatHandlers.registry().resolve("token.json", null)!!
            .extract(source, ByteArrayInputStream("""{"value":"123456789"}""".toByteArray()),
                budget.copy(maxTokenCharacters = 8))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.warnings.any { it.contains("token-character budget") })
    }

    @Test fun jsonRejectsObjectKeysLargerThanTheConfiguredTokenBudget() = runBlocking {
        val source = VaultExtractionSource("json-key", "key.json", "application/json", "rev-1", null)
        val result = BuiltinVaultFormatHandlers.registry().resolve("key.json", null)!!
            .extract(source, ByteArrayInputStream("""{"long-object-key":1}""".toByteArray()),
                budget.copy(maxTokenCharacters = 8))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
    }

    @Test fun jsonRejectsPointersLargerThanTheConfiguredPathBudget() = runBlocking {
        val source = VaultExtractionSource("json-path", "path.json", "application/json", "rev-1", null)
        val result = BuiltinVaultFormatHandlers.registry().resolve("path.json", null)!!
            .extract(source, ByteArrayInputStream("""{"a":{"b":{"c":1}}}""".toByteArray()),
                budget.copy(maxPathCharacters = 5))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.warnings.any { it.contains("Pointer") })
    }

    @Test fun jsonLinesUseTheSameTokenAndPathBudgets() = runBlocking {
        val source = VaultExtractionSource("jsonl-token", "events.jsonl", "application/x-ndjson", "rev-1", null)
        val result = BuiltinVaultFormatHandlers.registry().resolve("events.jsonl", null)!!
            .extract(source, ByteArrayInputStream("""{"long-key":1}""".toByteArray()),
                budget.copy(maxTokenCharacters = 4))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
    }

    @Test fun structuredTextStopsBeforeAllocatingAnOversizedLine() = runBlocking {
        val source = VaultExtractionSource("yaml-line", "settings.yaml", "application/yaml", "rev-1", null)
        val result = BuiltinVaultFormatHandlers.registry().resolve("settings.yaml", null)!!
            .extract(source, ByteArrayInputStream("x".repeat(128).toByteArray()), budget.copy(maxLineCharacters = 16))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.blocks.isEmpty())
    }

    @Test fun jsonLinesStopBeforeAllocatingAnOversizedRecord() = runBlocking {
        val source = VaultExtractionSource("jsonl-line", "events.jsonl", "application/x-ndjson", "rev-1", null)
        val result = BuiltinVaultFormatHandlers.registry().resolve("events.jsonl", null)!!
            .extract(source, ByteArrayInputStream("""{"v":"xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx"}""".toByteArray()), budget.copy(maxLineCharacters = 16))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.warnings.any { it.contains("line-character budget") })
    }

    @Test fun sourceCodeIsPreservedAsInertLineProvenance() = runBlocking {
        val source = VaultExtractionSource("code-1", "sample.kt", "text/plain", "rev-1", null)
        val code = "fun main() {\n    println(\"hello\")\n}"
        val handler = BuiltinVaultFormatHandlers.registry().resolve("sample.kt", "text/plain")!!
        val result = handler.extract(source, ByteArrayInputStream(code.toByteArray()), budget)

        assertEquals(VaultExtractionFormat.SOURCE_CODE, result.format)
        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertEquals(listOf(1L, 2L, 3L), result.blocks.map { it.location?.lineStart })
        assertTrue(result.blocks.any { it.text.contains("println") })
        assertTrue(result.blocks.all { it.semanticRole == "source-code" })
    }

    @Test fun zipInspectionListsSafeMetadataWithoutExtractingContent() = runBlocking {
        val output = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(output).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("notes/readme.md"))
            zip.write("private note body".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(java.util.zip.ZipEntry("assets/"))
            zip.closeEntry()
        }
        val source = VaultExtractionSource("archive-1", "bundle.zip", "application/zip", "rev-1", output.size().toLong())
        val handler = BuiltinVaultFormatHandlers.registry().resolve("bundle.zip", "application/zip")!!
        val result = handler.extract(source, ByteArrayInputStream(output.toByteArray()), budget)

        assertEquals(VaultExtractionFormat.ARCHIVE, result.format)
        assertEquals(VaultExtractionState.PARTIAL, result.state)
        assertTrue(result.warnings.any { it.contains("central-directory completeness") })
        assertEquals(2, result.blocks.size)
        assertTrue(result.blocks.any { it.text.contains("path=notes/readme.md") })
        assertTrue(result.blocks.none { it.text.contains("private note body") })
    }

    @Test fun zipInspectionRejectsTraversalAndEnforcesExpandedByteBudget() = runBlocking {
        val output = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(output).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("../outside.txt"))
            zip.write("ignored".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(java.util.zip.ZipEntry("large.txt"))
            zip.write(ByteArray(128) { 65 })
            zip.closeEntry()
        }
        val source = VaultExtractionSource("archive-2", "unsafe.zip", "application/zip", "rev-1", output.size().toLong())
        val handler = BuiltinVaultFormatHandlers.registry().resolve("unsafe.zip", null)!!
        val result = handler.extract(
            source,
            ByteArrayInputStream(output.toByteArray()),
            budget.copy(maxArchiveEntryBytes = 64, maxArchiveExpandedBytes = 96)
        )

        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.blocks.none { it.text.contains("../outside.txt") })
        assertTrue(result.warnings.any { it.contains("unsafe archive entry") })
    }

    @Test fun zipInspectionRejectsNonArchiveInput() = runBlocking {
        val source = VaultExtractionSource("archive-3", "not-a-zip.zip", "application/zip", "rev-1", 12)
        val handler = BuiltinVaultFormatHandlers.registry().resolve("not-a-zip.zip", null)!!
        val result = handler.extract(source, ByteArrayInputStream("not a zip!".toByteArray()), budget)

        assertEquals(VaultExtractionState.INVALID, result.state)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.single().contains("ZIP signature"))
    }
}
