package com.wynsmart.looklab.update

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.wynsmart.looklab.BuildConfig
import com.wynsmart.looklab.InstallResultReceiver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

enum class UpdatePhase {
    Idle,
    Checking,
    UpToDate,
    Available,
    Downloading,
    ReadyToInstall,
    Installing,
    Failed,
}

data class UpdateState(
    val phase: UpdatePhase = UpdatePhase.Idle,
    val status: String = "尚未检查更新",
    val currentVersion: String = BuildConfig.VERSION_NAME,
    val availableVersion: String? = null,
    val progress: Int? = null,
)

private data class ReleaseInfo(
    val version: String,
    val apkName: String?,
    val apkUrl: String?,
    val shaUrl: String?,
)

/**
 * Self-hosted updater backed by the latest GitHub Release.
 *
 * Android always shows an install confirmation for an app updating itself, so
 * "automatic" here means: check on launch, download, verify SHA-256, then hand
 * the APK to the system package installer.
 */
class UpdateManager(context: Context) {

    companion object {
        const val REPO_SLUG = "wynsmart/LookLab"
        const val RELEASES_URL = "https://github.com/$REPO_SLUG/releases/latest"

        private const val API_LATEST = "https://api.github.com/repos/$REPO_SLUG/releases/latest"
        private const val USER_AGENT = "LookLab-Android"
        private const val UPDATE_DIR = "updates"
    }

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val busy = AtomicBoolean(false)

    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var autoChecked = false
    private var latestRelease: ReleaseInfo? = null
    private var pendingApk: File? = null

    /**
     * Queries GitHub for the newest release. With [auto] the call is a one-shot
     * startup check; manual checks can always be repeated.
     */
    fun checkForUpdate(auto: Boolean = false) {
        if (auto) {
            if (autoChecked) return
            autoChecked = true
        }
        if (!busy.compareAndSet(false, true)) return

        val phase = _state.value.phase
        if (phase == UpdatePhase.ReadyToInstall || phase == UpdatePhase.Installing) {
            busy.set(false)
            return
        }

        latestRelease = null
        pendingApk = null

        scope.launch {
            _state.value = UpdateState(
                phase = UpdatePhase.Checking,
                status = "正在检查更新…",
            )
            try {
                val release = fetchLatestRelease()
                if (release == null) {
                    _state.value = UpdateState(
                        phase = UpdatePhase.Failed,
                        status = "还没有发布任何版本",
                    )
                    return@launch
                }

                if (VersionUtils.compare(release.version, BuildConfig.VERSION_NAME) <= 0) {
                    _state.value = UpdateState(
                        phase = UpdatePhase.UpToDate,
                        status = "已是最新版本 v${BuildConfig.VERSION_NAME}",
                    )
                    return@launch
                }

                if (release.apkUrl == null || release.apkName == null) {
                    _state.value = UpdateState(
                        phase = UpdatePhase.Failed,
                        status = "v${release.version} 的 Release 缺少 APK",
                    )
                    return@launch
                }
                if (release.shaUrl == null) {
                    _state.value = UpdateState(
                        phase = UpdatePhase.Failed,
                        status = "v${release.version} 的 Release 缺少 SHA-256 校验文件",
                    )
                    return@launch
                }

                latestRelease = release
                _state.value = UpdateState(
                    phase = UpdatePhase.Available,
                    status = "发现新版本 v${release.version}",
                    availableVersion = release.version,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = UpdateState(
                    phase = UpdatePhase.Failed,
                    status = "检查更新失败：${e.message ?: e.javaClass.simpleName}",
                )
            } finally {
                busy.set(false)
            }
        }
    }

    /** Downloads the APK of the release discovered by [checkForUpdate]. */
    fun downloadUpdate() {
        val release = latestRelease ?: return
        val phase = _state.value.phase
        if (phase != UpdatePhase.Available && phase != UpdatePhase.Failed) return
        if (release.apkUrl == null || release.shaUrl == null || release.apkName == null) return
        if (!busy.compareAndSet(false, true)) return

        pendingApk = null
        scope.launch {
            _state.value = UpdateState(
                phase = UpdatePhase.Downloading,
                status = "正在下载 v${release.version}…",
                availableVersion = release.version,
                progress = null,
            )
            try {
                val apk = downloadAndVerify(release) { percent ->
                    _state.value = UpdateState(
                        phase = UpdatePhase.Downloading,
                        status = "正在下载 v${release.version}…",
                        availableVersion = release.version,
                        progress = percent,
                    )
                }
                pendingApk = apk
                _state.value = UpdateState(
                    phase = UpdatePhase.ReadyToInstall,
                    status = "下载完成，已通过 SHA-256 校验",
                    availableVersion = release.version,
                    progress = 100,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = UpdateState(
                    phase = UpdatePhase.Failed,
                    status = "下载更新失败：${e.message ?: e.javaClass.simpleName}",
                    availableVersion = release.version,
                )
            } finally {
                busy.set(false)
            }
        }
    }

    /**
     * Hands the verified APK to Android's package installer. The user has to
     * accept the system prompt; no app can install an update silently here.
     */
    fun install(activity: Activity) {
        val apk = pendingApk
        if (apk == null || !apk.exists()) {
            _state.value = UpdateState(
                phase = UpdatePhase.Failed,
                status = "安装包不存在，请重新检查更新",
            )
            return
        }

        if (!activity.packageManager.canRequestPackageInstalls()) {
            _state.value = UpdateState(
                phase = UpdatePhase.ReadyToInstall,
                status = "请允许 LookLab 安装未知应用，然后返回重试",
                availableVersion = latestRelease?.version,
                progress = 100,
            )
            try {
                activity.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${activity.packageName}"),
                    ),
                )
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    status = "无法打开安装权限设置：${e.message ?: e.javaClass.simpleName}",
                )
            }
            return
        }

