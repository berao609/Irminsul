package com.irminsul.codex.domain.model

/** Bounded, typed JSON-like values used at provider and tool boundaries. */
sealed interface StructuredData {
    data class ObjectValue(val fields: Map<String, StructuredData>) : StructuredData
    data class ArrayValue(val items: List<StructuredData>) : StructuredData
    data class StringValue(val value: String) : StructuredData
    data class NumberValue(val value: String) : StructuredData
    data class BooleanValue(val value: Boolean) : StructuredData
    data object NullValue : StructuredData
}
