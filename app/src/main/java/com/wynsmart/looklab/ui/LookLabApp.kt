package com.wynsmart.looklab.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wynsmart.looklab.update.UpdateManager
import com.wynsmart.looklab.workbench.WorkbenchViewModel

@Composable
fun LookLabApp(
    updateManager: UpdateManager,
    workbenchViewModel: WorkbenchViewModel = viewModel(),
) {
    val state by workbenchViewModel.state.collectAsStateWithLifecycle()
    val updateState by updateManager.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showLutLibrary by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val activity = context as? Activity

    val lutPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) workbenchViewModel.importLut(uri) }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> workbenchViewModel.addVideos(uris) }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> if (uri != null) workbenchViewModel.chooseOutputDirectory(uri) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding(),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when (tab) {
                    0 -> if (state.tasksVisible) {
                        ExportTasksScreen(
                            state = state,
                            onCancel = workbenchViewModel::cancelExport,
                            onRetryFailed = workbenchViewModel::retryFailed,
                            onClose = { workbenchViewModel.showTasks(false) },
                        )
                    } else {
                        WorkbenchScreen(
                            state = state,
                            onAddVideos = { videoPicker.launch(arrayOf("video/*")) },
                            onRemoveVideo = workbenchViewModel::removeVideo,
                            onPreview = workbenchViewModel::openPreview,
                            onOpenLutLibrary = { showLutLibrary = true },
                            onModeChange = workbenchViewModel::setMode,
                            onRequestExport = workbenchViewModel::requestExport,
                            onOpenTasks = { workbenchViewModel.showTasks(true) },
                            onDismissRejected = workbenchViewModel::dismissRejected,
                            onMessageShown = workbenchViewModel::consumeMessage,
                            onWhiteBalanceTemperatureChange = workbenchViewModel::setWhiteBalanceTemperature,
                            onWhiteBalanceTintChange = workbenchViewModel::setWhiteBalanceTint,
                            onWhiteBalanceReset = workbenchViewModel::resetWhiteBalance,
                        )
                    }

                    1 -> SettingsScreen(
                        state = state,
                        onChooseOutputDirectory = { folderPicker.launch(null) },
                        onUseDefaultOutputDirectory = workbenchViewModel::useDefaultOutputDirectory,
                        onMessageShown = workbenchViewModel::consumeMessage,
                    )

                    else -> UpdateScreen(
                        state = updateState,
                        onCheck = { updateManager.checkForUpdate() },
                        onDownload = { updateManager.downloadUpdate() },
                        onInstall = { activity?.let { updateManager.install(it) } },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = null) },
                    label = { Text("调色") },
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("设置") },
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                    label = { Text("更新") },
                )
            }
        }
    }

    if (showLutLibrary) {
        LutLibraryDialog(
            state = state,
            onDismiss = { showLutLibrary = false },
            onImport = { lutPicker.launch(arrayOf("*/*")) },
            onSelect = {
                workbenchViewModel.selectLut(it)
                showLutLibrary = false
            },
            onDelete = workbenchViewModel::deleteLut,
        )
    }

    state.preview?.let { preview ->
        PreviewDialog(
            preview = preview,
            whiteBalance = state.whiteBalance,
            onSeek = { timeUs -> workbenchViewModel.openPreview(preview.video, timeUs) },
            onWhiteBalanceTemperatureChange = workbenchViewModel::setWhiteBalanceTemperature,
            onWhiteBalanceTintChange = workbenchViewModel::setWhiteBalanceTint,
            onWhiteBalanceReset = workbenchViewModel::resetWhiteBalance,
            onDismiss = workbenchViewModel::closePreview,
        )
    }

    if (state.exportConfirmVisible) {
        ExportConfirmDialog(
            state = state,
            onDismiss = workbenchViewModel::dismissExportConfirm,
            onConfirm = workbenchViewModel::confirmExport,
        )
    }
}
