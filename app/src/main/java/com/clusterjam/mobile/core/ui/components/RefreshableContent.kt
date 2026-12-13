package com.clusterjam.mobile.core.ui.components

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import com.clusterjam.mobile.R

/** Content supplies a full-height scrollable, including its empty and error states. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefreshableContent(
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val refresh = { if (enabled && !isRefreshing) onRefresh() }
    val actionLabel = stringResource(R.string.refresh_content)
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = refresh,
        modifier =
            modifier.fillMaxSize().testTag("pullToRefresh").semantics {
                if (enabled && !isRefreshing)
                    customActions =
                        listOf(
                            CustomAccessibilityAction(actionLabel) {
                                refresh()
                                true
                            },
                        )
            },
        contentAlignment = contentAlignment,
        content = content,
    )
}
