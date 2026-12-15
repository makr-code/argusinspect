package de.dataport.argus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import de.dataport.argus.domain.model.Question
import de.dataport.argus.domain.model.TagCategory

internal fun filterQuestions(
    questions: List<Question>,
    sectionTitle: String = "",
    tagCategories: List<TagCategory>,
    selectedTags: Map<String, Set<String>> = emptyMap(),
    query: String = "",
    alphabetical: Boolean = false
): List<Question> {
    val normalizedQuery = query.trim().lowercase()
    val categoriesById = tagCategories.associateBy { it.id }
    val filtered = questions.filter { question ->
        val categoryMatches = selectedTags.filterValues { it.isNotEmpty() }.all { (categoryId, selected) ->
            question.tagRefs.any { ref ->
                ref.substringBefore('.', "") == categoryId && ref in selected
            }
        }
        val searchMatches = normalizedQuery.isBlank() || buildList {
            add(sectionTitle)
            add(question.question)
            question.tagRefs.forEach { ref ->
                val category = categoriesById[ref.substringBefore('.', "")]
                val tag = category?.tags?.firstOrNull { "${category.id}.${it.id}" == ref }
                add(category?.label.orEmpty())
                add(tag?.label.orEmpty())
                add(ref)
            }
        }.any { it.lowercase().contains(normalizedQuery) }
        categoryMatches && searchMatches
    }
    return if (alphabetical) filtered.sortedBy { it.question.lowercase() } else filtered
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuestionTagBadges(question: Question, categories: List<TagCategory>) {
    val resolved = categories.flatMap { category ->
        category.tags.filter { "${category.id}.${it.id}" in question.tagRefs }
            .map { category to it }
    }
    if (resolved.isNotEmpty()) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            resolved.forEach { (category, tag) ->
                FilterChip(
                    selected = false,
                    onClick = {},
                    enabled = false,
                    label = { Text("${category.label}: ${tag.label}") }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InspectionTagFilterPanel(
    categories: List<TagCategory>,
    query: String,
    selectedTags: Map<String, Set<String>>,
    alphabetical: Boolean,
    onQueryChange: (String) -> Unit,
    onSelectedTagsChange: (Map<String, Set<String>>) -> Unit,
    onAlphabeticalChange: (Boolean) -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Prüfpunkte filtern", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Einklappen" else "Öffnen")
                }
            }
            if (expanded) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    label = { Text("Suche in Prüfpunkten und Tags") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("inspection-tag-search")
                )
                categories.forEach { category ->
                    Text(category.label, style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        category.tags.forEach { tag ->
                            val ref = "${category.id}.${tag.id}"
                            val current = selectedTags[category.id].orEmpty()
                            FilterChip(
                                selected = ref in current,
                                onClick = {
                                    val selected = if (ref in current) current - ref else current + ref
                                    onSelectedTagsChange(
                                        if (selected.isEmpty()) selectedTags - category.id
                                        else selectedTags + (category.id to selected)
                                    )
                                },
                                label = { Text(tag.label) },
                                modifier = Modifier.testTag("tag-filter:$ref")
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = alphabetical,
                        onClick = { onAlphabeticalChange(!alphabetical) },
                        label = { Text("A–Z") },
                        modifier = Modifier.testTag("tag-sort-alphabetical")
                    )
                    TextButton(onClick = {
                        onQueryChange("")
                        onSelectedTagsChange(emptyMap())
                        onAlphabeticalChange(false)
                    }) { Text("Zurücksetzen") }
                }
            }
        }
    }
}
