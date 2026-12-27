package com.notitia.app.domain.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.notitia.app.data.preferences.UserPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

sealed class UpdateInstallState {
    data object Idle : UpdateInstallState()
    data class Downloading(
        val tagName: String,
        val progressPercent: Int?,
        val bytesRead: Long,
        val totalBytes: Long
    ) : UpdateInstallState()

    data class NeedsInstallPermission(
        val tagName: String,
        val apkFilePath: String
    ) : UpdateInstallState()

    data class ReadyToInstall(
        val tagName: String,
        val apkFilePath: String
    ) : UpdateInstallState()

    data class Failed(
        val tagName: String,
        val message: String
    ) : UpdateInstallState()
}

object AppUpdateInstaller {
    private const val UPDATES_DIR = "updates"
    private const val APK_FILE_NAME = "notitia-update.apk"
    private const val PART_FILE_NAME = "notitia-update.apk.part"
    private const val MAX_REDIRECTS = 5
    private const val MIN_VALID_APK_BYTES = 100_000L

    private val ALLOWED_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com"
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeDownloadJob: Job? = null
    private var lastPartFile: File? = null
    private var lastContext: Context? = null

    private val _state = MutableStateFlow<UpdateInstallState>(UpdateInstallState.Idle)
    val state: StateFlow<UpdateInstallState> = _state.asStateFlow()

    fun canRequestPackageInstalls(context: Context): Boolean {
        return runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    }

    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun startDownloadAndInstall(context: Context, info: AppUpdateInfo) {
        val appContext = context.applicationContext
        if (AppUpdateChecker.internetAccessBlocked) {
            _state.value = UpdateInstallState.Failed(
                tagName = info.tagName,
                message = "Internet access is cut off. Turn off Cut Internet Access to download updates."
            )
            return
        }
        val rawUrl = info.apkDownloadUrl?.trim()
        if (rawUrl.isNullOrBlank()) {
            AppUpdateChecker.openUpdateUrl(appContext, info)
            return
        }
        if (!isAllowedDownloadUrl(rawUrl)) {
            _state.value = UpdateInstallState.Failed(
                tagName = info.tagName,
                message = "Refused untrusted update URL."
            )
            return
        }

        // Don't start duplicate download for the same release
        if (activeDownloadJob?.isActive == true) return

        val updatesDir = File(appContext.cacheDir, UPDATES_DIR).apply { mkdirs() }
        val partFile = File(updatesDir, PART_FILE_NAME)
        val apkFile = File(updatesDir, APK_FILE_NAME)
        lastPartFile = partFile
        lastContext = appContext

        _state.value = UpdateInstallState.Downloading(
            tagName = info.tagName,
            progressPercent = 0,
            bytesRead = 0L,
            totalBytes = -1L
        )
        AppUpdateNotifier.notifyDownloadProgress(appContext, info.tagName, 0, 0L, -1L)

        activeDownloadJob = scope.launch {
            // Save the GitHub release description so the post-update "What's New" popup shows it
            runCatching {
                UserPreferences(appContext).setPendingReleaseNotes(
                    versionName = info.versionName.ifBlank { AppUpdateChecker.normalizeVersion(info.tagName) },
                    tagName = info.tagName,
                    body = info.releaseNotes
                )
            }
            try {
                downloadWithRedirects(appContext, rawUrl, partFile, info.tagName)
                if (!isActive || AppUpdateChecker.internetAccessBlocked) {
                    runCatching { partFile.delete() }
                    AppUpdateNotifier.cancelDownloadNotification(appContext)
                    _state.value = if (AppUpdateChecker.internetAccessBlocked) {
                        UpdateInstallState.Failed(info.tagName, "Download stopped because Cut Internet Access was turned on.")
                    } else {
                        UpdateInstallState.Idle
                    }
                    return@launch
                }

                if (partFile.length() < MIN_VALID_APK_BYTES) {
                    runCatching { partFile.delete() }
                    val msg = "Downloaded file was incomplete or invalid."
                    AppUpdateNotifier.notifyDownloadFailed(appContext, info.tagName, msg)
                    _state.value = UpdateInstallState.Failed(info.tagName, msg)
                    return@launch
                }

                if (apkFile.exists()) runCatching { apkFile.delete() }
                if (!partFile.renameTo(apkFile)) {
                    partFile.copyTo(apkFile, overwrite = true)
                    runCatching { partFile.delete() }
                }

                // Sanity-check that the downloaded file is a valid APK for this app package
                val archiveInfo = runCatching {
                    appContext.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
                }.getOrNull()
                if (archiveInfo == null || archiveInfo.packageName != appContext.packageName) {
                    runCatching { apkFile.delete() }
                    val msg = "Downloaded APK failed verification."
                    AppUpdateNotifier.notifyDownloadFailed(appContext, info.tagName, msg)
                    _state.value = UpdateInstallState.Failed(
                        tagName = info.tagName,
                        message = msg
                    )
                    return@launch
                }

                AppUpdateNotifier.notifyDownloadComplete(
                    context = appContext,
                    tagName = info.tagName,
                    apkFile = apkFile,
                    hasInstallPermission = canRequestPackageInstalls(appContext)
                )
                launchInstallOrRequestPermission(appContext, info.tagName, apkFile)
            } catch (e: CancellationException) {
                runCatching { partFile.delete() }
                AppUpdateNotifier.cancelDownloadNotification(appContext)
                if (_state.value is UpdateInstallState.Downloading) {
                    _state.value = UpdateInstallState.Idle
                }
            } catch (e: Exception) {
                runCatching { partFile.delete() }
                val msg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Update download failed."
                AppUpdateNotifier.notifyDownloadFailed(appContext, info.tagName, msg)
                _state.value = UpdateInstallState.Failed(
                    tagName = info.tagName,
                    message = msg
                )
            } finally {
                activeDownloadJob = null
            }
        }
    }

