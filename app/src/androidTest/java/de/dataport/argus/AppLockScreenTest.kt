package de.dataport.argus

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.dataport.argus.security.AppLockState
import de.dataport.argus.ui.AppLockScreen
import org.junit.Rule
import org.junit.Test

class AppLockScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun lockScreenProvidesUnlockAndSettingsActions() {
        var unlockRequested = false
        var settingsRequested = false
        compose.setContent {
            AppLockScreen(
                state = AppLockState(
                    locked = true,
                    errorMessage = "Authentifizierung abgebrochen."
                ),
                onUnlock = { unlockRequested = true },
                onOpenSettings = { settingsRequested = true }
            )
        }

        compose.onNodeWithTag("app-lock-screen").assertIsDisplayed()
        compose.onNodeWithText("ARGUS gesperrt").assertIsDisplayed()
        compose.onNodeWithTag("app-lock-error").assertIsDisplayed()
        compose.onNodeWithTag("app-lock-unlock")
            .assertHasClickAction()
            .performClick()
        compose.onNodeWithTag("app-lock-settings")
            .assertHasClickAction()
            .performClick()

        assert(unlockRequested)
        assert(settingsRequested)
    }
}
