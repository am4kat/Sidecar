package com.example.di

import androidx.compose.runtime.Composable
import com.example.domain.CatalogEnvironment
import com.example.domain.CatalogPolicySnapshot
import com.example.release.ReleaseCatalogEnvironment

/**
 * Release source-set EnvironmentFactory: physically omits Demo Drawer, status banner,
 * synthetic personas, and fault injectors from release APKs.
 */
object EnvironmentFactory {
    fun createEnvironment(): CatalogEnvironment = ReleaseCatalogEnvironment()

    @Composable
    fun StatusBanner(
        snapshot: CatalogPolicySnapshot,
        onOpenDrawer: () -> Unit,
    ) {
        // Intentionally empty in release builds.
    }

    @Composable
    fun RehearsalModalDrawer(
        isOpen: Boolean,
        onDismiss: () -> Unit,
        environment: CatalogEnvironment,
        snapshot: CatalogPolicySnapshot,
        onMessage: (String) -> Unit,
        content: @Composable () -> Unit,
    ) {
        content()
    }
}
