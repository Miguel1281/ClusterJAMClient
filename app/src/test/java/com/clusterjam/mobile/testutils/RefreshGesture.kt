package com.clusterjam.mobile.testutils

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeContentTestRule

/** Exercise the actual nested-scroll gesture, including after scrolling to a footer. */
fun ComposeContentTestRule.pullToRefresh() {
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        .onFirst()
        .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -100_000f) }
    waitForIdle()
    onNodeWithTag("pullToRefresh").performTouchInput {
        swipeDown(startY = height * 0.18f, endY = height * 0.9f, durationMillis = 500)
    }
    waitForIdle()
}
