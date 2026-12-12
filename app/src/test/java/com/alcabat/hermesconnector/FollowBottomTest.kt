package com.alcabat.hermesconnector

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import com.alcabat.hermesconnector.ui.rememberFollowBottom
import kotlinx.coroutines.delay
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Pendant qu'une réponse s'écrit, on peut remonter dans la conversation sans être ramené en bas. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w400dp-h800dp")
class FollowBottomTest {
    @get:Rule val rule = createComposeRule()

    @Test fun userCanScrollUpWhileStreaming() {
        var follow = true
        var canForward = false
        rule.setContent {
            val list = rememberLazyListState()
            var answer by remember { mutableStateOf("") }
            val items = List(30) { "Message $it" } + answer
            // Réponse qui grandit en continu (un rafraîchissement toutes les 50 ms).
            LaunchedEffect(Unit) { while (true) { delay(50); answer += "mot " } }
            val (state, conn) = rememberFollowBottom(list, "c1", items.lastIndex, lastIsUser = false, itemCount = items.size, progress = answer.length)
            follow = state.value
            canForward = list.canScrollForward
            LazyColumn(state = list, modifier = Modifier.fillMaxSize().testTag("list").nestedScroll(conn)) {
                items(items) { Text(it) }
            }
        }
        rule.mainClock.advanceTimeBy(500)
        assertTrue("suit la réponse au départ", follow)
        assertFalse("en bas au départ", canForward)

        rule.onNodeWithTag("list").performTouchInput { swipeDown() } // doigt vers le bas = remonter
        rule.mainClock.advanceTimeBy(1500) // la réponse continue de s'écrire
        assertFalse("le suivi est coupé", follow)
        assertTrue("reste là où l'utilisateur a remonté", canForward)

        repeat(4) { rule.onNodeWithTag("list").performTouchInput { swipeUp() } } // retour tout en bas
        rule.mainClock.advanceTimeBy(1500)
        assertTrue("le suivi reprend une fois revenu en bas", follow)
    }
}
