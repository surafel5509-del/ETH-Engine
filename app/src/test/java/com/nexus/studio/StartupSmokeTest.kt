package com.nexus.studio

import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import androidx.compose.ui.test.ExperimentalComposeUiTestApi

/**
 * Launch smoke test: boots the real Application + MainActivity and composes the
 * browser screen under Robolectric. Fails if startup regresses (theme, Room,
 * DataStore, navigation, missing icon imports, ...).
 */
@OptIn(ExperimentalComposeUiTestApi::class)
@RunWith(RobolectricTestRunner::class)
class StartupSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appLaunchesToProjectBrowser() {
        composeRule.waitForIdle()
        composeRule.onNodeWithText("RECENT PROJECTS").assertExists()
        composeRule.onNodeWithText("New Project").assertExists()
    }

    @Test
    fun newProjectDialogOpens() {
        composeRule.waitForIdle()
        composeRule.onNodeWithText("New Project").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Name your scene").assertExists()
    }
}
