package com.wynsmart.looklab.workbench

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wynsmart.looklab.color.WhiteBalanceAdjustment
import com.wynsmart.looklab.color.WhiteBalanceMode
import com.wynsmart.looklab.color.WhiteBalancePolicy
import com.wynsmart.looklab.export.ExportCancelledException
import com.wynsmart.looklab.export.ExportMode
import com.wynsmart.looklab.export.EncoderSelector
import com.wynsmart.looklab.export.PreviewGenerator
import com.wynsmart.looklab.export.VideoExportEngine
import com.wynsmart.looklab.lut.Lut3D
import com.wynsmart.looklab.lut.LutMeta
import com.wynsmart.looklab.lut.LutRepository
import com.wynsmart.looklab.media.VideoInfo
import com.wynsmart.looklab.media.LogType
import com.wynsmart.looklab.media.VideoProbe
import com.wynsmart.looklab.settings.OutputDirectory
import com.wynsmart.looklab.settings.OutputDirectorySettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

enum class JobStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

data class RejectedVideo(val name: String, val reason: String)

data class ExportJob(
    val id: String,
    val video: VideoInfo,
    val mode: ExportMode,
    val lutFileName: String?,
    val lutName: String?,
    val whiteBalance: WhiteBalanceAdjustment = WhiteBalanceAdjustment(),
    val outputDirectory: OutputDirectory = OutputDirectory(),
    val status: JobStatus = JobStatus.PENDING,
    val progress: Float = 0f,
    val message: String? = null,
    val outputName: String? = null,
    val outputUri: Uri? = null,
    val codecLabel: String? = null,
    val bitDepth: Int? = null,
    val targetBitrate: Long? = null,
    val actualBitrate: Long? = null,
    val bitrateModeLabel: String? = null,
    val audioPreserved: Boolean? = null,
    val sourceMetadataPreserved: Boolean? = null,
)

data class PreviewState(
    val video: VideoInfo,
    val mode: ExportMode,
    val timeUs: Long,
    val durationUs: Long,
    val bitmap: Bitmap? = null,
    val loading: Boolean = true,
    val note: String = "",
) {
    val videoName: String get() = video.displayName
}

data class WorkbenchUiState(
    val luts: List<LutMeta> = emptyList(),
    val selectedLutFileName: String? = null,
    val videos: List<VideoInfo> = emptyList(),
    val rejected: List<RejectedVideo> = emptyList(),
    val mode: ExportMode = ExportMode.SDR,
    val whiteBalance: WhiteBalanceAdjustment = WhiteBalanceAdjustment(),
    val hdrSupported: Boolean = true,
    val outputDirectory: OutputDirectory = OutputDirectory(),
    val isImportingVideos: Boolean = false,
    val isImportingLut: Boolean = false,
    val isExporting: Boolean = false,
    val jobs: List<ExportJob> = emptyList(),
    val tasksVisible: Boolean = false,
    val exportConfirmVisible: Boolean = false,
    val preview: PreviewState? = null,
    val message: String? = null,
) {
    val selectedLut: LutMeta?
        get() = luts.firstOrNull { it.fileName == selectedLutFileName }

    /** Log type of the current batch; empty when no supported video has been added. */
    val batchLogType: LogType?
        get() = videos.firstOrNull()?.logType?.takeIf {
            it == LogType.D_LOG || it == LogType.D_LOG2
        }

    /** True when an SDR export/preview would feed Log A into a LUT for Log B. */
    val selectedLutMismatch: Boolean
        get() {
            val lut = selectedLut ?: return false
            val batch = batchLogType ?: return false
            return !LogBatchPolicy.lutMatchesBatch(mode, batch, lut.inputLogType)
        }
}

class WorkbenchViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.applicationContext
    private val repository = LutRepository(app)
    private val exporter = VideoExportEngine(app)
    private val outputDirectorySettings = OutputDirectorySettings(app)
    private val lutCache = mutableMapOf<String, Lut3D>()

    private val _state = MutableStateFlow(
        WorkbenchUiState(
            hdrSupported = runCatching { EncoderSelector.deviceSupportsHdr() }.getOrDefault(false),
            outputDirectory = outputDirectorySettings.current(),
        ),
    )
    val state: StateFlow<WorkbenchUiState> = _state.asStateFlow()

    private val cancelRequested = AtomicBoolean(false)
    private var previewRequestId = 0L

    init {
        viewModelScope.launch(Dispatchers.IO) {
            refreshLuts()
        }
    }

    private fun refreshLuts() {
        val luts = runCatching { repository.list() }.getOrDefault(emptyList())
        val selected = repository.selectedFile()
        _state.update { current ->
            current.copy(
                luts = luts,
                selectedLutFileName = selected ?: current.selectedLutFileName?.takeIf { name ->
                    luts.any { it.fileName == name }
                },
            )
        }
    }

    fun importLut(uri: Uri) {
        if (_state.value.isImportingLut) return
        _state.update { it.copy(isImportingLut = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val meta = repository.importFromUri(uri)
                val batchLog = _state.value.batchLogType
                val canSelect = LogBatchPolicy.canAutoSelectLut(batchLog, meta.inputLogType)
                if (canSelect) repository.select(meta.fileName)
                refreshLuts()
                _state.update {
                    it.copy(
                        selectedLutFileName = if (canSelect) meta.fileName else it.selectedLutFileName,
                        message = if (canSelect) {
                            "已导入「${meta.displayName}」（${meta.inputLabel} · ${meta.size}³），仅用于 SDR 导出"
                        } else {
                            "已导入「${meta.displayName}」（${meta.inputLabel} · ${meta.size}³）；" +
                                "当前批次为 ${batchLog?.label}，未自动选中"
                        },
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(message = "LUT 导入失败：${e.message ?: e.javaClass.simpleName}")
                }
            } finally {
                _state.update { it.copy(isImportingLut = false) }
            }
        }
    }

    fun selectLut(meta: LutMeta) {
        repository.select(meta.fileName)
        _state.update { it.copy(selectedLutFileName = meta.fileName, preview = null) }
    }

    fun deleteLut(meta: LutMeta) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.delete(meta.fileName) }
            lutCache.remove(meta.fileName)
            refreshLuts()
            _state.update { current ->
                val selected = repository.selectedFile()
                current.copy(
                    selectedLutFileName = selected,
                    message = "已删除「${meta.displayName}」",
                )
            }
        }
    }

    fun chooseOutputDirectory(treeUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                val previous = outputDirectorySettings.current().customTreeUri
                app.contentResolver.takePersistableUriPermission(treeUri, flags)
                if (previous != null && previous != treeUri) {
                    runCatching {
                        app.contentResolver.releasePersistableUriPermission(previous, flags)
                    }
                }
                val directory = outputDirectorySettings.setCustom(treeUri)
                _state.update {
                    it.copy(
                        outputDirectory = directory,
                        message = "输出目录已改为「${directory.label}」",
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(message = "无法使用该文件夹：${e.message ?: e.javaClass.simpleName}")
                }
            }
        }
    }

    fun useDefaultOutputDirectory() {
        viewModelScope.launch(Dispatchers.IO) {
            val old = outputDirectorySettings.reset()
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            old?.let { uri ->
                runCatching { app.contentResolver.releasePersistableUriPermission(uri, flags) }
            }
            _state.update {
                it.copy(
                    outputDirectory = outputDirectorySettings.current(),
                    message = "输出目录已恢复为 ${OutputDirectory.DEFAULT_LABEL}",
                )
            }
        }
    }

    fun addVideos(uris: List<Uri>) {
        if (uris.isEmpty() || _state.value.isImportingVideos) return
        _state.update { it.copy(isImportingVideos = true, rejected = emptyList()) }
        viewModelScope.launch(Dispatchers.IO) {
            val existing = _state.value.videos.map { it.uri.toString() }.toMutableSet()
            for (uri in uris) {
                if (uri.toString() in existing) continue
                val fallbackName = uri.lastPathSegment?.substringAfterLast('/') ?: "视频"
                try {
                    val info = VideoProbe.probe(app, uri)
                    if (info.supported) {
                        val batchLog = _state.value.videos.firstOrNull()?.logType
                        if (!LogBatchPolicy.canAddToBatch(batchLog, info.logType)) {
                            _state.update { current ->
                                current.copy(
                                    rejected = current.rejected + RejectedVideo(
                                        info.displayName,
                                        "同一批次只支持一种 Log 类型：当前批次为 ${batchLog?.label}，" +
                                            "该视频为 ${info.logType.label}，请分批处理",
                                    ),
                                )
                            }
                        } else {
                            existing.add(uri.toString())
                            _state.update { current ->
                                if (current.videos.any { it.uri == uri }) current
                                else reconcileWhiteBalance(current, current.videos + info)
                            }
                        }
                    } else {
                        _state.update { current ->
                            current.copy(
                                rejected = current.rejected + RejectedVideo(
                                    info.displayName,
                                    info.unsupportedReason ?: "不支持的视频",
                                ),
                            )
                        }
                    }
                } catch (e: Exception) {
                    _state.update { current ->
                        current.copy(
                            rejected = current.rejected + RejectedVideo(
                                fallbackName,
                                e.message ?: e.javaClass.simpleName,
                            ),
                        )
                    }
                }
            }
            _state.update { it.copy(isImportingVideos = false) }
        }
    }

    fun removeVideo(video: VideoInfo) {
        _state.update { current ->
            val videos = current.videos.filterNot { it.uri == video.uri }
            reconcileWhiteBalance(current, videos)
        }
    }

    private fun reconcileWhiteBalance(
        current: WorkbenchUiState,
        videos: List<VideoInfo>,
    ): WorkbenchUiState {
        val previousHadVideos = current.videos.isNotEmpty()
        val result = WhiteBalancePolicy.reconcile(
            previous = current.whiteBalance,
            previousHadVideos = previousHadVideos,
            kelvins = videos.map { it.whiteBalanceKelvin },
        )
        val compositionChanged = previousHadVideos && videos.isNotEmpty() &&
            (result.modeChanged || result.sourceChanged)
        val message = if (compositionChanged) {
            when {
                result.modeChanged && result.adjustment.mode == WhiteBalanceMode.ABSOLUTE ->
                    "批次素材已具备一致的白平衡元数据，已切换为绝对调整并重置"
                result.modeChanged ->
                    "批次素材缺少一致的白平衡元数据，已切换为相对调整并重置"
                else -> "批次素材的白平衡元数据已变化，白平衡调整已重置"
            }
        } else {
            current.message
        }
        return current.copy(videos = videos, whiteBalance = result.adjustment, message = message)
    }

    fun setWhiteBalanceTemperature(value: Int) {
        _state.update { current ->
            val whiteBalance = current.whiteBalance
            val updated = when (whiteBalance.mode) {
                WhiteBalanceMode.ABSOLUTE ->
                    whiteBalance.copy(targetKelvin = WhiteBalancePolicy.clampKelvin(value))
                WhiteBalanceMode.RELATIVE ->
                    whiteBalance.copy(relativeTemperature = WhiteBalancePolicy.clampRelative(value))
            }
            current.copy(whiteBalance = updated)
        }
        refreshPreviewAfterWhiteBalance()
    }

    fun setWhiteBalanceTint(value: Int) {
        _state.update { current ->
            current.copy(
                whiteBalance = current.whiteBalance.copy(
                    tint = WhiteBalancePolicy.clampTint(value),
                ),
            )
        }
        refreshPreviewAfterWhiteBalance()
    }

    fun resetWhiteBalance() {
        _state.update { current ->
            val whiteBalance = current.whiteBalance
            val reset = when (whiteBalance.mode) {
                WhiteBalanceMode.ABSOLUTE ->
                    whiteBalance.copy(targetKelvin = whiteBalance.sourceKelvin, tint = 0)
                WhiteBalanceMode.RELATIVE ->
                    whiteBalance.copy(relativeTemperature = 0, tint = 0)
            }
            current.copy(whiteBalance = reset)
        }
        refreshPreviewAfterWhiteBalance()
    }

    private fun refreshPreviewAfterWhiteBalance() {
        val preview = _state.value.preview ?: return
        openPreview(preview.video, preview.timeUs)
    }

    fun setMode(mode: ExportMode) {
        _state.update { if (it.mode == mode) it else it.copy(mode = mode, preview = null) }
    }

    fun dismissRejected() {
        _state.update { it.copy(rejected = emptyList()) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    fun requestExport() {
        val current = _state.value
        val message = when {
            current.isExporting -> "正在导出中，请先等待或取消当前任务"
            current.videos.isEmpty() -> "请先添加 D-Log 或 D-Log2 视频"
            current.mode == ExportMode.SDR && current.selectedLut == null ->
                "SDR 导出需要先选择一个 LUT"
            current.mode == ExportMode.SDR && current.selectedLutMismatch ->
                lutMismatchMessage(current)
            current.mode == ExportMode.HDR && !current.hdrSupported ->
                "此设备不支持真 HDR 编码（需要 HEVC Main10 编码器）"
            else -> null
        }
        if (message != null) {
            _state.update { it.copy(message = message) }
            return
        }
        _state.update { it.copy(exportConfirmVisible = true) }
    }

    fun dismissExportConfirm() {
        _state.update { it.copy(exportConfirmVisible = false) }
    }

    fun confirmExport() {
        val current = _state.value
        if (current.isExporting || current.videos.isEmpty()) return
        if (current.mode == ExportMode.SDR && current.selectedLut == null) return
        if (current.mode == ExportMode.SDR && current.selectedLutMismatch) return
        val jobs = current.videos.map { video ->
            ExportJob(
                id = UUID.randomUUID().toString(),
                video = video,
                mode = current.mode,
                lutFileName = current.selectedLutFileName,
                lutName = current.selectedLut?.displayName,
                whiteBalance = current.whiteBalance,
                outputDirectory = current.outputDirectory,
            )
        }
        _state.update {
            it.copy(
                exportConfirmVisible = false,
                tasksVisible = true,
                jobs = jobs,
                isExporting = true,
            )
        }
        launchExport(jobs)
    }

    fun cancelExport() {
        if (!_state.value.isExporting) return
        cancelRequested.set(true)
        _state.update { it.copy(message = "正在取消导出…") }
    }

    fun retryFailed() {
        val current = _state.value
        if (current.isExporting) return
        val failed = current.jobs.filter { it.status == JobStatus.FAILED }
        if (failed.isEmpty()) return
        val reset = failed.map { it.copy(status = JobStatus.PENDING, progress = 0f, message = null) }
        val resetById = reset.associateBy { it.id }
        _state.update {
            it.copy(
                jobs = it.jobs.map { job -> resetById[job.id] ?: job },
                isExporting = true,
                tasksVisible = true,
            )
        }
        launchExport(reset)
    }

    private fun launchExport(jobsToRun: List<ExportJob>) {
        cancelRequested.set(false)
        viewModelScope.launch(Dispatchers.IO) {
            val exportContext = currentCoroutineContext()
            val isActiveCheck: () -> Boolean = {
                cancelRequested.get() || !exportContext.isActive
            }
            val modeForJob = jobsToRun.firstOrNull()?.mode
            try {
                for (job in jobsToRun) {
                    if (isActiveCheck()) {
                        updateJob(job.id) { it.copy(status = JobStatus.CANCELLED, message = "已取消") }
                        continue
                    }
                    updateJob(job.id) { it.copy(status = JobStatus.RUNNING, progress = 0f, message = null) }
                    try {
                        val lut = if (job.mode == ExportMode.SDR) {
                            val fileName = job.lutFileName
                                ?: throw IllegalStateException("缺少 LUT")
                            loadLut(fileName)
                        } else {
                            null
                        }
                        val result = exporter.export(
                            video = job.video,
                            mode = job.mode,
                            lut = lut,
                            lutName = job.lutName,
                            outputDirectory = job.outputDirectory,
                            whiteBalance = job.whiteBalance,
                            onProgress = { progress ->
                                updateJob(job.id) { it.copy(progress = progress.coerceIn(0f, 1f)) }
                            },
                            isCancelled = isActiveCheck,
                        )
                        updateJob(job.id) {
                            it.copy(
                                status = JobStatus.COMPLETED,
                                progress = 1f,
                                outputName = result.outputName,
                                outputUri = result.outputUri,
                                codecLabel = result.codecLabel,
                                bitDepth = result.bitDepth,
                                targetBitrate = result.targetBitrate,
                                actualBitrate = result.actualBitrate,
                                bitrateModeLabel = result.bitrateModeLabel,
                                audioPreserved = result.audioPreserved,
                                sourceMetadataPreserved = result.sourceMetadataPreserved,
                                message = if (result.sourceMetadataPreserved) {
                                    "已保存到 ${result.locationLabel}"
                                } else {
                                    "已保存到 ${result.locationLabel}（未能读取源元数据）"
                                },
                            )
                        }
                    } catch (e: ExportCancelledException) {
                        updateJob(job.id) { it.copy(status = JobStatus.CANCELLED, message = "已取消") }
                    } catch (e: Exception) {
                        updateJob(job.id) {
                            it.copy(
                                status = JobStatus.FAILED,
                                message = e.message ?: e.javaClass.simpleName,
                            )
                        }
                    }
                }
            } finally {
                if (cancelRequested.get()) {
                    _state.update { current ->
                        current.copy(
                            jobs = current.jobs.map { job ->
                                if (job.status == JobStatus.PENDING) {
                                    job.copy(status = JobStatus.CANCELLED, message = "已取消")
                                } else job
                            },
                        )
                    }
                }
                _state.update { it.copy(isExporting = false) }
                cancelRequested.set(false)
                if (modeForJob != null) {
                    val completed = _state.value.jobs.count { it.status == JobStatus.COMPLETED }
                    val failed = _state.value.jobs.count { it.status == JobStatus.FAILED }
                    if (completed + failed > 0) {
                        _state.update {
                            it.copy(
                                message = buildString {
                                    append("导出完成：成功 $completed")
                                    if (failed > 0) append("，失败 $failed")
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    private fun loadLut(fileName: String): Lut3D {
        return synchronized(lutCache) {
            lutCache.getOrPut(fileName) { repository.load(fileName) }
        }
    }

    private fun updateJob(id: String, transform: (ExportJob) -> ExportJob) {
        _state.update { current ->
            current.copy(jobs = current.jobs.map { if (it.id == id) transform(it) else it })
        }
    }

    fun showTasks(visible: Boolean) {
        _state.update { it.copy(tasksVisible = visible) }
    }

    fun openPreview(video: VideoInfo, requestedTimeUs: Long? = null) {
        val current = _state.value
        if (current.mode == ExportMode.SDR) {
            val message = when {
                current.selectedLut == null -> "SDR 预览需要先选择一个 LUT"
                current.selectedLutMismatch -> lutMismatchMessage(current)
                else -> null
            }
            if (message != null) {
                _state.update { it.copy(message = message) }
                return
            }
        }
        val durationUs = video.durationUs.coerceAtLeast(0L)
        val timeUs = (requestedTimeUs ?: minOf(1_000_000L, durationUs / 3))
            .coerceIn(0L, (durationUs - 1L).coerceAtLeast(0L))
        val mode = current.mode
        val lutFileName = current.selectedLutFileName
        val whiteBalance = current.whiteBalance
        val requestId = ++previewRequestId
        _state.update {
            it.copy(
                preview = PreviewState(
                    video = video,
                    mode = mode,
                    timeUs = timeUs,
                    durationUs = durationUs,
                    loading = true,
                ),
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val lut = if (mode == ExportMode.SDR) {
                    lutFileName?.let { loadLut(it) }
                } else null
                val result = PreviewGenerator.generate(app, video, mode, lut, timeUs, whiteBalance)
                if (requestId == previewRequestId) {
                    _state.update {
                        it.copy(
                            preview = PreviewState(
                                video = video,
                                mode = mode,
                                timeUs = timeUs,
                                durationUs = durationUs,
                                bitmap = result.bitmap,
                                loading = false,
                                note = result.note,
                            ),
                        )
                    }
                } else {
                    result.bitmap.recycle()
                }
            } catch (e: Exception) {
                if (requestId == previewRequestId) {
                    _state.update {
                        it.copy(
                            preview = PreviewState(
                                video = video,
                                mode = mode,
                                timeUs = timeUs,
                                durationUs = durationUs,
                                bitmap = null,
                                loading = false,
                                note = "预览失败：${e.message ?: e.javaClass.simpleName}",
                            ),
                        )
                    }
                }
            }
        }
    }

    fun closePreview() {
        previewRequestId++
        _state.update { it.copy(preview = null) }
    }

    private fun lutMismatchMessage(state: WorkbenchUiState): String {
        val lut = state.selectedLut
        val batch = state.batchLogType
        return if (lut != null && batch != null) {
            "当前批次是 ${batch.label}，但所选 LUT「${lut.displayName}」用于 ${lut.inputLogType.label}；" +
                "请选择输入类型匹配的 LUT"
        } else {
            "所选 LUT 的输入类型与当前批次不一致，请选择匹配的 LUT"
        }
    }
}
