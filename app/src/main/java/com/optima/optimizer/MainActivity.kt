package com.optima.optimizer

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.mutableStateOf
import com.optima.optimizer.core.Notifications
import com.optima.optimizer.ui.navigation.OptimaRoot
import com.optima.optimizer.ui.theme.OptimaTheme

/**
 * Single activity. Extends AppCompatActivity so the per-app language picker
 * (AppCompatDelegate.setApplicationLocales) works on Android 8-12 as well.
 */
class MainActivity : AppCompatActivity() {

    private val destination = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            destination.value = intent?.getStringExtra(Notifications.EXTRA_DESTINATION)
        }
        setContent {
            OptimaTheme {
                OptimaRoot(
                    startDestination = destination.value,
                    onDestinationConsumed = { destination.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        destination.value = intent.getStringExtra(Notifications.EXTRA_DESTINATION)
    }
}
