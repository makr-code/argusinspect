package de.dataport.argus.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import de.dataport.argus.BuildConfig
import kotlinx.coroutines.launch

internal enum class NavigationGroup(val title: String) {
    WORK("Arbeitsplatz"),
    INSPECTIONS("Kontrollen"),
    ADMINISTRATION("Verwaltung")
}

internal data class AppDestination(
    val route: String,
    val label: String,
    val title: String,
    val group: NavigationGroup
)

internal val appDestinations = listOf(
    AppDestination("home", "Dashboard", "Dashboard", NavigationGroup.WORK),
    AppDestination("packages/working", "Neue Kontrolle", "Neue Kontrolle", NavigationGroup.INSPECTIONS),
    AppDestination("inspections/open", "Entwürfe", "Kontrollen", NavigationGroup.INSPECTIONS),
    AppDestination("inspections/completed", "Abgeschlossene Kontrollen", "Kontrollen", NavigationGroup.INSPECTIONS),
    AppDestination("packages/all", "Pakete & Import", "Pakete & Import", NavigationGroup.ADMINISTRATION),
    AppDestination("packages/archived", "Importierte Akten", "Importierte Akten", NavigationGroup.ADMINISTRATION),
    AppDestination("recovery", "Medienwiederherstellung", "Medienwiederherstellung", NavigationGroup.ADMINISTRATION),
    AppDestination("backup", "Datensicherung", "Datensicherung", NavigationGroup.ADMINISTRATION),
    AppDestination("inspections/unsynced", "Synchronisationsstatus", "Synchronisationsstatus", NavigationGroup.ADMINISTRATION),
    AppDestination("installer", "Installationen", "Installationen", NavigationGroup.ADMINISTRATION),
    AppDestination("app-update", "App-Update", "App-Update", NavigationGroup.ADMINISTRATION),
    AppDestination("diagnostics", "Diagnose", "Diagnose", NavigationGroup.ADMINISTRATION)
) + if (BuildConfig.DEBUG) {
    listOf(
        AppDestination(
            "ai-assistant",
            "Lokaler KI-Assistent",
            "Lokaler KI-Assistent",
            NavigationGroup.INSPECTIONS
        ),
        AppDestination(
            "ai-benchmark",
            "LiteRT-LM-Benchmark",
            "LiteRT-LM-Benchmark",
            NavigationGroup.ADMINISTRATION
        )
    )
} else {
    emptyList()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppNavigation(
    navController: NavController,
    widthSizeClass: WindowWidthSizeClass,
    content: @Composable () -> Unit
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val route = backStackEntry?.destination?.route
    if (route == "inspection" || route == "archive") {
        content()
        return
    }

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val effectiveRoute = when (route) {
        "packages/{filter}" -> "packages/${backStackEntry?.arguments?.getString("filter")}"
        "inspections/{filter}" -> "inspections/${backStackEntry?.arguments?.getString("filter")}"
        else -> route
    }
    val destination = appDestinations.firstOrNull { effectiveRoute == it.route }
    val title = when {
        route == "archive" -> "Inspektionsakte"
        route == "summary" -> "Kontrollabschluss"
        route?.startsWith("packages/") == true -> "Checklistenpakete"
        route?.startsWith("inspections/") == true -> "Kontrollen"
        else -> destination?.title ?: "ARGUS"
    }
    val selectedRoute = destination?.route
    val drawerContent: @Composable (() -> Unit) -> Unit = { close ->
        NavigationDrawerContent(navController, selectedRoute, close)
    }
    val body: @Composable (Boolean) -> Unit = { showMenu ->
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(title) },
                    navigationIcon = {
                        if (showMenu && backStackEntry != null) {
                            IconButton(
                                onClick = { scope.launch { drawerState.open() } },
                                modifier = Modifier.testTag("main-navigation-open").semantics {
                                    contentDescription = "Hauptnavigation öffnen"
                                }
                            ) {
                                NavigationMenuIcon()
                            }
                        }
                    }
                )
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) { content() }
        }
    }

    if (widthSizeClass == WindowWidthSizeClass.Expanded) {
        PermanentNavigationDrawer(
            drawerContent = {
                PermanentDrawerSheet(Modifier.width(280.dp)) { drawerContent {} }
            },
            content = { body(false) }
        )
    } else {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet { drawerContent { scope.launch { drawerState.close() } } }
            },
            content = { body(true) }
        )
    }
}

@Composable
internal fun NavigationDrawerContent(
    navController: NavController,
    selectedRoute: String?,
    close: () -> Unit,
    inspectionSections: @Composable () -> Unit = {}
) {
    Column(
        Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 12.dp)
    ) {
        Text(
            "ARGUS",
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 16.dp),
            style = MaterialTheme.typography.titleLarge
        )
        HorizontalDivider()
        NavigationGroup.entries.forEach { group ->
            Text(
                group.title,
                modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 16.dp, bottom = 4.dp),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            appDestinations.filter { it.group == group }.forEach { item ->
                NavigationDrawerItem(
                    label = { Text(item.label) },
                    selected = item.route == selectedRoute,
                    onClick = {
                        navController.navigate(item.route) {
                            popUpTo("home") { inclusive = false }
                            launchSingleTop = true
                        }
                        close()
                    },
                    modifier = Modifier
                        .testTag("navigation:${item.route}")
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                )
            }
        }
        inspectionSections()
    }
}

@Composable
internal fun NavigationMenuIcon() {
    val color = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.size(24.dp)) {
        val stroke = 2.dp.toPx()
        listOf(6f, 12f, 18f).forEach { y ->
            drawLine(
                color,
                Offset(3.dp.toPx(), y.dp.toPx()),
                Offset(21.dp.toPx(), y.dp.toPx()),
                stroke,
                StrokeCap.Round
            )
        }
    }
}
