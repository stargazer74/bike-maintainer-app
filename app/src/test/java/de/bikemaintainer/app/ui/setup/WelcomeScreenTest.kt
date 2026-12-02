package de.bikemaintainer.app.ui.setup

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de")
class WelcomeScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun firstStartSaysTheAppIsTheCompanionToTheWebPortalAndNeedsAServer() {
        compose.setContent { WelcomeScreen(onOnlineAccount = {}, onOwnServer = {}) }
        compose.onNodeWithText("Bike Maintainer ist die Begleit-App zum Webportal.", substring = true).assertExists()
        compose.onNodeWithText("Ohne Bike-Maintainer-Server funktioniert sie nicht.", substring = true).assertExists()
        // A hint only – both choices stay right there.
        compose.onNodeWithText("Online-Konto").assertExists()
        compose.onNodeWithText("Eigener Server").assertExists()
    }
}
