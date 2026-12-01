package com.optima.optimizer.ui.cleaner

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.optima.optimizer.R
import com.optima.optimizer.ui.common.optimaViewModel
import com.optima.optimizer.ui.components.ScreenHeader
import com.optima.optimizer.ui.components.SegmentedTabs
import com.optima.optimizer.ui.components.rememberSnackbarHost

/** "Очистка" tab: Smart Scanner + Storage Manager. */
@Composable
fun CleanerScreen(initialTab: Int, autoScan: Boolean) {
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    LaunchedEffect(initialTab) { tab = initialTab }
    val scanner = optimaViewModel { ScannerViewModel(it) }
    val storage = optimaViewModel { StorageViewModel(it) }
    val snackbar = rememberSnackbarHost()

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                ScreenHeader(stringResource(R.string.cleaner_title), subtitle = stringResource(R.string.cleaner_subtitle))
                SegmentedTabs(
                    tabs = listOf(stringResource(R.string.tab_scanner), stringResource(R.string.tab_storage)),
                    selected = tab,
                    onSelect = { tab = it },
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            Box(Modifier.weight(1f)) {
                if (tab == 0) ScannerContent(scanner, autoScan, snackbar) else StorageContent(storage)
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp))
    }
}
