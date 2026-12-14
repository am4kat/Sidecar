package com.example.debug

import androidx.lifecycle.SavedStateHandle
import com.example.domain.AuthDecision
import com.example.domain.EnrollmentStatus
import com.example.domain.FailureStage
import com.example.domain.FaultType
import com.example.domain.InstallOutcome
import com.example.domain.RedemptionResult
import com.example.domain.TransferJobKey
import com.example.domain.TransferStage
import com.example.ui.CatalogViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogPolicyEngineTest {

    private lateinit var engine: FakeCatalogPolicyEngine
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        engine = FakeCatalogPolicyEngine()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `dual pantry cards have distinct packages publishers and icons and Jules sees Home only`() {
        val rowanDiscovery = engine.discover(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, "")
        val rowanAll = rowanDiscovery.updatesAvailable + rowanDiscovery.otherApps
        val pantryApps = rowanAll.filter { it.name == "Pantry Cards" }
        assertEquals(2, pantryApps.size)
        assertEquals(2, pantryApps.map { it.packageId }.toSet().size)
        assertEquals(2, pantryApps.map { it.publisher }.toSet().size)
        assertEquals(2, pantryApps.map { it.iconKind }.toSet().size)

        // Updates available must be separated first
        assertTrue(rowanDiscovery.updatesAvailable.all { it.hasUpdate })
        assertTrue(rowanDiscovery.otherApps.none { it.hasUpdate })

        val julesDiscovery = engine.discover(SyntheticSeedFixtures.DEVICE_JULES_PHONE, "")
        val julesAll = julesDiscovery.updatesAvailable + julesDiscovery.otherApps
        assertTrue(julesAll.all { it.collectionId == SyntheticSeedFixtures.COLLECTION_HOME })
        assertEquals(1, julesAll.count { it.name == "Pantry Cards" })
    }

    @Test
    fun `enrollment expiry strictly uses now less than expiresAtMillis at 59999 60000 and 60001 ms`() {
        // 59,999 ms -> succeeds
        val g1 = engine.createEnrollmentOffer(
            SyntheticSeedFixtures.DEVICE_ROWAN_TABLET,
            SyntheticSeedFixtures.COLLECTION_GARDEN,
        )
        engine.confirmIdentityForGrant(g1.grantId)
        engine.approveByOwner(g1.grantId)
        engine.advanceByMillis(59_999L)
        val resAt59999 = engine.redeemGrant(g1.grantId, SyntheticSeedFixtures.DEVICE_ROWAN_TABLET)
        assertTrue("59,999 ms must succeed", resAt59999 is RedemptionResult.Success)

        // Reset clock and test exactly 60,000 ms -> must reject
        engine.reset()
        val g2 = engine.createEnrollmentOffer(
            SyntheticSeedFixtures.DEVICE_ROWAN_TABLET,
            SyntheticSeedFixtures.COLLECTION_GARDEN,
        )
        engine.confirmIdentityForGrant(g2.grantId)
        engine.approveByOwner(g2.grantId)
        engine.advanceByMillis(60_000L)
        val resAt60000 = engine.redeemGrant(g2.grantId, SyntheticSeedFixtures.DEVICE_ROWAN_TABLET)
        assertTrue("Exactly 60,000 ms must reject", resAt60000 is RedemptionResult.Failure)

        // Reset clock and test 60,001 ms -> must reject
        engine.reset()
        val g3 = engine.createEnrollmentOffer(
            SyntheticSeedFixtures.DEVICE_ROWAN_TABLET,
            SyntheticSeedFixtures.COLLECTION_GARDEN,
        )
        engine.confirmIdentityForGrant(g3.grantId)
        engine.approveByOwner(g3.grantId)
        engine.advanceByMillis(60_001L)
        val resAt60001 = engine.redeemGrant(g3.grantId, SyntheticSeedFixtures.DEVICE_ROWAN_TABLET)
        assertTrue("60,001 ms must reject", resAt60001 is RedemptionResult.Failure)
    }

    @Test
    fun `copied link alone grants nothing and simultaneous cancellation and reopen fail closed`() {
        val offer = engine.createEnrollmentOffer(
            SyntheticSeedFixtures.DEVICE_ROWAN_TABLET,
            SyntheticSeedFixtures.COLLECTION_GARDEN,
        )
        // Copied link without identity confirmation or owner approval
        assertTrue(engine.redeemGrant(offer.grantId, SyntheticSeedFixtures.DEVICE_ROWAN_TABLET) is RedemptionResult.Failure)

        engine.confirmIdentityForGrant(offer.grantId)
        // Still missing owner approval
        assertTrue(engine.redeemGrant(offer.grantId, SyntheticSeedFixtures.DEVICE_ROWAN_TABLET) is RedemptionResult.Failure)

        engine.approveByOwner(offer.grantId)
        // Wrong device fails closed
        assertTrue(engine.redeemGrant(offer.grantId, SyntheticSeedFixtures.DEVICE_JULES_PHONE) is RedemptionResult.Failure)

        // Simultaneous redemption lets only first succeed
        val (first, second) = engine.triggerSimultaneousRedemption(
            offer.grantId,
            SyntheticSeedFixtures.DEVICE_ROWAN_TABLET,
        )
        assertTrue(first is RedemptionResult.Success)
        assertTrue(second is RedemptionResult.Failure)

        // Reopening redeemed link fails closed
        assertTrue(engine.reopenGrantLink(offer.grantId, SyntheticSeedFixtures.DEVICE_ROWAN_TABLET) is RedemptionResult.Failure)

        // Cancelled link fails closed
        val cancelOffer = engine.createEnrollmentOffer(
            SyntheticSeedFixtures.DEVICE_ROWAN_PHONE,
            SyntheticSeedFixtures.COLLECTION_GARDEN,
        )
        engine.confirmIdentityForGrant(cancelOffer.grantId)
        engine.approveByOwner(cancelOffer.grantId)
        val cancelled = engine.cancelGrant(cancelOffer.grantId)
        assertEquals(EnrollmentStatus.CANCELLED, cancelled?.status)
        assertTrue(engine.reopenGrantLink(cancelOffer.grantId, SyntheticSeedFixtures.DEVICE_ROWAN_PHONE) is RedemptionResult.Failure)
    }

    @Test
    fun `transfer jobs are isolated by deviceId and packageId and preserve one job per device package`() {
        val pkg = SyntheticSeedFixtures.PKG_GARDEN_PANTRY
        val phoneJob = engine.startOrResumeTransfer(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)
        val tabletJob = engine.startOrResumeTransfer(SyntheticSeedFixtures.DEVICE_ROWAN_TABLET, pkg)

        // Re-requesting active job preserves the single active job per (deviceId, packageId)
        val resumedPhoneJob = engine.startOrResumeTransfer(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)
        assertEquals(phoneJob.key, resumedPhoneJob.key)

        // Cancelling phone's job leaves tablet's job active
        engine.cancelTransfer(phoneJob.key)
        val snapshot = engine.state.value
        assertEquals(TransferStage.CANCELLED, snapshot.transferJobs[phoneJob.key]?.stage)
        assertEquals(TransferStage.DOWNLOADING, snapshot.transferJobs[tabletJob.key]?.stage)
    }

    @Test
    fun `garden withdrawal mid-transfer clears both Rowan devices and preserves Home and Jules`() {
        val offer = engine.createEnrollmentOffer(
            SyntheticSeedFixtures.DEVICE_ROWAN_TABLET,
            SyntheticSeedFixtures.COLLECTION_GARDEN,
        )
        val job = engine.startOrResumeTransfer(
            SyntheticSeedFixtures.DEVICE_ROWAN_PHONE,
            SyntheticSeedFixtures.PKG_GARDEN_PANTRY,
        )
        assertEquals(TransferStage.DOWNLOADING, job.stage)

        // Withdraw Garden before transfer finishes
        engine.withdrawCollection(SyntheticSeedFixtures.COLLECTION_GARDEN)

        // Recheck fails at download retrieval
        val afterStep = engine.advanceTransfer(job.key)
        assertEquals(TransferStage.FAILED, afterStep?.stage)
        assertEquals(FailureStage.AUTHORIZATION, afterStep?.failureStage)

        // Listings, search, detail, and pending grants cleared on BOTH Rowan devices
        val phoneSearch = engine.discover(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, "Pantry")
        assertTrue((phoneSearch.updatesAvailable + phoneSearch.otherApps).none { it.collectionId == SyntheticSeedFixtures.COLLECTION_GARDEN })
        assertNull(engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, SyntheticSeedFixtures.PKG_GARDEN_PANTRY))
        assertNull(engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_TABLET, SyntheticSeedFixtures.PKG_GARDEN_PANTRY))

        // Pending offer revoked & reopen fails closed
        assertEquals(EnrollmentStatus.REVOKED, engine.state.value.activeGrant?.status)
        assertTrue(engine.reopenGrantLink(offer.grantId, SyntheticSeedFixtures.DEVICE_ROWAN_TABLET) is RedemptionResult.Failure)

        // Home and Jules preserved
        assertNotNull(engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, SyntheticSeedFixtures.PKG_HOME_PANTRY))
        assertNotNull(engine.findApp(SyntheticSeedFixtures.DEVICE_JULES_PHONE, SyntheticSeedFixtures.PKG_HOME_PANTRY))
        assertNotNull(engine.state.value.installedCopiesNote)
    }

    @Test
    fun `pre-install recheck catches withdrawal while awaiting confirmation stale cache and persona switch`() {
        val pkg = SyntheticSeedFixtures.PKG_GARDEN_PANTRY
        val phoneKey = TransferJobKey(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)

        // 1. Advance to AWAITING_INSTALL_CONFIRM then withdraw Garden before confirming install
        engine.startOrResumeTransfer(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)
        engine.advanceTransfer(phoneKey, 0.5f)
        engine.advanceTransfer(phoneKey, 0.5f)
        assertEquals(TransferStage.AWAITING_INSTALL_CONFIRM, engine.state.value.transferJobs[phoneKey]?.stage)

        // Live pre-install recheck must override stale cache and reject!
        val awaitingJob = engine.state.value.transferJobs[phoneKey]!!
        engine.setStaleCacheSimulated(true)
        engine.withdrawCollection(SyntheticSeedFixtures.COLLECTION_GARDEN)

        val authCheck = engine.authorizePreInstall(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)
        assertTrue(authCheck is AuthDecision.Denied && authCheck.isStaleCache)
        val installOutcome = engine.confirmSystemInstall(phoneKey, awaitingJob.attemptId)
        assertTrue(installOutcome is InstallOutcome.Rejected && installOutcome.stage == FailureStage.AUTHORIZATION)

        // 2. Switching recipient persona mid-transfer blocks pre-install confirmation
        engine.resetAll()
        val homePkg = SyntheticSeedFixtures.PKG_HOME_PANTRY
        val rowanHomeKey = TransferJobKey(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, homePkg)
        engine.startOrResumeTransfer(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, homePkg)
        val stagedHome = engine.advanceTransfer(rowanHomeKey, 1.0f)!!
        engine.selectDevice(SyntheticSeedFixtures.DEVICE_JULES_PHONE)
        val switchedOutcome = engine.confirmSystemInstall(rowanHomeKey, stagedHome.attemptId)
        assertTrue(switchedOutcome is InstallOutcome.Rejected && switchedOutcome.stage == FailureStage.AUTHORIZATION)
    }

    @Test
    fun `revoking tablet keeps phone active and injected faults preserve installed version`() {
        engine.setDeviceRevoked(SyntheticSeedFixtures.DEVICE_ROWAN_TABLET, true)
        assertTrue(engine.discover(SyntheticSeedFixtures.DEVICE_ROWAN_TABLET, "").updatesAvailable.isEmpty())
        assertTrue(engine.discover(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, "").updatesAvailable.isNotEmpty())

        // Inject each fault and ensure installed version stays at v10
        val homePkg = SyntheticSeedFixtures.PKG_HOME_PANTRY
        val key = TransferJobKey(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, homePkg)
        listOf(
            FaultType.DIGEST_MISMATCH,
            FaultType.CHANGED_SIGNER,
            FaultType.LOWER_VERSION,
            FaultType.LOW_SPACE,
            FaultType.USER_CANCELLED,
        ).forEach { fault ->
            engine.resetScenario()
            engine.setInjectedFault(fault)
            engine.startOrResumeTransfer(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, homePkg)
            val stepped = engine.advanceTransfer(key, 1.0f)!!
            if (fault == FaultType.USER_CANCELLED) {
                val outcome = engine.confirmSystemInstall(key, stepped.attemptId, userCancelled = false)
                assertTrue(outcome is InstallOutcome.Cancelled)
            } else {
                assertEquals(TransferStage.FAILED, stepped.stage)
            }
            val stillV10 = engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, homePkg)
            assertEquals(10, stillV10?.installedVersionCode)
        }

        // Offline check disables download honestly
        engine.resetScenario()
        engine.setOffline(true)
        val offlineJob = engine.startOrResumeTransfer(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, homePkg)
        assertEquals(TransferStage.FAILED, offlineJob.stage)
        assertEquals(FailureStage.OFFLINE, offlineJob.failureStage)
        assertFalse(engine.discover(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, "").updatesAvailable.isEmpty())
    }

    @Test
    fun `withdrawn app detail selection must stay cleared when collection is later restored`() = runTest {
        val vm = CatalogViewModel(SavedStateHandle(), engine)
        val collectJob = launch { vm.uiState.collect {} }

        vm.selectApp(SyntheticSeedFixtures.PKG_GARDEN_PANTRY)
        val beforeWithdraw = vm.uiState.first { it.selectedApp != null }
        assertEquals(SyntheticSeedFixtures.PKG_GARDEN_PANTRY, beforeWithdraw.selectedPackageId)

        // Withdraw Garden -> selection clears
        engine.withdrawCollection(SyntheticSeedFixtures.COLLECTION_GARDEN)
        val afterWithdraw = vm.uiState.first { it.selectedApp == null }
        assertNull(afterWithdraw.selectedPackageId)

        // Restore Garden -> previously cleared detail selection MUST NOT resurrect
        engine.restoreCollection(SyntheticSeedFixtures.COLLECTION_GARDEN)
        val afterRestore = vm.uiState.first { state ->
            state.policySnapshot.authorizedCollections.any { it.id == SyntheticSeedFixtures.COLLECTION_GARDEN }
        }
        assertNull("Stale selection resurrected after collection restore!", afterRestore.selectedPackageId)
        assertNull("Stale detail app resurrected after collection restore!", afterRestore.selectedApp)
        collectJob.cancel()
    }

    @Test
    fun `install prompt dialog scopes strictly to active device in CatalogViewModel`() = runTest {
        val vm = CatalogViewModel(SavedStateHandle(), engine)
        val collectJob = launch { vm.uiState.collect {} }
        val phoneKey = TransferJobKey(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, SyntheticSeedFixtures.PKG_HOME_PANTRY)

        vm.startTransfer(SyntheticSeedFixtures.PKG_HOME_PANTRY, autoAdvance = false)
        repeat(3) { vm.stepTransferOnce(phoneKey) }
        val awaiting = vm.uiState.first { it.pendingInstallPrompt?.key == phoneKey }
        assertNotNull(awaiting.pendingInstallPrompt)

        // Switching active device to Jules Phone must clear Rowan Phone's install prompt from UI state!
        engine.selectDevice(SyntheticSeedFixtures.DEVICE_JULES_PHONE)
        val afterSwitch = vm.uiState.first { it.policySnapshot.activeDevice?.deviceId == SyntheticSeedFixtures.DEVICE_JULES_PHONE }
        assertNull(
            "Install prompt for rowan_phone leaked after switching active device to jules_phone!",
            afterSwitch.pendingInstallPrompt,
        )

        // Switching to Rowan Tablet must also not display Rowan Phone's prompt
        engine.selectDevice(SyntheticSeedFixtures.DEVICE_ROWAN_TABLET)
        val onTablet = vm.uiState.first { it.policySnapshot.activeDevice?.deviceId == SyntheticSeedFixtures.DEVICE_ROWAN_TABLET }
        assertNull(
            "Install prompt for rowan_phone leaked after switching active device to rowan_tablet!",
            onTablet.pendingInstallPrompt,
        )
        collectJob.cancel()
    }

    @Test
    fun `engine blocks cross device same person publisher unfinished missing cancelled replay and superseded callbacks`() {
        val pkg = SyntheticSeedFixtures.PKG_HOME_PANTRY
        val phoneKey = TransferJobKey(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)
        val tabletKey = TransferJobKey(SyntheticSeedFixtures.DEVICE_ROWAN_TABLET, pkg)

        // 1. Missing transfer -> rejected, zero installs
        val missing = engine.confirmSystemInstall(phoneKey, expectedAttemptId = 999L)
        assertTrue(missing is InstallOutcome.Rejected)
        assertEquals(10, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)

        // 2. Unfinished DOWNLOADING transfer -> rejected, job remains DOWNLOADING
        val started = engine.startOrResumeTransfer(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)
        assertEquals(TransferStage.DOWNLOADING, started.stage)
        val unfinished = engine.confirmSystemInstall(phoneKey, started.attemptId)
        assertTrue(unfinished is InstallOutcome.Rejected)
        assertEquals(TransferStage.DOWNLOADING, engine.state.value.transferJobs[phoneKey]?.stage)
        assertEquals(10, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)

        // 3. Advance phone to AWAITING_INSTALL_CONFIRM and also start an active tablet job to prove isolation
        val stagedPhone = engine.advanceTransfer(phoneKey, 1.0f)!!
        assertEquals(TransferStage.AWAITING_INSTALL_CONFIRM, stagedPhone.stage)
        val tabletJob = engine.startOrResumeTransfer(SyntheticSeedFixtures.DEVICE_ROWAN_TABLET, pkg)
        assertEquals(TransferStage.DOWNLOADING, tabletJob.stage)

        // Switch from Rowan's phone -> Rowan's tablet (same person!) -> MUST REJECT
        engine.selectDevice(SyntheticSeedFixtures.DEVICE_ROWAN_TABLET)
        assertTrue(engine.confirmSystemInstall(phoneKey, stagedPhone.attemptId) is InstallOutcome.Rejected)
        assertEquals(10, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)

        // Switch to Jules -> MUST REJECT
        engine.selectDevice(SyntheticSeedFixtures.DEVICE_JULES_PHONE)
        assertTrue(engine.confirmSystemInstall(phoneKey, stagedPhone.attemptId) is InstallOutcome.Rejected)

        // Switch to Publisher -> MUST REJECT
        engine.selectDevice(SyntheticSeedFixtures.DEVICE_PUBLISHER_CONSOLE)
        assertTrue(engine.confirmSystemInstall(phoneKey, stagedPhone.attemptId) is InstallOutcome.Rejected)

        // 4. Switch back to Rowan's phone, cancel -> stale confirm on cancelled attempt rejected, tablet job intact
        engine.selectDevice(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE)
        engine.cancelTransfer(phoneKey)
        assertTrue(engine.confirmSystemInstall(phoneKey, stagedPhone.attemptId) is InstallOutcome.Rejected)
        assertEquals(TransferStage.DOWNLOADING, engine.state.value.transferJobs[tabletKey]?.stage)
        assertEquals(10, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)

        // 5. Replacement transfer (retry) gets a new attemptId; old attemptId cannot confirm replacement job!
        engine.retryTransfer(phoneKey)!!
        val stagedReplacement = engine.advanceTransfer(phoneKey, 1.0f)!!
        assertTrue(stagedReplacement.attemptId != stagedPhone.attemptId)
        val staleAttemptConfirm = engine.confirmSystemInstall(phoneKey, stagedPhone.attemptId)
        assertTrue(staleAttemptConfirm is InstallOutcome.Rejected)
        assertEquals(TransferStage.AWAITING_INSTALL_CONFIRM, engine.state.value.transferJobs[phoneKey]?.stage)
        assertEquals(10, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)

        // 6. Competing concurrent confirmations: exactly ONE succeeds, replay rejects
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        val ready = java.util.concurrent.CountDownLatch(2)
        val go = java.util.concurrent.CountDownLatch(1)
        val f1 = pool.submit(java.util.concurrent.Callable {
            ready.countDown()
            go.await()
            engine.confirmSystemInstall(phoneKey, stagedReplacement.attemptId)
        })
        val f2 = pool.submit(java.util.concurrent.Callable {
            ready.countDown()
            go.await()
            engine.confirmSystemInstall(phoneKey, stagedReplacement.attemptId)
        })
        ready.await()
        go.countDown()
        val outcomes = listOf(f1.get(), f2.get())
        pool.shutdown()

        assertEquals(1, outcomes.count { it is InstallOutcome.Installed })
        assertEquals(1, outcomes.count { it is InstallOutcome.Rejected })
        assertEquals(12, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)

        // Subsequent explicit replay rejects cleanly and leaves tablet job intact
        assertTrue(engine.confirmSystemInstall(phoneKey, stagedReplacement.attemptId) is InstallOutcome.Rejected)
        assertEquals(TransferStage.DOWNLOADING, engine.state.value.transferJobs[tabletKey]?.stage)
    }

    @Test
    fun `retained confirmation and dismiss from pre-reset attempt A cannot resolve or dismiss post-reset attempt B`() = runTest {
        val schedulerDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(schedulerDispatcher)
        try {
            val vm = CatalogViewModel(SavedStateHandle(), engine)
            val collectJob = launch { vm.uiState.collect {} }
            val pkg = SyntheticSeedFixtures.PKG_HOME_PANTRY
            val phoneKey = TransferJobKey(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)

            // 1. Stage A to AWAITING_INSTALL_CONFIRM and retain its prompt callback token.
            vm.startTransfer(pkg, autoAdvance = false)
            repeat(3) { vm.stepTransferOnce(phoneKey) }
            testScheduler.runCurrent()
            val promptA = vm.uiState.first { it.pendingInstallPrompt?.key == phoneKey }.pendingInstallPrompt!!
            val attemptA = engine.state.value.transferJobs[phoneKey]!!
            assertEquals(TransferStage.AWAITING_INSTALL_CONFIRM, attemptA.stage)

            // 2. Full reset, then stage B for the exact same device and package.
            engine.resetAll()
            testScheduler.runCurrent()
            vm.startTransfer(pkg, autoAdvance = false)
            repeat(3) { vm.stepTransferOnce(phoneKey) }
            testScheduler.runCurrent()

            val promptB = vm.uiState.first { it.pendingInstallPrompt?.key == phoneKey }.pendingInstallPrompt!!
            val attemptB = engine.state.value.transferJobs[phoneKey]!!
            assertTrue("Attempt ID must never repeat across resetAll()", attemptB.attemptId > attemptA.attemptId)
            assertTrue("Generation must advance on resetAll()", attemptB.scenarioGeneration > attemptA.scenarioGeneration)
            assertEquals(1.0f, attemptB.progress, 0.0001f)
            assertEquals(10, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)

            // 3. Deliver A's retained confirmation AND A's retained dismiss callback.
            vm.resolveInstallPrompt(promptA, userCancelled = false)
            vm.dismissInstallPrompt(promptA)
            testScheduler.runCurrent()

            // B must stay pending and visible, progress & installed version unchanged!
            val stateAfterStaleA = vm.uiState.value
            assertEquals(promptB, stateAfterStaleA.pendingInstallPrompt)
            val liveB = engine.state.value.transferJobs[phoneKey]!!
            assertEquals(attemptB.attemptId, liveB.attemptId)
            assertEquals(TransferStage.AWAITING_INSTALL_CONFIRM, liveB.stage)
            assertEquals(1.0f, liveB.progress, 0.0001f)
            assertEquals(10, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)

            // 4. B itself still completes cleanly once, and a second confirm rejects.
            vm.resolveInstallPrompt(promptB, userCancelled = false)
            testScheduler.runCurrent()
            assertNull(vm.uiState.value.pendingInstallPrompt)
            assertEquals(TransferStage.INSTALLED, engine.state.value.transferJobs[phoneKey]?.stage)
            assertEquals(12, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)

            val replay = engine.confirmSystemInstall(phoneKey, promptB.attemptId, expectedGeneration = promptB.scenarioGeneration)
            assertTrue(replay is InstallOutcome.Rejected)
            collectJob.cancel()
        } finally {
            Dispatchers.setMain(testDispatcher)
        }
    }

    @Test
    fun `reset during delayed advance invalidates stale stepper runner and stale callback leaves replacement B intact`() = runTest {
        val schedulerDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(schedulerDispatcher)
        try {
            val vm = CatalogViewModel(SavedStateHandle(), engine)
            val collectJob = launch { vm.uiState.collect {} }
            val pkg = SyntheticSeedFixtures.PKG_HOME_PANTRY
            val phoneKey = TransferJobKey(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)

            // Start A with controllable delayed autoAdvance and advance one 450ms step only.
            vm.startTransfer(pkg, autoAdvance = true)
            testScheduler.advanceTimeBy(450L)
            testScheduler.runCurrent()
            val midA = engine.state.value.transferJobs[phoneKey]!!
            assertEquals(TransferStage.DOWNLOADING, midA.stage)
            assertEquals(0.45f, midA.progress, 0.001f)

            // Capture stale confirm/cancel handles from A, then reset mid-delayed-advance.
            val stalePromptA = com.example.domain.PendingInstallPrompt(phoneKey, midA.attemptId, midA.scenarioGeneration)
            engine.resetScenario()
            testScheduler.runCurrent()

            // Stage B manually without advancing past initial 10%, then let virtual time run well past A's remaining delays.
            vm.startTransfer(pkg, autoAdvance = false)
            testScheduler.runCurrent()
            val initialB = engine.state.value.transferJobs[phoneKey]!!
            assertTrue(initialB.attemptId > midA.attemptId)
            assertTrue(initialB.scenarioGeneration > midA.scenarioGeneration)
            assertEquals(0.10f, initialB.progress, 0.001f)

            testScheduler.advanceTimeBy(2_000L)
            testScheduler.runCurrent()

            // B must STILL sit untouched at initial 0.10f DOWNLOADING!
            val stillB = engine.state.value.transferJobs[phoneKey]!!
            assertEquals(initialB.attemptId, stillB.attemptId)
            assertEquals(TransferStage.DOWNLOADING, stillB.stage)
            assertEquals(0.10f, stillB.progress, 0.001f)
            assertNull(vm.uiState.value.pendingInstallPrompt)

            // Advance B to confirmation and run A's old confirm/dismiss/cancel/advance callbacks -> zero effect on B.
            repeat(3) { vm.stepTransferOnce(phoneKey) }
            testScheduler.runCurrent()
            val promptB = vm.uiState.first { it.pendingInstallPrompt?.key == phoneKey }.pendingInstallPrompt!!
            assertEquals(TransferStage.AWAITING_INSTALL_CONFIRM, engine.state.value.transferJobs[phoneKey]?.stage)

            vm.resolveInstallPrompt(stalePromptA, userCancelled = false)
            vm.dismissInstallPrompt(stalePromptA)
            vm.cancelTransfer(phoneKey, expectedAttemptId = midA.attemptId, expectedGeneration = midA.scenarioGeneration)
            assertNull(engine.advanceTransfer(phoneKey, 0.5f, expectedAttemptId = midA.attemptId, expectedGeneration = midA.scenarioGeneration))
            testScheduler.runCurrent()

            val afterStaleOps = engine.state.value.transferJobs[phoneKey]!!
            assertEquals(promptB, vm.uiState.value.pendingInstallPrompt)
            assertEquals(initialB.attemptId, afterStaleOps.attemptId)
            assertEquals(TransferStage.AWAITING_INSTALL_CONFIRM, afterStaleOps.stage)
            assertEquals(1.0f, afterStaleOps.progress, 0.0001f)
            assertEquals(10, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)

            // Complete B cleanly once.
            vm.resolveInstallPrompt(promptB, userCancelled = false)
            testScheduler.runCurrent()
            assertEquals(TransferStage.INSTALLED, engine.state.value.transferJobs[phoneKey]?.stage)
            assertEquals(12, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)
            collectJob.cancel()
        } finally {
            Dispatchers.setMain(testDispatcher)
        }
    }

    @Test
    fun `cancel and retry without resetting isolates delayed advance and stale callbacks from replacement job`() = runTest {
        val schedulerDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(schedulerDispatcher)
        try {
            val vm = CatalogViewModel(SavedStateHandle(), engine)
            val collectJob = launch { vm.uiState.collect {} }
            val pkg = SyntheticSeedFixtures.PKG_HOME_PANTRY
            val phoneKey = TransferJobKey(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)

            // Start A with autoAdvance, advance 1 step, then capture A's identity and cancel + retry without reset.
            vm.startTransfer(pkg, autoAdvance = true)
            testScheduler.advanceTimeBy(450L)
            testScheduler.runCurrent()
            val attemptA = engine.state.value.transferJobs[phoneKey]!!
            val stalePromptA = com.example.domain.PendingInstallPrompt(phoneKey, attemptA.attemptId, attemptA.scenarioGeneration)

            vm.cancelTransfer(phoneKey)
            vm.retryTransfer(phoneKey, autoAdvance = false)
            testScheduler.runCurrent()

            val attemptB = engine.state.value.transferJobs[phoneKey]!!
            assertTrue(attemptB.attemptId > attemptA.attemptId)
            assertEquals(TransferStage.DOWNLOADING, attemptB.stage)
            assertEquals(0.10f, attemptB.progress, 0.001f)

            // Virtual time advances well past A's delay window -> B stays untouched at 0.10f.
            testScheduler.advanceTimeBy(2_000L)
            testScheduler.runCurrent()
            assertEquals(0.10f, engine.state.value.transferJobs[phoneKey]!!.progress, 0.001f)

            // Advance B cleanly to AWAITING_INSTALL_CONFIRM, then deliver A's stale confirm, dismiss, advance, and cancel.
            repeat(3) { vm.stepTransferOnce(phoneKey) }
            testScheduler.runCurrent()
            val promptB = vm.uiState.first { it.pendingInstallPrompt?.key == phoneKey }.pendingInstallPrompt!!

            vm.resolveInstallPrompt(stalePromptA, userCancelled = false)
            vm.dismissInstallPrompt(stalePromptA)
            vm.cancelTransfer(phoneKey, expectedAttemptId = attemptA.attemptId, expectedGeneration = attemptA.scenarioGeneration)
            assertNull(engine.advanceTransfer(phoneKey, 0.5f, expectedAttemptId = attemptA.attemptId, expectedGeneration = attemptA.scenarioGeneration))
            testScheduler.runCurrent()

            assertEquals(promptB, vm.uiState.value.pendingInstallPrompt)
            assertEquals(TransferStage.AWAITING_INSTALL_CONFIRM, engine.state.value.transferJobs[phoneKey]?.stage)
            assertEquals(1.0f, engine.state.value.transferJobs[phoneKey]!!.progress, 0.0001f)
            assertEquals(10, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)

            // Complete B cleanly once.
            vm.resolveInstallPrompt(promptB, userCancelled = false)
            testScheduler.runCurrent()
            assertEquals(TransferStage.INSTALLED, engine.state.value.transferJobs[phoneKey]?.stage)
            assertEquals(12, engine.findApp(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)?.installedVersionCode)
            collectJob.cancel()
        } finally {
            Dispatchers.setMain(testDispatcher)
        }
    }

    @Test
    fun `engine and viewmodel atomically validate eligible stage attemptId and scenarioGeneration on retry and cancel`() = runTest {
        val schedulerDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(schedulerDispatcher)
        try {
            val vm = CatalogViewModel(SavedStateHandle(), engine)
            val collectJob = launch { vm.uiState.collect {} }
            val pkg = SyntheticSeedFixtures.PKG_HOME_PANTRY
            val phoneKey = TransferJobKey(SyntheticSeedFixtures.DEVICE_ROWAN_PHONE, pkg)

            // Retry before any job exists -> null
            assertNull(engine.retryTransfer(phoneKey))

            // Start A (DOWNLOADING): retry in DOWNLOADING is ineligible -> rejected atomically
            vm.startTransfer(pkg, autoAdvance = true)
            testScheduler.runCurrent()
            val attemptA = engine.state.value.transferJobs[phoneKey]!!
            assertEquals(TransferStage.DOWNLOADING, attemptA.stage)
            assertNull(engine.retryTransfer(phoneKey, attemptA.attemptId, attemptA.scenarioGeneration))
            vm.retryTransfer(phoneKey, expectedAttemptId = attemptA.attemptId, expectedGeneration = attemptA.scenarioGeneration)
            testScheduler.advanceTimeBy(450L)
            testScheduler.runCurrent()
            assertEquals(attemptA.attemptId, engine.state.value.transferJobs[phoneKey]!!.attemptId)
            assertEquals(0.45f, engine.state.value.transferJobs[phoneKey]!!.progress, 0.001f)

            // Current cancel works cleanly; second cancel on terminal CANCELLED rejects atomically
            vm.cancelTransfer(phoneKey, expectedAttemptId = attemptA.attemptId, expectedGeneration = attemptA.scenarioGeneration)
            testScheduler.runCurrent()
            assertEquals(TransferStage.CANCELLED, engine.state.value.transferJobs[phoneKey]?.stage)
            assertNull(engine.cancelTransfer(phoneKey, attemptA.attemptId, attemptA.scenarioGeneration))

            // Current retry works on CANCELLED -> starts attemptB
            vm.retryTransfer(phoneKey, expectedAttemptId = attemptA.attemptId, expectedGeneration = attemptA.scenarioGeneration, autoAdvance = false)
            testScheduler.runCurrent()
            val attemptB = engine.state.value.transferJobs[phoneKey]!!
            assertTrue(attemptB.attemptId > attemptA.attemptId)
            assertEquals(TransferStage.DOWNLOADING, attemptB.stage)

            // Advance B to AWAITING_INSTALL_CONFIRM -> retry while awaiting prompt rejects; stale attemptA retry/cancel also reject
            repeat(3) { vm.stepTransferOnce(phoneKey) }
            testScheduler.runCurrent()
            assertEquals(TransferStage.AWAITING_INSTALL_CONFIRM, engine.state.value.transferJobs[phoneKey]?.stage)
            assertNotNull(vm.uiState.value.pendingInstallPrompt)

            vm.retryTransfer(phoneKey, expectedAttemptId = attemptB.attemptId, expectedGeneration = attemptB.scenarioGeneration)
            vm.retryTransfer(phoneKey, expectedAttemptId = attemptA.attemptId, expectedGeneration = attemptA.scenarioGeneration)
            vm.cancelTransfer(phoneKey, expectedAttemptId = attemptA.attemptId, expectedGeneration = attemptA.scenarioGeneration)
            testScheduler.runCurrent()

            assertEquals(attemptB.attemptId, engine.state.value.transferJobs[phoneKey]?.attemptId)
            assertEquals(TransferStage.AWAITING_INSTALL_CONFIRM, engine.state.value.transferJobs[phoneKey]?.stage)
            assertEquals(attemptB.attemptId, vm.uiState.value.pendingInstallPrompt?.attemptId)

            // Complete B cleanly once; subsequent retry and cancel in terminal INSTALLED reject cleanly
            vm.resolveInstallPrompt(vm.uiState.value.pendingInstallPrompt!!, userCancelled = false)
            testScheduler.runCurrent()
            assertEquals(TransferStage.INSTALLED, engine.state.value.transferJobs[phoneKey]?.stage)
            assertNull(engine.retryTransfer(phoneKey, attemptB.attemptId, attemptB.scenarioGeneration))
            assertNull(engine.cancelTransfer(phoneKey, attemptB.attemptId, attemptB.scenarioGeneration))
            collectJob.cancel()
        } finally {
            Dispatchers.setMain(testDispatcher)
        }
    }
}