    fun installExistingApk(context: Context) {
        val current = _state.value
        val (tag, path) = when (current) {
            is UpdateInstallState.ReadyToInstall -> current.tagName to current.apkFilePath
            is UpdateInstallState.NeedsInstallPermission -> current.tagName to current.apkFilePath
            else -> return
        }
        val apkFile = File(path)
        if (!apkFile.exists()) {
            _state.value = UpdateInstallState.Failed(tag, "Downloaded APK is no longer available. Please download again.")
            return
        }
        launchInstallOrRequestPermission(context.applicationContext, tag, apkFile)
    }

    fun resumePendingInstallIfAllowed(context: Context) {
        val current = _state.value
        if (current is UpdateInstallState.NeedsInstallPermission && canRequestPackageInstalls(context)) {
            val apkFile = File(current.apkFilePath)
            if (apkFile.exists()) {
                launchInstallOrRequestPermission(context.applicationContext, current.tagName, apkFile)
            } else {
                _state.value = UpdateInstallState.Idle
            }
        }
    }

    fun cancelDownload() {
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        lastPartFile?.let { runCatching { it.delete() } }
        lastPartFile = null
        lastContext?.let { AppUpdateNotifier.cancelDownloadNotification(it) }
        if (_state.value is UpdateInstallState.Downloading) {
            _state.value = UpdateInstallState.Idle
        }
    }

    fun resetState() {
        if (_state.value !is UpdateInstallState.Downloading) {
            _state.value = UpdateInstallState.Idle
        }
    }

    fun cleanupCachedApks(context: Context) {
        if (activeDownloadJob?.isActive == true) return
        val dir = File(context.cacheDir, UPDATES_DIR)
        if (!dir.exists()) return
        runCatching {
            dir.listFiles()?.forEach { file ->
                if (file.isFile) file.delete()
            }
        }
    }

