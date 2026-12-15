package org.linuxdo.android.ui.screen

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.linuxdo.android.ui.design.IosActivityIndicator
import org.linuxdo.android.ui.design.IosTheme

/**
 * 导出全量脱敏诊断日志：打包在 IO 线程完成，随后走系统分享（FileProvider 只读授权）或 SAF 保存到本地。
 * 设置首页与桌面长按快捷方式共用这一个弹窗。
 */
@Composable
fun DiagnosticsExportDialog(
    exportBundle: suspend () -> File,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingSaveFile by remember { mutableStateOf<File?>(null) }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val source = pendingSaveFile
        pendingSaveFile = null
        if (uri == null || source == null) {
            busy = false
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        source.inputStream().use { it.copyTo(output) }
                    } ?: error("无法写入所选位置")
                }
            }
            busy = false
            saved.onSuccess {
                Toast.makeText(context, "诊断日志已保存", Toast.LENGTH_SHORT).show()
                onDismiss()
            }.onFailure {
                error = "保存失败：${it.message ?: it.javaClass.simpleName}"
            }
        }
    }

    fun runExport(onReady: (File) -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                onReady(exportBundle())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                busy = false
                error = "打包失败：${failure.message ?: failure.javaClass.simpleName}"
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(dismissOnClickOutside = !busy, dismissOnBackPress = !busy),
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 280.dp, max = 360.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(IosTheme.colors.card)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("导出诊断日志", style = IosTheme.type.headline, fontWeight = FontWeight.Bold, color = IosTheme.colors.label)
            Text(
                "包含运行环境与网络状态、崩溃记录、全部历史诊断日志和本进程系统日志。Cookie、Token、密钥等凭据已自动脱敏。",
                style = IosTheme.type.footnote,
                color = IosTheme.colors.secondaryLabel,
            )
            if (busy) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                    IosActivityIndicator(diameter = 18.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("正在打包日志…", style = IosTheme.type.subheadline, color = IosTheme.colors.secondaryLabel)
                }
            } else {
                ExportOptionRow("分享日志文件", "发送到微信、QQ、邮件等应用") {
                    runExport { file ->
                        busy = false
                        shareDiagnosticsFile(context, file)
                        onDismiss()
                    }
                }
                ExportOptionRow("保存到本地", "通过系统文件选择器选择保存位置") {
                    runExport { file ->
                        pendingSaveFile = file
                        runCatching { saveLauncher.launch(file.name) }.onFailure {
                            pendingSaveFile = null
                            busy = false
                            error = "无法打开系统文件选择器"
                        }
                    }
                }
            }
            error?.let { Text(it, style = IosTheme.type.footnote, color = IosTheme.colors.destructive) }
            TextButton(
                onClick = onDismiss,
                enabled = !busy,
                modifier = Modifier.align(Alignment.End),
            ) { Text("取消", color = IosTheme.colors.accent) }
        }
    }
}

@Composable
private fun ExportOptionRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(IosTheme.colors.fieldBackground)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(title, style = IosTheme.type.body, fontWeight = FontWeight.Medium, color = IosTheme.colors.accent)
        Text(subtitle, style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel, modifier = Modifier.padding(top = 2.dp))
    }
}

fun shareDiagnosticsFile(context: Context, file: File) {
    val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, file.name)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(intent, "分享诊断日志").apply {
        if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(chooser)
}
