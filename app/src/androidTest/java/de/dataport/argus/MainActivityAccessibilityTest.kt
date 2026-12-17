package de.dataport.argus

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class MainActivityAccessibilityTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null

    @Inject
    lateinit var database: de.dataport.argus.data.local.ArgusDatabase

    @Before
    fun launchCleanApp() {
        hiltRule.inject()
        runBlocking(Dispatchers.IO) {
            database.clearAllTables()
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun closeApp() {
        scenario?.close()
    }

    @Test
    fun dashboardExposesAccessiblePrimaryNavigation() {
        compose.waitUntilNodeExists("dashboard")
        compose.onNodeWithTag("main-navigation-open")
            .assertIsDisplayed()
            .assertHasClickAction()
        compose.onNodeWithTag("dashboard-start-inspection")
            .assertIsDisplayed()
            .assertHasClickAction()
        compose.onNodeWithTag("ai-assistant-dock").assertIsDisplayed()
        compose.onNodeWithTag("ai-assistant-input").assertIsNotEnabled()
    }

    @Test
    fun diagnosticsAreAccessibleFromAdministrationNavigation() {
        compose.waitUntilNodeExists("dashboard")
        compose.onNodeWithTag("main-navigation-open").performClick()
        compose.onNodeWithTag("navigation:diagnostics").performScrollTo().performClick()
        compose.waitUntilNodeExists("diagnostics-screen")
        compose.onNodeWithTag("ai-assistant-dock").assertIsDisplayed()
        compose.onNodeWithTag("diagnostics-export")
            .assertIsDisplayed()
            .assertHasClickAction()
    }

    @Test
    fun appUpdateIsAccessibleFromAdministrationNavigation() {
        compose.waitUntilNodeExists("dashboard")
        compose.onNodeWithTag("main-navigation-open").performClick()
        compose.onNodeWithTag("navigation:app-update").performScrollTo().performClick()
        compose.waitUntilNodeExists("app-update-screen")
        compose.onNodeWithText("Erneut prüfen")
            .assertIsDisplayed()
            .assertHasClickAction()
    }

    @Test
    fun packageTemplateExportActionIsAccessible() {
        compose.waitUntilNodeExists("dashboard")
        compose.onNodeWithTag("main-navigation-open").performClick()
        compose.onNodeWithTag("navigation:packages/all").performClick()
        compose.waitUntilNodeExists("export-package-template")
        compose.onNodeWithTag("export-package-template")
            .assertIsDisplayed()
            .assertHasClickAction()
    }

    @Test
    fun benchmarkScreenDoesNotCrashInsideAppShell() {
        compose.waitUntilNodeExists("dashboard")
        compose.onNodeWithTag("main-navigation-open").performClick()
        compose.onNodeWithTag("navigation:ai-benchmark").performScrollTo().performClick()
        compose.waitUntilNodeExists("ai-benchmark-screen")
        compose.onNodeWithText("CPU-Benchmark starten").assertIsDisplayed()
    }

    @Test
    fun localDemoCanBeStartedAnsweredAndCompleted() {
        compose.waitUntilNodeExists("dashboard")
        compose.onNodeWithTag("dashboard-start-inspection").performClick()
        compose.waitUntilNodeExists("import-working-demo")
        compose.onNodeWithTag("import-working-demo").performClick()

        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("Demo-Paket importiert.").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("OK").performClick()
        compose.onNodeWithTag(
            "package-select:argus_demo_biogas:1.4"
        ).performScrollTo().performClick()
        compose.waitUntilNodeExists("start-inspection-confirm")
        compose.onNodeWithText("Aktenzeichen").performTextInput("A11Y-001")
        compose.onNodeWithTag("start-inspection-confirm").performClick()

        compose.waitUntilNodeExists("section-toggle:organisation")
        compose.onNodeWithTag("ai-assistant-dock").assertIsDisplayed()
        compose.onNodeWithTag("ai-assistant-input").assertIsEnabled()
        compose.onNodeWithTag("section-toggle:organisation").performClick()
        compose.waitUntilNodeExists("question:contact")
        selectAnswer("contact", "Erfüllt")
        compose.onNodeWithTag("section-toggle:operating_areas").performScrollTo().performClick()
        compose.waitUntilNodeExists("question:safety")
        selectAnswer("safety", "Erfüllt")

        confirmSection("organisation")
        confirmSection("operating_areas")
        compose.onNodeWithTag("inspection-summary").performScrollTo().performClick()
        compose.waitUntilNodeExists("choice:Abschließende Gesamtbewertung")
        compose.onNodeWithTag("choice:Abschließende Gesamtbewertung")
            .performScrollTo()
            .performClick()
        compose.waitUntilNodeExists(
            "choice-option:Abschließende Gesamtbewertung:Keine wesentlichen Auffälligkeiten"
        )
        compose.onNodeWithTag(
            "choice-option:Abschließende Gesamtbewertung:Keine wesentlichen Auffälligkeiten"
        ).performClick()
        compose.onNodeWithTag("inspection-complete")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        compose.waitUntilNodeExists("inspection-complete-confirm")
        compose.onNodeWithTag("inspection-complete-confirm").performClick()
        compose.waitUntilNodeExists("inspection-export")
    }

    private fun selectAnswer(questionId: String, option: String) {
        val tag = "answer:$questionId:$option"
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText(
                "Antwort wird dauerhaft gespeichert."
            ).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun confirmSection(sectionId: String) {
        compose.onNodeWithTag("section-confirm:$sectionId")
            .performScrollTo()
            .performClick()
    }

    private fun ComposeTestRule.waitUntilNodeExists(tag: String) {
        waitUntil(timeoutMillis = 10_000) {
            onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
