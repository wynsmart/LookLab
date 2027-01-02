package com.wynsmart.looklab.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wynsmart.looklab.color.WhiteBalanceAdjustment
import com.wynsmart.looklab.color.WhiteBalanceMode
import com.wynsmart.looklab.color.WhiteBalancePolicy
import com.wynsmart.looklab.export.ExportMode
import com.wynsmart.looklab.lut.LutMeta
import com.wynsmart.looklab.media.VideoInfo
import com.wynsmart.looklab.workbench.ExportJob
import com.wynsmart.looklab.workbench.JobStatus
import com.wynsmart.looklab.workbench.PreviewState
import com.wynsmart.looklab.workbench.WorkbenchUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun WorkbenchScreen(
    state: WorkbenchUiState,
    onAddVideos: () -> Unit,
    onRemoveVideo: (VideoInfo) -> Unit,
    onPreview: (VideoInfo) -> Unit,
    onOpenLutLibrary: () -> Unit,
    onModeChange: (ExportMode) -> Unit,
    onRequestExport: () -> Unit,
    onOpenTasks: () -> Unit,
    onDismissRejected: () -> Unit,
    onMessageShown: () -> Unit,
    onWhiteBalanceTemperatureChange: (Int) -> Unit,
    onWhiteBalanceTintChange: (Int) -> Unit,
    onWhiteBalanceReset: () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
        onMessageShown()
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "LOOKLAB",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 4.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.weight(1f))
                if (state.jobs.isNotEmpty()) {
                    TextButton(onClick = onOpenTasks) {
                        Text(
                            text = if (state.isExporting) "任务（导出中）" else "任务 ${state.jobs.size}",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    LutCard(
                        state = state,
                        onOpenLutLibrary = onOpenLutLibrary,
                    )
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "视频 ${state.videos.size}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = onAddVideos,
                            enabled = !state.isImportingVideos,
                        ) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("添加视频")
                        }
                    }
                }
                if (state.isImportingVideos) {
                    item {
                        Column {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "正在读取视频参数和 Log 元数据…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (state.videos.isEmpty() && !state.isImportingVideos) {
                    item { EmptyVideosCard(onAddVideos = onAddVideos) }
                }
                items(state.videos, key = { it.uri.toString() }) { video ->
                    VideoCard(
                        video = video,
                        onRemove = { onRemoveVideo(video) },
                        onPreview = { onPreview(video) },
                    )
                }
                if (state.rejected.isNotEmpty()) {
                    item {
                        RejectedCard(state = state, onDismiss = onDismissRejected)
                    }
                }
                if (state.videos.isNotEmpty()) {
                    item {
                        WhiteBalancePanel(
                            whiteBalance = state.whiteBalance,
                            onTemperatureChange = onWhiteBalanceTemperatureChange,
                            onTintChange = onWhiteBalanceTintChange,
                            onReset = onWhiteBalanceReset,
                        )
                    }
                }
                item { Spacer(Modifier.height(4.dp)) }
            }

            ExportPanel(
                state = state,
                onModeChange = onModeChange,
                onRequestExport = onRequestExport,
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 150.dp),
        )
    }
}

@Composable
private fun LutCard(
    state: WorkbenchUiState,
    onOpenLutLibrary: () -> Unit,
) {
    val selected = state.selectedLut
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "LUT",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = selected?.displayName ?: "未选择 LUT",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (selected != null) {
                        "输入 ${selected.inputLabel} → Rec.709 SDR · ${selected.size}³ · 仅用于 SDR 导出"
                    } else {
                        "支持 D-Log / D-Log2 → Rec.709 SDR，33³ 与 65³ .cube"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (selected != null && state.selectedLutMismatch) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "输入类型与当前批次（${state.batchLogType?.label}）不匹配，SDR 预览和导出已停用。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            TextButton(onClick = onOpenLutLibrary) {
                Text(if (selected == null) "LUT 库" else "更换 LUT")
            }
        }
    }
}

@Composable
private fun EmptyVideosCard(onAddVideos: () -> Unit) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(22.dp)) {
            Text(
                text = "添加 D-Log / D-Log2 视频",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "支持 D-Log 与 D-Log2。SDR 使用输入类型匹配的 LUT；HDR 使用内置 Log → HLG 管线，不使用 Rec.709 LUT。同一批次只处理一种 Log 类型。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(14.dp))
            OutlinedButton(
                onClick = onAddVideos,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("选择视频")
            }
        }
    }
}