    private suspend fun downloadWithRedirects(appContext: Context, initialUrl: String, destFile: File, tagName: String) {
        var currentUrl = initialUrl
        var redirects = 0

        while (redirects <= MAX_REDIRECTS) {
            if (AppUpdateChecker.internetAccessBlocked) {
                throw CancellationException("Cut Internet Access enabled")
            }
            if (!isAllowedDownloadUrl(currentUrl)) {
                throw IllegalStateException("Redirected to an untrusted host.")
            }

            var conn: HttpURLConnection? = null
            try {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    setRequestProperty("Accept", "application/octet-stream")
                    setRequestProperty("User-Agent", "Notitia-Android-Updater")
                }

                val code = conn.responseCode
                if (code in listOf(
                        HttpURLConnection.HTTP_MOVED_PERM,
                        HttpURLConnection.HTTP_MOVED_TEMP,
                        HttpURLConnection.HTTP_SEE_OTHER,
                        307,
                        308
                    )
                ) {
                    val location = conn.getHeaderField("Location")?.trim()
                        ?: throw IllegalStateException("Missing redirect location.")
                    currentUrl = if (location.startsWith("http", ignoreCase = true)) {
                        location
                    } else {
                        URL(URL(currentUrl), location).toString()
                    }
                    redirects++
                    continue
                }

                if (code != HttpURLConnection.HTTP_OK) {
                    throw IllegalStateException("Download failed (HTTP $code).")
                }

                val totalBytes = conn.contentLengthLong
                var bytesRead = 0L
                var lastEmitTime = 0L
                var lastNotifTime = 0L
                val buffer = ByteArray(16 * 1024)

                conn.inputStream.use { input ->
                    destFile.outputStream().use { output ->
                        while (true) {
                            if (AppUpdateChecker.internetAccessBlocked || activeDownloadJob?.isActive == false) {
                                throw CancellationException("Download cancelled")
                            }
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            bytesRead += read

                            val now = System.currentTimeMillis()
                            val isFinished = totalBytes > 0L && bytesRead >= totalBytes
                            if (now - lastEmitTime >= 80L || isFinished) {
                                lastEmitTime = now
                                val pct = if (totalBytes > 0L) {
                                    ((bytesRead * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                } else {
                                    null
                                }
                                _state.value = UpdateInstallState.Downloading(
                                    tagName = tagName,
                                    progressPercent = pct,
                                    bytesRead = bytesRead,
                                    totalBytes = totalBytes
                                )
                                if (now - lastNotifTime >= 400L || isFinished) {
                                    lastNotifTime = now
                                    AppUpdateNotifier.notifyDownloadProgress(
                                        context = appContext,
                                        tagName = tagName,
                                        progressPercent = pct,
                                        bytesRead = bytesRead,
                                        totalBytes = totalBytes
                                    )
                                }
                            }
                        }
                    }
                }
                return
            } finally {
                conn?.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects while downloading update.")
    }

    private fun launchInstallOrRequestPermission(context: Context, tagName: String, apkFile: File) {
        if (!canRequestPackageInstalls(context)) {
            _state.value = UpdateInstallState.NeedsInstallPermission(tagName, apkFile.absolutePath)
            openInstallPermissionSettings(context)
            return
        }

        _state.value = UpdateInstallState.ReadyToInstall(tagName, apkFile.absolutePath)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching { context.startActivity(installIntent) }.isSuccess
        if (!launched) {
            _state.value = UpdateInstallState.Failed(
                tagName = tagName,
                message = "Could not open Android's installer. Tap Install Update to retry."
            )
        }
    }

    internal fun isAllowedDownloadUrl(rawUrl: String): Boolean {
        return runCatching {
            val url = URL(rawUrl)
            val host = url.host.lowercase()
            url.protocol.equals("https", ignoreCase = true) &&
                (host in ALLOWED_HOSTS || host.endsWith(".githubusercontent.com"))
        }.getOrDefault(false)
    }

    fun formatBytesMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.1f MB", mb)
    }
}
