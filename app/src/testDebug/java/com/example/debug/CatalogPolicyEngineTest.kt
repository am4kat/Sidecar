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
}
