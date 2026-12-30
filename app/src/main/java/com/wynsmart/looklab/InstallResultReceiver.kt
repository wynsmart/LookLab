package com.wynsmart.looklab

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.widget.Toast

class InstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE,
        )
        val rawMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val manager = (context.applicationContext as? LookLabApplication)?.updateManager

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm == null) {
                    manager?.onInstallResult("系统未提供安装确认页面", success = false)
                } else {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(confirm)
                    } catch (e: Exception) {
                        manager?.onInstallResult(
                            "无法启动安装确认：${e.message ?: e.javaClass.simpleName}",
                            success = false,
                        )
                    }
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                manager?.onInstallResult("安装成功，LookLab 即将重启", success = true)
                Toast.makeText(context, "安装成功，LookLab 即将重启", Toast.LENGTH_LONG).show()
            }

            else -> {
                val message = "安装失败（状态码 $status）：${rawMessage ?: "未知错误"}"
                manager?.onInstallResult(message, success = false)
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }
}
