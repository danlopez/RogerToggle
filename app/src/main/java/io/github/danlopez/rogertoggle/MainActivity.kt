package io.github.danlopez.rogertoggle

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.danlopez.rogertoggle.ui.DashboardScreen
import io.github.danlopez.rogertoggle.ui.DashboardViewModel
import io.github.danlopez.rogertoggle.ui.theme.RogerToggleTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RogerToggleTheme {
                val viewModel: DashboardViewModel = viewModel()
                DashboardScreen(viewModel = viewModel)
            }
        }
    }
}
