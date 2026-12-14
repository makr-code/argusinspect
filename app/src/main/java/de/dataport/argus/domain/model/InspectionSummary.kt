package de.dataport.argus.domain.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

fun inspectionJsonText(raw: String): String =
    runCatching {
        val value = Json.parseToJsonElement(raw)
        if (value is JsonPrimitive && value.isString) value.content else ""
    }.getOrDefault("")
