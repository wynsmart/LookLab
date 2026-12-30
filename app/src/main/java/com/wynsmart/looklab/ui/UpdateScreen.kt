package com.wynsmart.looklab.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wynsmart.looklab.update.UpdateManager
import com.wynsmart.looklab.update.UpdatePhase
import com.wynsmart.looklab.update.UpdateState

@Composable
fun UpdateScreen(
    state: UpdateState,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val openReleases = {
        runCatching { uriHandler.openUri(UpdateManager.RELEASES_URL) }
        Unit
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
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
                TextButton(onClick = openReleases) {
                    Text("GitHub Releases", style = MaterialTheme.typography.labelLarge)
                }
            }

            Spacer(Modifier.height(30.dp))

            LookLabMark(
                modifier = Modifier
                    .size(104.dp)
                    .shadow(18.dp, RoundedCornerShape(28.dp)),
            )

            Spacer(Modifier.height(24.dp))

            Text(
                text = "LookLab",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "为 Xiaomi 14 Ultra 打造的影像调色工作台",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(36.dp))

            UpdateCard(
                state = state,
                onCheck = onCheck,
                onDownload = onDownload,
                onInstall = onInstall,
            )

            Spacer(Modifier.height(20.dp))

            Text(
                text = "更新由 GitHub Releases 分发，APK 通过 SHA-256 校验后才会安装。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun UpdateCard(
    state: UpdateState,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
) {
    val phase = state.phase
    val primary = MaterialTheme.colorScheme.primary
    val error = MaterialTheme.colorScheme.error
    val success = Color(0xFF7BC67E)

    val action: (() -> Unit)? = when (phase) {
        UpdatePhase.Checking,
        UpdatePhase.Downloading,
        UpdatePhase.Installing
        -> null

        UpdatePhase.Available -> onDownload
        UpdatePhase.ReadyToInstall -> onInstall
        UpdatePhase.Failed -> if (state.availableVersion != null) onDownload else onCheck
        UpdatePhase.Idle,
        UpdatePhase.UpToDate
        -> onCheck
    }

    val label = when (phase) {
        UpdatePhase.Checking -> "正在检查…"
        UpdatePhase.Available -> "下载更新"
        UpdatePhase.Downloading -> state.progress?.let { "下载中 $it%" } ?: "下载中…"
        UpdatePhase.ReadyToInstall -> "安装更新"
        UpdatePhase.Installing -> "等待系统确认…"
        UpdatePhase.Failed -> if (state.availableVersion != null) "重试下载" else "重试检查"
        UpdatePhase.Idle -> "检查更新"
        UpdatePhase.UpToDate -> "再次检查"
    }

    val statusColor = when (phase) {
        UpdatePhase.Failed -> error
        UpdatePhase.Available, UpdatePhase.ReadyToInstall -> primary
        else -> MaterialTheme.colorScheme.onSurface
    }

    val dotColor = when (phase) {
        UpdatePhase.Failed -> error
        UpdatePhase.Checking, UpdatePhase.Available, UpdatePhase.Downloading,
        UpdatePhase.ReadyToInstall, UpdatePhase.Installing
        -> primary

        UpdatePhase.UpToDate -> success
        UpdatePhase.Idle -> MaterialTheme.colorScheme.outline
    }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "自动更新",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "启动时自动检查 · GitHub Releases",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                VersionPill(state.currentVersion)
            }

            Spacer(Modifier.height(22.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(dotColor)
                Spacer(Modifier.size(10.dp))
                Text(
                    text = state.status,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = statusColor,
                )
            }

            if (phase == UpdatePhase.Downloading) {
                Spacer(Modifier.height(18.dp))
                val progressModifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                val progress = state.progress
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = progressModifier,
                        color = primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "$progress%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = progressModifier,
                        color = primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(22.dp))

            Button(
                onClick = { action?.invoke() },
                enabled = action != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (phase == UpdatePhase.ReadyToInstall) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "若系统询问，请允许 LookLab 安装未知应用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun VersionPill(version: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            text = "v$version",
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatusDot(color: Color) {
    Box(
        modifier = Modifier
            .size(8.dp)
            .background(color, CircleShape),
    )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun UpdateScreenPreview() {
    LookLabTheme(darkTheme = true) {
        UpdateScreen(
            state = UpdateState(
                phase = UpdatePhase.Available,
                status = "发现新版本 v0.2.0",
                currentVersion = "0.1.0",
                availableVersion = "0.2.0",
            ),
            onCheck = {},
            onDownload = {},
            onInstall = {},
        )
    }
}
