package com.optima.optimizer.ui.apps

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.optima.optimizer.R
import com.optima.optimizer.ui.common.optimaViewModel
import com.optima.optimizer.ui.components.ScreenHeader
import com.optima.optimizer.ui.components.SegmentedTabs

/** "Приложения" tab: App Manager + Privacy Center. */
@Composable
fun AppsScreen(initialTab: Int, initialFilter: String) {
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    LaunchedEffect(initialTab) { tab = initialTab }
    val apps = optimaViewModel { AppsViewModel(it) }
    val privacy = optimaViewModel { PrivacyViewModel(it) }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            ScreenHeader(stringResource(R.string.apps_title), subtitle = stringResource(R.string.apps_subtitle))
            SegmentedTabs(
                tabs = listOf(stringResource(R.string.tab_apps), stringResource(R.string.tab_privacy)),
                selected = tab,
                onSelect = { tab = it },
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        Box(Modifier.weight(1f)) {
            if (tab == 0) AppManagerContent(apps, initialFilter) else PrivacyContent(privacy)
        }
    }
}
