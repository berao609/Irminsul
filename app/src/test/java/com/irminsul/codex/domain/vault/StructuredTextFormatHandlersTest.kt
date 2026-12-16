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
}