        if (!busy.compareAndSet(false, true)) return

        val version = latestRelease?.version
        _state.value = UpdateState(
            phase = UpdatePhase.Installing,
            status = "正在准备安装…",
            availableVersion = version,
            progress = 100,
        )

        scope.launch {
            try {
                val packageManager = appContext.packageManager
                val installer = packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL,
                ).apply {
                    setAppPackageName(appContext.packageName)
                    setSize(apk.length())
                }
                val sessionId = installer.createSession(params)
                installer.openSession(sessionId).use { session ->
                    session.openWrite("base.apk", 0, apk.length()).use { output ->
                        apk.inputStream().use { input -> input.copyTo(output) }
                        session.fsync(output)
                    }
                    val receiverIntent = Intent(appContext, InstallResultReceiver::class.java)
                    val mutableFlag =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            PendingIntent.FLAG_MUTABLE
                        } else {
                            0
                        }
                    val pendingIntent = PendingIntent.getBroadcast(
                        appContext,
                        sessionId,
                        receiverIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag,
                    )
                    session.commit(pendingIntent.intentSender)
                }
                _state.value = UpdateState(
                    phase = UpdatePhase.Installing,
                    status = "已提交安装，请在系统弹窗中确认",
                    availableVersion = version,
                    progress = 100,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = UpdateState(
                    phase = UpdatePhase.ReadyToInstall,
                    status = "启动安装失败：${e.message ?: e.javaClass.simpleName}",
                    availableVersion = version,
                    progress = 100,
                )
            } finally {
                busy.set(false)
            }
        }
    }

    /** Called by [InstallResultReceiver] after the system installer reports back. */
    fun onInstallResult(message: String, success: Boolean) {
        _state.value = if (success) {
            UpdateState(
                phase = UpdatePhase.UpToDate,
                status = message,
            )
        } else {
            UpdateState(
                phase = UpdatePhase.ReadyToInstall,
                status = message,
                availableVersion = latestRelease?.version,
                progress = 100,
            )
        }
    }

    private fun fetchLatestRelease(): ReleaseInfo? {
        val connection = (URL(API_LATEST).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (code !in 200..299) {
                val detail = connection.errorStream?.bufferedReader()?.use { it.readText() }
                    ?.take(240)
                    ?.let { "：$it" }
                    .orEmpty()
                throw IOException("GitHub API HTTP $code$detail")
            }

            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val version = json.getString("tag_name").trim().removePrefix("v")
            val assets = json.optJSONArray("assets")
            val urls = LinkedHashMap<String, String>()
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    urls[asset.getString("name")] = asset.getString("browser_download_url")
                }
            }
            val apkName = urls.keys.firstOrNull {
                it.endsWith(".apk", ignoreCase = true)
            }
            return ReleaseInfo(
                version = version,
                apkName = apkName,
                apkUrl = apkName?.let { urls[it] },
                shaUrl = apkName?.let { urls["$it.sha256"] },
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadAndVerify(release: ReleaseInfo, onProgress: (Int) -> Unit): File {
        val shaUrl = release.shaUrl ?: throw IOException("Release 缺少 SHA-256 校验文件")
        val apkName = release.apkName ?: throw IOException("Release 缺少 APK")
        val apkUrl = release.apkUrl ?: throw IOException("Release 缺少 APK 下载地址")

        val shaText = downloadText(shaUrl)
        val expected = Regex("[0-9a-fA-F]{64}").find(shaText)?.value?.lowercase()
            ?: throw IOException("SHA-256 文件格式不正确")

        val directory = File(appContext.filesDir, UPDATE_DIR).apply { mkdirs() }
        directory.listFiles()?.forEach { it.delete() }
        val apk = File(directory, apkName)

        try {
            downloadFile(apkUrl, apk, onProgress)
        } catch (e: Exception) {
            apk.delete()
            throw e
        }

        val actual = sha256(apk)
        if (actual != expected) {
            apk.delete()
            throw IOException("APK SHA-256 校验失败")
        }
        return apk
    }

    private fun downloadText(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("下载 SHA-256 失败 HTTP $code")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadFile(url: String, destination: File, onProgress: (Int) -> Unit) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("下载 APK 失败 HTTP $code")
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var lastPercent = -1
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        if (total > 0) {
                            val percent = ((downloaded * 100) / total).toInt()
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent.coerceIn(0, 100))
                            }
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

internal object VersionUtils {
    fun compare(left: String, right: String): Int {
        val a = numericParts(left)
        val b = numericParts(right)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    private fun numericParts(version: String): List<Int> =
        version.trim()
            .removePrefix("v")
            .split('.', '-', '+')
            .mapNotNull { it.toIntOrNull() }
}
