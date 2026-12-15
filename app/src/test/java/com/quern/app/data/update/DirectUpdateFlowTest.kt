package com.quern.app.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectUpdateFlowTest {

    private val sampleRelease = AvailableUpdate(
        version = "1.16.0",
        tagName = "v1.16.0",
        publishedAtIso = "2026-12-15T00:00:00Z",
        publishedDateText = "2026-12-15",
        releaseNotes = "## What's new\n- Faster updates",
        assetName = "Quern-v1.16.0-release.apk",
        downloadUrl = "https://github.com/ShadowStudioApps/Quern/releases/download/v1.16.0/Quern-v1.16.0-release.apk",
        assetSizeBytes = 12_000_000L,
        isPrerelease = false
    )

    private class Harness(
        var canInstall: Boolean = true,
        var resumed: Boolean = true,
        var cachedApkPath: String? = null,
        var settingsAvailable: Boolean = true,
        var installerLaunchSucceeds: Boolean = true,
        var nowMs: Long = 1_000_000L,
        var installedVersion: String = "1.15.0",
        var pending: PendingUpdateRecord? = null
    ) {
        var downloadStarts = 0
        var downloadCancels = 0
        var permissionSettingsOpens = 0
        val launchedApkPaths = mutableListOf<String>()
        val states = mutableListOf<UpdateDownloadState>()

        fun createController(): DirectUpdateController = DirectUpdateController(
            canRequestPackageInstalls = { canInstall },
            isActivityResumed = { resumed },
            isApkAlreadyDownloaded = { cachedApkPath },
            startDownload = { downloadStarts++ },
            cancelDownload = { downloadCancels++ },
            openPermissionSettings = {
                permissionSettingsOpens++
                settingsAvailable
            },
            launchInstaller = { path ->
                launchedApkPaths += path
                installerLaunchSucceeds
            },
            loadPending = { pending },
            savePending = { pending = it },
            currentVersionName = { installedVersion },
            clockMs = { nowMs },
            onStateChanged = { states += it }
        )
    }

    @Test
    fun updateStartsOnlyOneDownloadOnRepeatedPresses() {
        val h = Harness()
        val ctrl = h.createController()

        ctrl.onUpdatePressed(sampleRelease)
        ctrl.onUpdatePressed(sampleRelease)

        assertEquals(1, h.downloadStarts)
        assertTrue(ctrl.currentState is UpdateDownloadState.Downloading)
    }

    @Test
    fun missingPermissionThenGrantedContinuesAutomatically() {
        val h = Harness(canInstall = false)
        val ctrl = h.createController()

        ctrl.onUpdatePressed(sampleRelease)
        assertEquals(UpdateDownloadState.PermissionRequired(settingsUnavailable = false), ctrl.currentState)
        assertEquals(0, h.downloadStarts)

        ctrl.onAllowPermissionPressed(sampleRelease)
        assertEquals(1, h.permissionSettingsOpens)

        // User grants permission and returns to Quern
        h.canInstall = true
        ctrl.onActivityResumed(sampleRelease)

        assertEquals(1, h.downloadStarts)
        assertTrue(ctrl.currentState is UpdateDownloadState.Downloading)

        ctrl.onDownloadFinished("/cache/updates/Quern-v1.16.0-release.apk")
        assertEquals(listOf("/cache/updates/Quern-v1.16.0-release.apk"), h.launchedApkPaths)
        assertEquals(
            UpdateDownloadState.ReadyToInstall("/cache/updates/Quern-v1.16.0-release.apk"),
            ctrl.currentState
        )
        assertNull(h.pending)
    }

    @Test
    fun permissionRefusedReturnsToDialogAndMissingSettingsScreenShowsHelp() {
        val h = Harness(canInstall = false, settingsAvailable = true)
        val ctrl = h.createController()

        ctrl.onUpdatePressed(sampleRelease)
        ctrl.onAllowPermissionPressed(sampleRelease)

        // User returns without granting permission
        ctrl.onActivityResumed(sampleRelease)
        assertEquals(UpdateDownloadState.PermissionRequired(settingsUnavailable = false), ctrl.currentState)
        assertEquals(0, h.downloadStarts)

        // Device has no settings screen -> shows fallback help
        h.settingsAvailable = false
        ctrl.onAllowPermissionPressed(sampleRelease)
        assertEquals(UpdateDownloadState.PermissionRequired(settingsUnavailable = true), ctrl.currentState)
    }

    @Test
    fun resumesPendingUpdateAfterProcessDeath() {
        val h = Harness(canInstall = false, nowMs = 10_000L)
        val firstProcess = h.createController()
        firstProcess.onUpdatePressed(sampleRelease)
        firstProcess.onAllowPermissionPressed(sampleRelease)
        assertEquals(sampleRelease.version, h.pending?.version)

        // Process dies while user toggles permission; new process starts 2 minutes later with permission granted
        h.nowMs = 10_000L + 2 * 60_000L
        h.canInstall = true
        val restartedProcess = h.createController()
        restartedProcess.onActivityResumed(sampleRelease)

        assertEquals(1, h.downloadStarts)
        assertTrue(restartedProcess.currentState is UpdateDownloadState.Downloading)
    }

    @Test
    fun expiredOrInstalledPendingUpdateIsDropped() {
        val h = Harness(
            canInstall = true,
            nowMs = 1_000L + DirectUpdateController.PENDING_UPDATE_TTL_MS + 1L,
            pending = PendingUpdateRecord(
                version = sampleRelease.version,
                assetName = sampleRelease.assetName,
                startedAtMs = 1_000L
            )
        )
        val ctrl = h.createController()
        ctrl.onActivityResumed(sampleRelease)

        assertEquals(0, h.downloadStarts)
        assertNull(h.pending)
        assertEquals(UpdateDownloadState.Idle, ctrl.currentState)

        // Already installed version is also invalid
        assertFalse(
            DirectUpdateController.isPendingValid(
                PendingUpdateRecord("1.16.0", sampleRelease.assetName, 1_000L),
                currentInstalledVersion = "1.16.0",
                nowMs = 2_000L
            )
        )
    }

    @Test
    fun cancelStopsDownloadClearsPendingAndReturnsIdle() {
        val h = Harness()
        val ctrl = h.createController()

        ctrl.onUpdatePressed(sampleRelease)
        ctrl.onCancelOrDismiss()

        assertEquals(1, h.downloadCancels)
        assertNull(h.pending)
        assertEquals(UpdateDownloadState.Idle, ctrl.currentState)
    }

    @Test
    fun failureThenRetryStartsNewDownload() {
        val h = Harness()
        val ctrl = h.createController()

        ctrl.onUpdatePressed(sampleRelease)
        ctrl.onDownloadFailed()
        assertEquals(UpdateDownloadState.Error(UpdateErrorKind.DOWNLOAD_FAILED), ctrl.currentState)

        ctrl.onRetryPressed(sampleRelease)
        assertEquals(2, h.downloadStarts)
        assertTrue(ctrl.currentState is UpdateDownloadState.Downloading)
    }

    @Test
    fun downloadFinishingInBackgroundWaitsForActivityResume() {
        val h = Harness(resumed = true)
        val ctrl = h.createController()

        ctrl.onUpdatePressed(sampleRelease)
        // App goes to background while downloading
        h.resumed = false
        ctrl.onDownloadFinished("/cache/updates/Quern-v1.16.0-release.apk")

        assertTrue(h.launchedApkPaths.isEmpty())
        assertEquals(
            UpdateDownloadState.AwaitingForegroundToInstall("/cache/updates/Quern-v1.16.0-release.apk"),
            ctrl.currentState
        )

        // User returns to Quern -> installer launches from resumed Activity
        h.resumed = true
        ctrl.onActivityResumed(sampleRelease)

        assertEquals(listOf("/cache/updates/Quern-v1.16.0-release.apk"), h.launchedApkPaths)
        assertEquals(
            UpdateDownloadState.ReadyToInstall("/cache/updates/Quern-v1.16.0-release.apk"),
            ctrl.currentState
        )
    }

    @Test
    fun alreadyDownloadedApkOpensInstallerWithoutRedownloading() {
        val h = Harness(cachedApkPath = "/cache/updates/Quern-v1.16.0-release.apk")
        val ctrl = h.createController()

        ctrl.onUpdatePressed(sampleRelease)

        assertEquals(0, h.downloadStarts)
        assertEquals(listOf("/cache/updates/Quern-v1.16.0-release.apk"), h.launchedApkPaths)
        assertEquals(
            UpdateDownloadState.ReadyToInstall("/cache/updates/Quern-v1.16.0-release.apk"),
            ctrl.currentState
        )
    }
}