@Composable
private fun VideoCard(
    video: VideoInfo,
    onRemove: () -> Unit,
    onPreview: () -> Unit,
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, top = 14.dp, end = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = video.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = videoPrimaryLine(video),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = videoSecondaryLine(video),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onRemove) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "移除视频",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = video.logType.label,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onPreview) { Text("预览") }
            }
        }
    }
}

@Composable
private fun RejectedCard(
    state: WorkbenchUiState,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(Modifier.padding(start = 16.dp, top = 14.dp, end = 8.dp, bottom = 6.dp)) {
            Text(
                text = "以下素材未加入",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            for (rejected in state.rejected) {
                Text(
                    text = "· ${rejected.name}\n  ${rejected.reason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("知道了") }
            }
        }
    }
}

@Composable
private fun ExportPanel(
    state: WorkbenchUiState,
    onModeChange: (ExportMode) -> Unit,
    onRequestExport: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 8.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "输出",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "分辨率、帧率、码率等沿用源视频",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ModeButton(
                    title = "SDR",
                    subtitle = "Rec.709",
                    selected = state.mode == ExportMode.SDR,
                    onClick = { onModeChange(ExportMode.SDR) },
                    modifier = Modifier.weight(1f),
                )
                ModeButton(
                    title = "HDR",
                    subtitle = if (state.hdrSupported) "HLG" else "不可用",
                    selected = state.mode == ExportMode.HDR,
                    onClick = { onModeChange(ExportMode.HDR) },
                    enabled = state.hdrSupported,
                    modifier = Modifier.weight(1f),
                )
            }
            if (!state.hdrSupported) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "此设备没有 HEVC Main10 HDR 编码器，真 HDR 选项已禁用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    lineHeight = 18.sp,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (state.mode == ExportMode.SDR) {
                    if (state.selectedLutMismatch) {
                        "输入类型不匹配：当前批次是 ${state.batchLogType?.label}，所选 LUT 用于 " +
                            "${state.selectedLut?.inputLogType?.label}。请更换匹配的 LUT。"
                    } else if (state.selectedLut != null) {
                        "使用「${state.selectedLut?.displayName.orEmpty()}」输出 Rec.709 SDR" +
                            "（输入 ${state.selectedLut?.inputLabel}）。"
                    } else {
                        "SDR：先选择一个 LUT，再导出 Rec.709 SDR。"
                    }
                } else {
                    "真 HDR：内置 ${state.batchLogType?.label ?: "Log"} → HLG 管线，不使用所选 LUT。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onRequestExport,
                enabled = !state.isExporting &&
                    state.videos.isNotEmpty() &&
                    (state.mode == ExportMode.HDR ||
                        (state.selectedLut != null && !state.selectedLutMismatch)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(
                    text = when {
                        state.isExporting -> "正在导出…"
                        state.videos.isEmpty() -> "请先添加视频"
                        state.mode == ExportMode.SDR && state.selectedLut == null -> "请先选择 LUT"
                        state.mode == ExportMode.SDR && state.selectedLutMismatch -> "请选择匹配的 LUT"
                        else -> "导出 ${state.videos.size} 个视频"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun ModeButton(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    if (selected) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.height(48.dp),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 8.dp),
        ) {
            Text(title, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(6.dp))
            Text(subtitle, style = MaterialTheme.typography.labelSmall)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.height(48.dp),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 8.dp),
        ) {
            Text(title, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(6.dp))
            Text(subtitle, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun LutLibraryDialog(
    state: WorkbenchUiState,
    onDismiss: () -> Unit,
    onImport: () -> Unit,
    onSelect: (LutMeta) -> Unit,
    onDelete: (LutMeta) -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "LUT 库",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
                Text(
                    text = "支持 D-Log 与 D-Log2 → Rec.709 SDR 的 33³、65³ .cube；D-Log M 等暂不支持。输入类型按文件名识别。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(14.dp))
                if (state.isImportingLut) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                }
                Button(
                    onClick = onImport,
                    enabled = !state.isImportingLut,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("导入 .cube 文件")
                }
                Spacer(Modifier.height(14.dp))
                if (state.luts.isEmpty()) {
                    Text(
                        text = "还没有导入 LUT。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        for (lut in state.luts) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onSelect(lut) }
                                    .padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = state.selectedLutFileName == lut.fileName,
                                    onClick = { onSelect(lut) },
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = lut.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${lut.size}³ · ${lut.inputLabel} → Rec.709 SDR",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { onDelete(lut) }) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "删除 LUT",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PreviewDialog(
    preview: PreviewState,
    whiteBalance: WhiteBalanceAdjustment,
    onSeek: (Long) -> Unit,
    onWhiteBalanceTemperatureChange: (Int) -> Unit,
    onWhiteBalanceTintChange: (Int) -> Unit,
    onWhiteBalanceReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(
                Modifier
                    .padding(22.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "预览",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = preview.videoName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = if (preview.mode == ExportMode.SDR) "SDR · LUT" else "HDR · HLG",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                when {
                    preview.loading -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(240.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "正在生成预览…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    preview.bitmap != null -> {
                        Image(
                            bitmap = preview.bitmap.asImageBitmap(),
                            contentDescription = "视频预览",
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 420.dp)
                                .clip(RoundedCornerShape(14.dp)),
                            contentScale = ContentScale.Fit,
                        )
                    }
                }
                if (preview.durationUs > 0L) {
                    Spacer(Modifier.height(8.dp))
                    val sliderState = remember(preview.video.uri.toString()) {
                        mutableFloatStateOf(preview.timeUs.toFloat())
                    }
                    LaunchedEffect(preview.timeUs) {
                        sliderState.floatValue = preview.timeUs.toFloat()
                    }
                    Slider(
                        value = sliderState.floatValue,
                        onValueChange = { sliderState.floatValue = it },
                        onValueChangeFinished = {
                            onSeek(
                                sliderState.floatValue.toLong().coerceIn(0L, preview.durationUs),
                            )
                        },
                        valueRange = 0f..preview.durationUs.toFloat(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = formatPreviewTime(preview.timeUs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = formatPreviewTime(preview.durationUs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                WhiteBalancePanel(
                    whiteBalance = whiteBalance,
                    onTemperatureChange = onWhiteBalanceTemperatureChange,
                    onTintChange = onWhiteBalanceTintChange,
                    onReset = onWhiteBalanceReset,
                )
                if (preview.note.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = preview.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 18.sp,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
            }
        }
    }
}

@Composable
private fun WhiteBalancePanel(
    whiteBalance: WhiteBalanceAdjustment,
    onTemperatureChange: (Int) -> Unit,
    onTintChange: (Int) -> Unit,
    onReset: () -> Unit,
) {
    val absolute = whiteBalance.mode == WhiteBalanceMode.ABSOLUTE
    val sourceKelvin = whiteBalance.sourceKelvin
    val title = if (absolute) {
        "白平衡 · 绝对（源 ${sourceKelvin ?: "--"}K）"
    } else {
        "白平衡 · 相对"
    }
    val hint = if (absolute) {
        "色温使用绝对目标值，默认等于源白平衡；色调相对原片。"
    } else {
        "源素材缺少一致的白平衡元数据，使用相对调整；0 表示原片。"
    }
    val temperatureValue = if (absolute) {
        (whiteBalance.targetKelvin ?: sourceKelvin ?: WhiteBalancePolicy.REFERENCE_KELVIN).toFloat()
    } else {
        whiteBalance.relativeTemperature.toFloat()
    }
    var temperature by remember { mutableFloatStateOf(temperatureValue) }
    LaunchedEffect(temperatureValue) { temperature = temperatureValue }
    var tint by remember { mutableFloatStateOf(whiteBalance.tint.toFloat()) }
    LaunchedEffect(whiteBalance.tint) { tint = whiteBalance.tint.toFloat() }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 18.sp,
                    )
                }
                TextButton(onClick = onReset, enabled = !whiteBalance.isDefault) {
                    Text("重置")
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "色温",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (absolute) {
                        "${temperature.roundToInt()} K"
                    } else {
                        signedNumber(temperature.roundToInt())
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = temperature,
                onValueChange = { temperature = it },
                onValueChangeFinished = {
                    val rounded = if (absolute) {
                        WhiteBalancePolicy.clampKelvin(temperature.roundToInt())
                    } else {
                        WhiteBalancePolicy.clampRelative(temperature.roundToInt())
                    }
                    temperature = rounded.toFloat()
                    onTemperatureChange(rounded)
                },
                valueRange = if (absolute) {
                    WhiteBalancePolicy.MIN_KELVIN.toFloat()..WhiteBalancePolicy.MAX_KELVIN.toFloat()
                } else {
                    WhiteBalancePolicy.RELATIVE_MIN.toFloat()..WhiteBalancePolicy.RELATIVE_MAX.toFloat()
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = if (absolute) "${WhiteBalancePolicy.MIN_KELVIN} K" else "${WhiteBalancePolicy.RELATIVE_MIN} 偏冷",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (absolute) "${WhiteBalancePolicy.MAX_KELVIN} K" else "+${WhiteBalancePolicy.RELATIVE_MAX} 偏暖",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "色调（相对原片）",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = signedNumber(tint.roundToInt()),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = tint,
                onValueChange = { tint = it },
                onValueChangeFinished = {
                    val rounded = WhiteBalancePolicy.clampTint(tint.roundToInt())
                    tint = rounded.toFloat()
                    onTintChange(rounded)
                },
                valueRange = WhiteBalancePolicy.TINT_MIN.toFloat()..WhiteBalancePolicy.TINT_MAX.toFloat(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "偏绿",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "偏品红",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun signedNumber(value: Int): String = if (value > 0) "+$value" else value.toString()

@Composable
fun ExportConfirmDialog(
    state: WorkbenchUiState,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.padding(22.dp)) {
                Text(
                    text = "确认导出",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (state.mode == ExportMode.SDR) {
                        "SDR（Rec.709）· 使用 LUT「${state.selectedLut?.displayName.orEmpty()}」" +
                            "（输入 ${state.selectedLut?.inputLabel}）"
                    } else {
                        "HDR（HLG）· 内置 ${state.batchLogType?.label ?: "Log"} → HLG，不使用所选 LUT"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "保存到：${state.outputDirectory.label}" +
                        if (state.outputDirectory.isCustom) "（自定义）" else "（默认）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "以下为只读的源视频参数。导出会沿用每个视频自己的分辨率、帧率、时长、视频流平均码率和音频；不会提供质量选项。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    for (video in state.videos) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                        ) {
                            Text(
                                text = video.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = videoPrimaryLine(video),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = videoSecondaryLine(video),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (state.mode == ExportMode.HDR && state.videos.any { it.bitDepth < 10 }) {
                    Text(
                        text = "提示：源视频包含 8-bit Log，HDR 成片的高光层次和渐变会受源素材限制。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        lineHeight = 18.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    text = if (state.mode == ExportMode.HDR) {
                        "导出编码使用 HEVC Main10；目标格式为 HLG（BT.2020）；码率使用源视频流平均码率并优先 CBR。"
                    } else {
                        "导出编码优先沿用源编码和源平均码率（优先 CBR），必要时回退为设备支持的硬件编码器。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onConfirm,
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("开始导出 ${state.videos.size} 个")
                    }
                }
            }
        }
    }
}

@Composable
fun ExportTasksScreen(
    state: WorkbenchUiState,
    onCancel: () -> Unit,
    onRetryFailed: () -> Unit,
    onClose: () -> Unit,
) {
    val total = state.jobs.size
    val completed = state.jobs.count { it.status == JobStatus.COMPLETED }
    val failed = state.jobs.count { it.status == JobStatus.FAILED }
    val overall = if (total == 0) 0f else state.jobs.sumOf { it.progress.toDouble() }.toFloat() / total
    val hasFailed = state.jobs.any { it.status == JobStatus.FAILED }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "导出任务",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClose) { Text("返回调色") }
        }
        Column(Modifier.padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "$completed / $total 完成",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                if (failed > 0) {
                    Text(
                        text = "$failed 个失败",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { overall.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = when {
                    state.isExporting -> "导出中：使用硬件解码、GPU 调色和硬件编码。"
                    else -> "导出已结束。成片保存在各自任务的输出目录；可在设置中更改之后的默认位置。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp,
            )
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(state.jobs, key = { it.id }) { job ->
                ExportJobCard(job)
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.isExporting) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("取消导出")
                }
            } else {
                if (hasFailed) {
                    Button(
                        onClick = onRetryFailed,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("重试失败")
                    }
                }
                OutlinedButton(
                    onClick = onClose,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("完成")
                }
            }
        }
    }
}

@Composable
private fun ExportJobCard(job: ExportJob) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = job.video.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = jobStatusLabel(job.status),
                    style = MaterialTheme.typography.labelMedium,
                    color = when (job.status) {
                        JobStatus.FAILED -> MaterialTheme.colorScheme.error
                        JobStatus.COMPLETED -> Color(0xFF7BC67E)
                        JobStatus.RUNNING -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = (if (job.mode == ExportMode.SDR) "SDR · Rec.709" else "HDR · HLG") +
                    (job.lutName?.takeIf { job.mode == ExportMode.SDR }?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { job.progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
            if (job.status == JobStatus.COMPLETED) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = buildString {
                        append(job.outputName ?: "成片")
                        job.codecLabel?.let { append(" · $it") }
                        job.bitrateModeLabel?.let { append(" · $it") }
                        job.targetBitrate?.let { append(" · 目标 ${formatBitrate(it)}") }
                        job.actualBitrate?.takeIf { it > 0L }?.let {
                            append(" · 实际 ${formatBitrate(it)}")
                        }
                        if (job.audioPreserved == true) append(" · 音频保留")
                        if (job.sourceMetadataPreserved == true) append(" · 元数据保留")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!job.message.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = job.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (job.status == JobStatus.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    lineHeight = 17.sp,
                )
            }
        }
    }
}

private fun jobStatusLabel(status: JobStatus): String = when (status) {
    JobStatus.PENDING -> "等待中"
    JobStatus.RUNNING -> "处理中"
    JobStatus.COMPLETED -> "已完成"
    JobStatus.FAILED -> "失败"
    JobStatus.CANCELLED -> "已取消"
}

private fun videoPrimaryLine(video: VideoInfo): String {
    return buildString {
        append("${video.width}×${video.height}")
        if (video.rotationDegrees == 90 || video.rotationDegrees == 270) append(" (旋转)")
        append(" · ${formatFps(video.fps)} fps")
        append(" · ${formatBitrate(video.bitrate)}")
        append(" · ${video.codecLabel}")
        append(" · ${formatDuration(video.durationUs)}")
    }
}

private fun videoSecondaryLine(video: VideoInfo): String {
    val audio = if (video.hasAudio) {
        buildString {
            append(video.audioLabel ?: "音频")
            video.audioChannels?.let { append(" ${it}ch") }
            video.audioSampleRate?.let { append(" ${it / 1000} kHz") }
        }
    } else {
        "无音频"
    }
    val taken = video.creationTimeMs?.let { millis ->
        "拍摄于 " + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
    } ?: "拍摄时间未知"
    return "$audio · $taken"
}

private fun formatFps(fps: Float): String {
    if (fps <= 0f) return "—"
    val rounded = (fps * 1000f).roundToInt() / 1000f
    return if (abs(rounded - rounded.toInt()) < 0.001f) {
        rounded.toInt().toString()
    } else {
        String.format(Locale.US, "%.3f", rounded).trimEnd('0').trimEnd('.')
    }
}

private fun formatBitrate(bitsPerSecond: Long?): String {
    if (bitsPerSecond == null || bitsPerSecond <= 0L) return "码率未知"
    return if (bitsPerSecond >= 1_000_000L) {
        String.format(Locale.US, "%.1f Mbps", bitsPerSecond / 1_000_000.0)
    } else {
        String.format(Locale.US, "%.0f kbps", bitsPerSecond / 1000.0)
    }
}

private fun formatDuration(durationUs: Long): String {
    if (durationUs <= 0L) return "—"
    val totalSeconds = (durationUs / 1_000_000.0).roundToInt()
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return if (minutes > 0) String.format(Locale.US, "%d:%02d", minutes, seconds) else "${seconds}s"
}

private fun formatPreviewTime(timeUs: Long): String {
    val totalSeconds = (timeUs / 1_000_000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%d:%02d", totalSeconds / 60, totalSeconds % 60)
}
