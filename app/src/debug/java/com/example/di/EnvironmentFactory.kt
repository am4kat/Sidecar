package com.example.di

import androidx.compose.runtime.Composable
import com.example.debug.DebugRehearsalDrawer
import com.example.debug.DebugStatusBanner
import com.example.debug.FakeCatalogPolicyEngine
import com.example.domain.CatalogEnvironment
import com.example.domain.CatalogPolicySnapshot

/**
 * Debug source-set EnvironmentFactory providing FakeCatalogPolicyEngine,
 * discreet tappable status banner, and collapsible Demo Drawer.
 */
object EnvironmentFactory {
    fun createEnvironment(): CatalogEnvironment = FakeCatalogPolicyEngine()

    @Composable
    fun StatusBanner(
        snapshot: CatalogPolicySnapshot,
        onOpenDrawer: () -> Unit,
    ) {
        DebugStatusBanner(snapshot = snapshot, onOpenDrawer = onOpenDrawer)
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
        DebugRehearsalDrawer(
            isOpen = isOpen,
            onDismiss = onDismiss,
            environment = environment,
            snapshot = snapshot,
            onMessage = onMessage,
            content = content,
        )
    }
}
