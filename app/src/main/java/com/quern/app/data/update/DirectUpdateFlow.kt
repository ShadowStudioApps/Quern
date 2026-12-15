package com.quern.app.data.update

import kotlinx.serialization.Serializable

@Serializable
data class PendingUpdateRecord(
    val version: String,
    val assetName: String,
    val startedAtMs: Long
)

/**
 * Pure, JVM-testable controller for the shared direct-update flow (used by both Home and
 * Settings > About). Owns permission checks, pending-update persistence across process death,
 * foreground-only installer launching, cancel, retry, and cached-APK reuse.
 */
class DirectUpdateController(
    private val canRequestPackageInstalls: () -> Boolean,
    private val isActivityResumed: () -> Boolean,
    private val isApkAlreadyDownloaded: (AvailableUpdate) -> String?,
    private val startDownload: (AvailableUpdate) -> Unit,
    private val cancelDownload: () -> Unit,
    private val openPermissionSettings: () -> Boolean,
    private val launchInstaller: (String) -> Boolean,
    private val loadPending: () -> PendingUpdateRecord?,
    private val savePending: (PendingUpdateRecord?) -> Unit,
    private val currentVersionName: () -> String,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val onStateChanged: (UpdateDownloadState) -> Unit
) {
    var currentState: UpdateDownloadState = UpdateDownloadState.Idle
        private set

    private fun setState(next: UpdateDownloadState) {
        currentState = next
        onStateChanged(next)
    }

    /**
     * Entry point when the user presses Update (Home banner, What's new dialog, or Settings > About).
     * Never starts a second download if one is already running.
     */
    fun onUpdatePressed(available: AvailableUpdate?) {
        if (available == null) return
        if (currentState is UpdateDownloadState.Downloading) return

        savePending(
            PendingUpdateRecord(
                version = available.version,
                assetName = available.assetName,
                startedAtMs = clockMs()
            )
        )

        if (!canRequestPackageInstalls()) {
            setState(UpdateDownloadState.PermissionRequired(settingsUnavailable = false))
            return
        }

        proceedWithDownloadOrInstall(available)
    }

    /**
     * Called when the user clicks Allow in the permission dialog.
     * Persists pending update first in case Android kills the process on permission toggle.
     */
    fun onAllowPermissionPressed(available: AvailableUpdate?) {
        if (available == null) return
        savePending(
            PendingUpdateRecord(
                version = available.version,
                assetName = available.assetName,
                startedAtMs = clockMs()
            )
        )
        val opened = openPermissionSettings()
        if (!opened) {
            setState(UpdateDownloadState.PermissionRequired(settingsUnavailable = true))
        }
    }

    /**
     * Called whenever the host Activity resumes.
     * - Opens a deferred installer if a download finished in the background.
     * - Continues automatically if the user just granted install permission.
     * - Resumes a persisted pending update after process death (unless expired or already installed).
     */
    fun onActivityResumed(available: AvailableUpdate?) {
        when (val st = currentState) {
            is UpdateDownloadState.AwaitingForegroundToInstall -> {
                tryLaunchInstaller(st.apkPath)
                return
            }
            is UpdateDownloadState.PermissionRequired -> {
                if (available == null) {
                    setState(UpdateDownloadState.Idle)
                    return
                }
                if (canRequestPackageInstalls()) {
                    proceedWithDownloadOrInstall(available)
                }
                // Permission still missing -> remain on the dialog.
                return
            }
            else -> Unit
        }

        val pending = loadPending() ?: return
        if (!isPendingValid(pending, currentVersionName(), clockMs())) {
            savePending(null)
            return
        }
        if (available == null || available.version != pending.version) return
        if (currentState !is UpdateDownloadState.Idle) return

        if (canRequestPackageInstalls()) {
            proceedWithDownloadOrInstall(available)
        } else {
            setState(UpdateDownloadState.PermissionRequired(settingsUnavailable = false))
        }
    }

    fun onDownloadProgress(downloadedBytes: Long, totalBytes: Long) {
        if (currentState !is UpdateDownloadState.Downloading) return
        setState(UpdateDownloadState.Downloading(downloadedBytes, totalBytes))
    }

    fun onDownloadFinished(apkPath: String) {
        if (currentState !is UpdateDownloadState.Downloading) return
        if (isActivityResumed()) {
            tryLaunchInstaller(apkPath)
        } else {
            setState(UpdateDownloadState.AwaitingForegroundToInstall(apkPath))
        }
    }

    fun onDownloadFailed() {
        if (currentState !is UpdateDownloadState.Downloading) return
        setState(UpdateDownloadState.Error(UpdateErrorKind.DOWNLOAD_FAILED))
    }

    fun onRetryPressed(available: AvailableUpdate?) {
        onUpdatePressed(available)
    }

    fun onCancelOrDismiss() {
        if (currentState is UpdateDownloadState.Downloading) {
            cancelDownload()
        }
        savePending(null)
        setState(UpdateDownloadState.Idle)
    }

    fun resetToIdle() {
        setState(UpdateDownloadState.Idle)
    }

    private fun proceedWithDownloadOrInstall(available: AvailableUpdate) {
        val existingPath = isApkAlreadyDownloaded(available)
        if (existingPath != null) {
            if (isActivityResumed()) {
                tryLaunchInstaller(existingPath)
            } else {
                setState(UpdateDownloadState.AwaitingForegroundToInstall(existingPath))
            }
            return
        }
        setState(UpdateDownloadState.Downloading(0L, available.assetSizeBytes))
        startDownload(available)
    }

    private fun tryLaunchInstaller(apkPath: String) {
        if (!canRequestPackageInstalls()) {
            setState(UpdateDownloadState.PermissionRequired(settingsUnavailable = false))
            return
        }
        val launched = launchInstaller(apkPath)
        if (launched) {
            savePending(null)
            setState(UpdateDownloadState.ReadyToInstall(apkPath))
        } else {
            setState(UpdateDownloadState.Error(UpdateErrorKind.INSTALLER_UNAVAILABLE))
        }
    }

    companion object {
        const val PENDING_UPDATE_TTL_MS = 15L * 60L * 1000L

        fun isPendingValid(
            record: PendingUpdateRecord?,
            currentInstalledVersion: String,
            nowMs: Long
        ): Boolean {
            if (record == null) return false
            if (!AppUpdateManager.isNewerVersion(record.version, currentInstalledVersion)) return false
            val elapsed = nowMs - record.startedAtMs
            return elapsed in 0L..PENDING_UPDATE_TTL_MS
        }
    }
}
