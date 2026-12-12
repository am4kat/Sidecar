package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.CatalogAppRoot
import com.example.ui.CatalogViewModel
import com.example.ui.theme.SidecarTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: CatalogViewModel = viewModel(factory = CatalogViewModel.Factory)
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val darkTheme = uiState.darkThemeOverride ?: isSystemInDarkTheme()
            SidecarTheme(darkTheme = darkTheme) {
                CatalogAppRoot(
                    viewModel = viewModel,
                    uiState = uiState,
                    isDarkTheme = darkTheme,
                )
            }
        }
    }
}
