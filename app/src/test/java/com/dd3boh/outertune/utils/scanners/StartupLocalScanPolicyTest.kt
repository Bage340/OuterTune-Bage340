package com.dd3boh.outertune.utils.scanners

import org.junit.Assert.assertEquals
import org.junit.Test

class StartupLocalScanPolicyTest {
    @Test
    fun defaultTagLibWithoutAnIncludedFolderSkipsTheScannerAndPermissionProbe() {
        for (paths in listOf("", " \n\t ")) {
            assertEquals(
                StartupLocalScanDecision.NO_TAGLIB_ROOTS,
                startupLocalScanDecision(
                    localLibraryEnabled = true, usesMediaStore = false, configuredScanPaths = paths,
                    scannerIdle = { error("Unconfigured automatic TagLib does not inspect the scanner") },
                    hasMediaPermission = { error("Unconfigured automatic TagLib does not request access") },
                ),
            )
        }
    }

    @Test
    fun disabledLocalLibrarySkipsEvenACorrectlyConfiguredScanner() {
        assertEquals(
            StartupLocalScanDecision.DISABLED,
            startupLocalScanDecision(
                localLibraryEnabled = false, usesMediaStore = false, configuredScanPaths = ROOT,
                scannerIdle = { error("Disabled auto scan does not inspect the scanner") },
                hasMediaPermission = { error("Disabled auto scan does not request access") },
            ),
        )
    }

    @Test
    fun occupiedConfiguredScannerDoesNotPromptForPermission() {
        assertEquals(
            StartupLocalScanDecision.BUSY,
            startupLocalScanDecision(
                localLibraryEnabled = true, usesMediaStore = false, configuredScanPaths = ROOT,
                scannerIdle = { false },
                hasMediaPermission = { error("Busy scanner does not request media permission") },
            ),
        )
    }

    @Test
    fun realTagLibSelectionStillRequestsRequiredAndroidPermission() {
        assertEquals(StartupLocalScanDecision.NEEDS_PERMISSION, decide(paths = ROOT, permitted = false))
    }

    @Test
    fun realTagLibSelectionIsEligibleForTheExistingScanner() {
        assertEquals(StartupLocalScanDecision.READY, decide(paths = ROOT))
    }

    @Test
    fun mediaStoreIntentionallyAllowsAnUnrestrictedScan() {
        assertEquals(StartupLocalScanDecision.READY, decide(mediaStore = true, paths = ""))
    }

    @Test
    fun mediaStoreWithoutAnOptionalRootStillNeedsAndroidPermission() {
        assertEquals(StartupLocalScanDecision.NEEDS_PERMISSION, decide(mediaStore = true, paths = "", permitted = false))
    }

    @Test
    fun configuredButUnavailableTreeReachesExistingProviderValidationRatherThanBeingIgnored() {
        assertEquals(StartupLocalScanDecision.READY, decide(paths = "content://owned.fixture/tree/missing"))
    }

    private fun decide(
        mediaStore: Boolean = false,
        paths: String,
        permitted: Boolean = true,
    ) = startupLocalScanDecision(
        localLibraryEnabled = true, usesMediaStore = mediaStore, configuredScanPaths = paths,
        scannerIdle = { true }, hasMediaPermission = { permitted },
    )

    private companion object {
        const val ROOT = "content://owned.fixture/tree/selected"
    }
}
