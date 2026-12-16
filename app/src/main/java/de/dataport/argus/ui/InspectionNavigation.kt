package de.dataport.argus.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.dataport.argus.data.local.InspectionResponseEntity
import de.dataport.argus.data.local.SectionProgressEntity
import de.dataport.argus.domain.model.Section
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal data class SectionNavigationRequest(val sectionId: String, val sequence: Int)

internal fun visibleSectionId(
    sectionIds: List<String>,
    bounds: Map<String, Rect>,
    viewport: Rect?
): String? {
    if (viewport == null || viewport.height <= 0f) return null
    val visible = sectionIds.mapNotNull { id ->
        bounds[id]?.takeIf {
            it.height > 0f && it.bottom > viewport.top && it.top < viewport.bottom
        }?.let { id to it }
    }
    val anchor = viewport.top + viewport.height / 3f
    return visible.firstOrNull { (_, rect) -> rect.top <= anchor && rect.bottom > anchor }?.first
        ?: visible.firstOrNull()?.first
}

internal class SectionVisibility {
    var viewport by mutableStateOf<Rect?>(null)
    val bounds = mutableStateMapOf<String, Rect>()

    fun sectionModifier(id: String): Modifier = Modifier.onGloballyPositioned {
        val position = it.positionInWindow()
        bounds[id] = Rect(position, Size(it.size.width.toFloat(), it.size.height.toFloat()))
    }

    suspend fun scrollToSection(id: String, scrollState: ScrollState) {
        val top = bounds[id]?.top ?: return
        val viewportTop = viewport?.top ?: return
        val target = (scrollState.value + top - viewportTop).roundToInt()
        scrollState.animateScrollTo(target.coerceIn(0, scrollState.maxValue))
    }
}

internal fun sectionStatusLabel(status: String?, missingStatusLabel: String = "Offen"): String = when (status) {
    null -> missingStatusLabel
    "offen" -> "Offen"
    "bearbeitet" -> "Bearbeitet"
    "in_bearbeitung" -> "In Bearbeitung"
    "unvollstaendig" -> "Unvollständig"
    else -> "Status: $status"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InspectionNavigation(
    navController: NavController,
    widthSizeClass: WindowWidthSizeClass,
    inspectionId: String?,
    sections: List<Section>,
    progress: List<SectionProgressEntity>,
    responses: List<InspectionResponseEntity>,
    reviewFieldId: String?,
    missingStatusLabel: String = "Offen",
    title: String = "Kontrolle",
    onSummary: (() -> Unit)? = null,
    onVisibleSectionChanged: (String?) -> Unit = {},
    content: @Composable (SectionNavigationRequest?, SectionVisibility) -> Unit
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var sequence by remember(inspectionId) { mutableIntStateOf(0) }
    var request by remember(inspectionId) { mutableStateOf<SectionNavigationRequest?>(null) }
    val visibility = remember(inspectionId) { SectionVisibility() }
    val selectedSectionId = visibleSectionId(sections.map { it.id }, visibility.bounds, visibility.viewport)
    LaunchedEffect(selectedSectionId) { onVisibleSectionChanged(selectedSectionId) }

    fun selectSection(id: String) {
        request = SectionNavigationRequest(id, ++sequence)
    }

    run {
        val expanded = widthSizeClass == WindowWidthSizeClass.Expanded
        val drawerContent: @Composable (() -> Unit) -> Unit = { close ->
            NavigationDrawerContent(navController, null, close) {
                if (onSummary != null) {
                    Text(
                        "Aktuelle Kontrolle",
                        modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 20.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    NavigationDrawerItem(
                        label = { Text("Zusammenfassung & Abschluss") },
                        selected = false,
                        onClick = {
                            onSummary()
                            close()
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                    )
                }
                Text(
                    "Abschnitte dieser Kontrolle",
                    modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 20.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                if (sections.isEmpty()) {
                    Text("Keine Abschnitte verfügbar", modifier = Modifier.padding(horizontal = 28.dp, vertical = 12.dp))
                }
                sections.forEach { section ->
                    val status = sectionStatusLabel(progress.firstOrNull { it.sectionId == section.id }?.status, missingStatusLabel)
                    val reviewed = if (reviewFieldId == null) null else {
                        val reviewedIds = responses.filter { it.fieldId == reviewFieldId && it.valueJson == "true" }
                            .map { it.questionId }.toSet()
                        section.questions.count { it.id in reviewedIds }
                    }
                    NavigationDrawerItem(
                        label = {
                            Column {
                                Text(section.title)
                                Text(status, style = MaterialTheme.typography.bodySmall)
                                if (reviewed != null) {
                                    Text(
                                        "$reviewed von ${section.questions.size} Prüfpunkten abgehakt",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        },
                        selected = section.id == selectedSectionId,
                        onClick = {
                            selectSection(section.id)
                            close()
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                    )
                }
            }
        }
        val body: @Composable () -> Unit = {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text(title) },
                        navigationIcon = {
                            if (!expanded) {
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } },
                                    modifier = Modifier.semantics { contentDescription = "Abschnittsnavigation öffnen" }
                                ) {
                                    NavigationMenuIcon()
                                }
                            }
                        }
                    )
                }
            ) { padding ->
                Box(
                    Modifier.fillMaxSize().padding(padding).onGloballyPositioned {
                        visibility.viewport = it.boundsInWindow()
                    }
                ) { content(request, visibility) }
            }
        }
        if (expanded) {
            PermanentNavigationDrawer(
                drawerContent = {
                    PermanentDrawerSheet(Modifier.width(300.dp)) { drawerContent {} }
                },
                content = body
            )
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet { drawerContent { scope.launch { drawerState.close() } } }
                },
                content = body
            )
        }
    }
}
