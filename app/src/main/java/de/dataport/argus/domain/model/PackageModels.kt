package de.dataport.argus.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class ChecklistPackage(
    val packageId: String,
    val packageVersion: String,
    val title: String,
    val facilityId: String,
    val facilityName: String,
    val location: String,
    val permitNumber: String,
    val checklistId: String,
    val checklistVersion: String,
    val sections: List<Section>,
    val schemas: Map<String, FieldSchema>,
    val uiDefinition: String,
    val databaseContract: String,
    val mediaContract: String
)

@Serializable
data class Section(val id: String, val title: String, val questions: List<Question>)

@Serializable
data class Question(
    val id: String,
    val question: String,
    val authorityData: String = "",
    val legalReferences: List<String> = emptyList(),
    val responseSchema: String,
    val followUpSchema: String = "",
    val required: Boolean = false
)

@Serializable
data class FieldSchema(
    val type: String,
    val label: String = "",
    val options: List<String> = emptyList()
)
