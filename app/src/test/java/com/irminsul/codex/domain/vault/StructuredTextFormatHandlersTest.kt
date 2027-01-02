package com.irminsul.codex.domain.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class StructuredTextFormatHandlersTest {
    private val budget = VaultExtractionBudget(16 * 1024, 8 * 1024, 2_000)

    @Test fun registryResolvesRetainedStructuredSourceFormats() {
        val registry = BuiltinVaultFormatHandlers.registry()
        assertEquals(VaultExtractionFormat.XML, registry.resolve("feed.xml", null)?.format)
        assertEquals(VaultExtractionFormat.YAML, registry.resolve("settings.yml", null)?.format)
        assertEquals(VaultExtractionFormat.TOML, registry.resolve("config.toml", null)?.format)
        assertEquals(VaultExtractionFormat.SQL, registry.resolve("schema.sql", null)?.format)
        assertEquals(VaultExtractionFormat.INI, registry.resolve("app.ini", null)?.format)
        assertEquals(VaultExtractionFormat.PROPERTIES, registry.resolve("app.properties", null)?.format)
        assertEquals(VaultExtractionFormat.LOG, registry.resolve("service.log", null)?.format)
    }

    @Test fun structuredTextPreservesLineProvenanceAndNeverExecutesSource() = runBlocking {
        val source = VaultExtractionSource("sql-1", "schema.sql", "text/sql", "rev-1", null)
        val sql = "-- schema migration\nDROP TABLE IF EXISTS users;\nCREATE TABLE users(id INTEGER);"
        val result = BuiltinVaultFormatHandlers.registry().resolve("schema.sql", "text/sql")!!
            .extract(source, ByteArrayInputStream(sql.toByteArray()), budget)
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
            ByteArrayInputStream(xml.toByteArray()), budget
        )
        val yaml = "defaults:\n  retries: 3\n  endpoint: https://example.invalid"
        val yamlResult = registry.resolve("settings.yaml", null)!!.extract(
            VaultExtractionSource("yaml-1", "settings.yaml", "application/yaml", "rev-1", null),
            ByteArrayInputStream(yaml.toByteArray()), budget
        )
        assertEquals(VaultExtractionState.COMPLETE, xmlResult.state)
        assertTrue(xmlResult.blocks.single().text.contains("file:///private"))
        assertEquals(listOf(1L, 2L, 3L), yamlResult.blocks.map { it.location?.lineStart })
        assertTrue(yamlResult.blocks.any { it.text.contains("retries: 3") })
    }

    @Test fun structuredTextStopsBeforeAllocatingAnOversizedLine() = runBlocking {
        val source = VaultExtractionSource("yaml-line", "settings.yaml", "application/yaml", "rev-1", null)
        val result = BuiltinVaultFormatHandlers.registry().resolve("settings.yaml", null)!!
            .extract(source, ByteArrayInputStream("x".repeat(128).toByteArray()), budget.copy(maxLineCharacters = 16))
        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.blocks.isEmpty())
    }

    @Test fun sourceCodeIsPreservedAsInertLineProvenance() = runBlocking {
        val source = VaultExtractionSource("code-1", "sample.kt", "text/plain", "rev-1", null)
        val code = "fun main() {\n    println(\"hello\")\n}"
        val result = BuiltinVaultFormatHandlers.registry().resolve("sample.kt", "text/plain")!!
            .extract(source, ByteArrayInputStream(code.toByteArray()), budget)
        assertEquals(VaultExtractionFormat.SOURCE_CODE, result.format)
        assertEquals(VaultExtractionState.COMPLETE, result.state)
        assertEquals(listOf(1L, 2L, 3L), result.blocks.map { it.location?.lineStart })
        assertTrue(result.blocks.any { it.text.contains("println") })
    }

    @Test fun zipInspectionListsMetadataWithoutExtractingContent() = runBlocking {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("notes/readme.md")); zip.write("private note body".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("assets/")); zip.closeEntry()
        }
        val source = VaultExtractionSource("archive-1", "bundle.zip", "application/zip", "rev-1", output.size().toLong())
        val result = BuiltinVaultFormatHandlers.registry().resolve("bundle.zip", "application/zip")!!
            .extract(source, ByteArrayInputStream(output.toByteArray()), budget)
        assertEquals(VaultExtractionFormat.ARCHIVE, result.format)
        assertEquals(VaultExtractionState.PARTIAL, result.state)
        assertEquals(2, result.blocks.size)
        assertTrue(result.blocks.any { it.text.contains("path=notes/readme.md") })
        assertTrue(result.blocks.none { it.text.contains("private note body") })
    }
}
