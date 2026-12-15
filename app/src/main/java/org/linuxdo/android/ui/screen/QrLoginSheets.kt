package org.linuxdo.android.ui.screen

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.linuxdo.android.net.QrLoginPayload
import org.linuxdo.android.ui.MainViewModel
import org.linuxdo.android.ui.design.IosActivityIndicator
import org.linuxdo.android.ui.design.IosTheme
import org.linuxdo.android.ui.design.sheetScrollable

/** OTP 在服务端的存活时间（Discourse ONE_TIME_PASSWORD_LIFETIME = 10 分钟）。 */
private const val QR_LOGIN_TTL_MS = 10 * 60_000L

private sealed interface QrShareStage {
    data object Intro : QrShareStage
    data object Creating : QrShareStage
    data class Ready(val share: MainViewModel.QrLoginShare, val createdAt: Long) : QrShareStage
    data object Consumed : QrShareStage
    data object Expired : QrShareStage
    data class Failed(val message: String) : QrShareStage
}

/**
 * 已登录端「快捷登录」：确认后签发一次性登录码，展示二维码与可复制口令。
 * 只在弹窗打开且应用在前台时低频确认消费状态；关闭或超时会立即作废未使用的登录码。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrLoginShareSheet(
    username: String,
    createShare: suspend () -> MainViewModel.QrLoginShare,
    isShareAlive: suspend (String) -> Boolean?,
    revokeShare: (MainViewModel.QrLoginShare) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var stage by remember { mutableStateOf<QrShareStage>(QrShareStage.Intro) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val currentRevoke by rememberUpdatedState(revokeShare)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun generate() {
        stage = QrShareStage.Creating
        scope.launch {
            stage = try {
                QrShareStage.Ready(createShare(), SystemClock.elapsedRealtime())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                QrShareStage.Failed(error.message ?: "生成登录码失败，请稍后重试")
            }
        }
    }

    val ready = stage as? QrShareStage.Ready
    LaunchedEffect(ready) {
        val active = ready ?: return@LaunchedEffect
        while (true) {
            now = SystemClock.elapsedRealtime()
            if (now - active.createdAt >= QR_LOGIN_TTL_MS) {
                currentRevoke(active.share)
                stage = QrShareStage.Expired
                break
            }
            delay(1_000L)
        }
    }
    LaunchedEffect(ready) {
        val active = ready ?: return@LaunchedEffect
        delay(4_000L)
        while (stage == active) {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                if (isShareAlive(active.share.username) == false && stage == active) {
                    stage = QrShareStage.Consumed
                    break
                }
            }
            // 前一分钟对方通常正在操作，6 秒确认一次；之后放缓到 15 秒，整个有效期最多约 45 次请求。
            delay(if (SystemClock.elapsedRealtime() - active.createdAt < 60_000L) 6_000L else 15_000L)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            (stage as? QrShareStage.Ready)?.let { currentRevoke(it.share) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = IosTheme.colors.groupedBackground,
        dragHandle = null,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .sheetScrollable()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "✕",
                    color = IosTheme.colors.secondaryLabel,
                    style = IosTheme.type.title3,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                Text(
                    "快捷登录",
                    style = IosTheme.type.headline,
                    fontWeight = FontWeight.SemiBold,
                    color = IosTheme.colors.label,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
            }
            when (val current = stage) {
                QrShareStage.Intro -> {
                    Text(
                        "在另一台设备的登录页点「扫码 / 口令登录」，扫描这里生成的二维码或粘贴口令，即可登录当前账号 @$username，无需再输入密码和两步验证。",
                        style = IosTheme.type.subheadline,
                        color = IosTheme.colors.label,
                    )
                    QrLoginNotice()
                    QrPrimaryButton("生成登录码") { generate() }
                }
                QrShareStage.Creating -> {
                    Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                        IosActivityIndicator(diameter = 24.dp)
                    }
                }
                is QrShareStage.Ready -> {
                    val remainingMs = (QR_LOGIN_TTL_MS - (now - current.createdAt)).coerceAtLeast(0L)
                    val qr by produceState<ImageBitmap?>(null, current.share.raw) {
                        value = withContext(Dispatchers.Default) { renderQrBitmap(current.share.raw, 720) }
                    }
                    Box(
                        Modifier
                            .size(240.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .padding(12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val image = qr
                        if (image != null) {
                            Image(bitmap = image, contentDescription = "登录二维码", modifier = Modifier.fillMaxWidth())
                        } else {
                            IosActivityIndicator(diameter = 22.dp)
                        }
                    }
                    Text(
                        "%d:%02d 后失效 · 等待另一台设备扫码…".format(remainingMs / 60_000L, (remainingMs / 1_000L) % 60L),
                        style = IosTheme.type.footnote,
                        color = IosTheme.colors.secondaryLabel,
                    )
                    QrPrimaryButton("复制登录口令") {
                        clipboard.setText(AnnotatedString(current.share.raw))
                        Toast.makeText(context, "已复制登录口令，请只粘贴到自己的设备", Toast.LENGTH_SHORT).show()
                    }
                    QrLoginNotice()
                }
                QrShareStage.Consumed -> {
                    Text("✓", fontSize = 44.sp, color = Color(0xFF34C759))
                    Text("另一台设备已登录成功", style = IosTheme.type.body, fontWeight = FontWeight.SemiBold, color = IosTheme.colors.label)
                    Text("登录码已自动作废。", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
                    QrPrimaryButton("完成", onClick = onDismiss)
                }
                QrShareStage.Expired -> {
                    Text("登录码已过期并作废", style = IosTheme.type.body, fontWeight = FontWeight.SemiBold, color = IosTheme.colors.label)
                    QrPrimaryButton("重新生成") { generate() }
                }
                is QrShareStage.Failed -> {
                    Text(current.message, style = IosTheme.type.subheadline, color = IosTheme.colors.destructive, textAlign = TextAlign.Center)
                    QrPrimaryButton("重试") { generate() }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun QrLoginNotice() {
    Text(
        "登录码 10 分钟内有效、只能使用一次，对方登录后自动作废；关闭本页也会立即作废。它等同于你的登录凭据，请勿截图外传或发给他人。",
        style = IosTheme.type.caption,
        color = Color(0xFFFF9500),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x1AFF9500))
            .padding(10.dp),
    )
}

@Composable
private fun QrPrimaryButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (enabled) IosTheme.colors.accent else IosTheme.colors.accent.copy(alpha = 0.35f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = IosTheme.type.body, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}

@Composable
private fun QrSecondaryButton(text: String, subtitle: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(IosTheme.colors.card)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(text, style = IosTheme.type.body, fontWeight = FontWeight.Medium, color = IosTheme.colors.accent)
        Text(subtitle, style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel, modifier = Modifier.padding(top = 2.dp))
    }
}

/**
 * 待登录端三合一迁入：相机扫码（点击时才申请相机权限）、相册识别二维码截图、粘贴一次性口令。
 * 识别到合法载荷后交给 [onPayload]，由 ViewModel 统一兑换。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrLoginImportSheet(
    onPayload: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var pasted by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var decoding by remember { mutableStateOf(false) }

    fun submit(raw: String?) {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) {
            error = "没有读取到内容"
            return
        }
        if (QrLoginPayload.parse(text) == null) {
            error = "无法识别：请扫描已登录设备「我的 → 快捷登录」生成的二维码，或粘贴完整口令"
            return
        }
        error = null
        onPayload(text)
        onDismiss()
    }

    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let(::submit)
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            scanLauncher.launch(qrScanOptions())
        } else {
            error = "未授予相机权限，可改用相册识别或粘贴口令"
        }
    }
    val pickImageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        decoding = true
        scope.launch {
            val text = withContext(Dispatchers.Default) { decodeQrFromImage(context, uri) }
            decoding = false
            if (text == null) error = "未在图片中识别到二维码，请换一张更清晰的截图" else submit(text)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = IosTheme.colors.groupedBackground,
        dragHandle = null,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .sheetScrollable()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "✕",
                    color = IosTheme.colors.secondaryLabel,
                    style = IosTheme.type.title3,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                Text(
                    "扫码 / 口令登录",
                    style = IosTheme.type.headline,
                    fontWeight = FontWeight.SemiBold,
                    color = IosTheme.colors.label,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
            }
            Text(
                "在已登录的设备上打开「我的 → 快捷登录」生成登录码，然后任选一种方式导入。不会传输密码，本机的安全验证状态也会保留。",
                style = IosTheme.type.footnote,
                color = IosTheme.colors.secondaryLabel,
            )
            QrSecondaryButton("相机扫码", "需要相机权限，仅在点击时申请") {
                error = null
                if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                    scanLauncher.launch(qrScanOptions())
                } else {
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
            }
            QrSecondaryButton("从相册选择二维码截图", "无需相机权限") {
                error = null
                pickImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            Text("粘贴登录口令", style = IosTheme.type.subheadline, fontWeight = FontWeight.Medium, color = IosTheme.colors.label)
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(IosTheme.colors.card)
                    .padding(horizontal = 12.dp, vertical = 11.dp),
            ) {
                if (pasted.isEmpty()) {
                    Text("linuxdo://qr-login?...", style = IosTheme.type.body, color = IosTheme.colors.tertiaryLabel)
                }
                BasicTextField(
                    value = pasted,
                    onValueChange = { pasted = it; error = null },
                    textStyle = IosTheme.type.footnote.copy(color = IosTheme.colors.label),
                    cursorBrush = SolidColor(IosTheme.colors.accent),
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "从剪贴板粘贴",
                    style = IosTheme.type.footnote,
                    color = IosTheme.colors.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            pasted = clipboard.getText()?.text.orEmpty()
                            error = null
                        }
                        .padding(vertical = 4.dp),
                )
                Spacer(Modifier.weight(1f))
                if (decoding) {
                    IosActivityIndicator(diameter = 16.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("正在识别图片…", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
                }
            }
            error?.let { Text(it, style = IosTheme.type.footnote, color = IosTheme.colors.destructive) }
            QrPrimaryButton("使用口令登录", enabled = pasted.isNotBlank() && !decoding) { submit(pasted) }
            Spacer(Modifier.height(8.dp))
        }
    }
}

private fun qrScanOptions(): ScanOptions = ScanOptions()
    .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
    .setPrompt("扫描已登录设备上的登录码")
    .setBeepEnabled(false)
    .setOrientationLocked(false)

private fun renderQrBitmap(content: String, size: Int): ImageBitmap {
    val hints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.MARGIN to 1,
        EncodeHintType.CHARACTER_SET to "UTF-8",
    )
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints)
    val width = matrix.width
    val height = matrix.height
    val pixels = IntArray(width * height)
    for (y in 0 until height) {
        val offset = y * width
        for (x in 0 until width) {
            pixels[offset + x] = if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** 从相册图片识别二维码：缩到最长边 1600px 后依次尝试常规、反色（深色截图）与全局直方图二值化。 */
private fun decodeQrFromImage(context: Context, uri: Uri): String? {
    val bitmap = loadSoftwareBitmap(context, uri, maxSide = 1600) ?: return null
    return try {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val source = RGBLuminanceSource(width, height, pixels)
        val hints = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.CHARACTER_SET to "UTF-8",
        )
        val candidates = listOf(
            { BinaryBitmap(HybridBinarizer(source)) },
            { BinaryBitmap(HybridBinarizer(source.invert())) },
            { BinaryBitmap(GlobalHistogramBinarizer(source)) },
        )
        candidates.firstNotNullOfOrNull { build ->
            runCatching { QRCodeReader().decode(build(), hints).text }.getOrNull()
        }
    } finally {
        bitmap.recycle()
    }
}

private fun loadSoftwareBitmap(context: Context, uri: Uri, maxSide: Int): Bitmap? = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            // getPixels 需要软件位图；同时按比例缩小，避免大图占用过多内存。
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > maxSide) {
                val scale = maxSide.toFloat() / longest
                decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
            }
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }
}.getOrNull()
