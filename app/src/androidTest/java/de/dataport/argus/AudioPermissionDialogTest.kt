package de.dataport.argus

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.dataport.argus.ui.ArgusTheme
import de.dataport.argus.ui.AudioPermissionDialog
import de.dataport.argus.ui.AudioPermissionDialogState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AudioPermissionDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun retryDialogExposesTaggedActions() {
        var retried = false
        compose.setContent {
            ArgusTheme {
                AudioPermissionDialog(
                    state = AudioPermissionDialogState.RETRY,
                    onRetry = { retried = true },
                    onOpenSettings = {},
                    onDismiss = {}
                )
            }
        }

        compose.onNodeWithTag("audio-permission-denied-dialog").assertIsDisplayed()
        compose.onNodeWithTag("audio-permission-retry")
            .assertIsDisplayed()
            .assertHasClickAction()
            .performClick()
        compose.onNodeWithTag("audio-permission-cancel")
            .assertIsDisplayed()
            .assertHasClickAction()
        compose.runOnIdle { assertTrue(retried) }
    }

    @Test
    fun settingsDialogExposesTaggedSettingsAction() {
        var opened = false
        compose.setContent {
            ArgusTheme {
                AudioPermissionDialog(
                    state = AudioPermissionDialogState.SETTINGS,
                    onRetry = {},
                    onOpenSettings = { opened = true },
                    onDismiss = {}
                )
            }
        }

        compose.onNodeWithTag("audio-permission-settings")
            .assertIsDisplayed()
            .assertHasClickAction()
            .performClick()
        compose.runOnIdle { assertTrue(opened) }
    }
}
