package org.linuxdo.android.ui.screen

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.webkit.WebViewAssetLoader
import java.io.ByteArrayInputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import org.linuxdo.android.ui.design.IosActivityIndicator
import org.linuxdo.android.ui.design.IosTheme

/**
 * 帖内 Mermaid 图表卡片：列表里只放轻量的源码预览与入口，不在滚动内容中创建 WebView；
 * 点「查看图表」才在全屏查看器里用离线 WebView 渲染 SVG，长帖多图也不拖慢滚动。
 */
@Composable
internal fun MermaidDiagramCard(source: String, subReply: Boolean = false) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var showViewer by remember(source) { mutableStateOf(false) }
    val diagramType = remember(source) { mermaidDiagramLabel(source) }
    val previewLines = remember(source) {
        source.lineSequence().filter { it.isNotBlank() }.take(MERMAID_PREVIEW_LINES).joinToString("\n")
    }
    val background = if (subReply) IosTheme.colors.card else IosTheme.colors.fieldBackground
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .border(0.5.dp, IosTheme.colors.separator.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("📊", fontSize = 15.sp)
            Spacer(Modifier.width(6.dp))
            Text(
                "Mermaid 图表 · $diagramType",
                style = IosTheme.type.subheadline,
                fontWeight = FontWeight.SemiBold,
                color = IosTheme.colors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                "复制源码",
                style = IosTheme.type.caption,
                color = IosTheme.colors.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        clipboard.setText(AnnotatedString(source))
                        Toast.makeText(context, "已复制图表源码", Toast.LENGTH_SHORT).show()
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
        Text(
            previewLines,
            fontFamily = FontFamily.Monospace,
            style = IosTheme.type.caption,
            color = IosTheme.colors.secondaryLabel,
            maxLines = MERMAID_PREVIEW_LINES,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(IosTheme.colors.accent.copy(alpha = 0.12f))
                .clickable { showViewer = true }
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("查看图表", style = IosTheme.type.subheadline, fontWeight = FontWeight.SemiBold, color = IosTheme.colors.accent)
        }
    }
    if (showViewer) {
        MermaidViewerDialog(source = source, onDismiss = { showViewer = false })
    }
}

private enum class MermaidViewerTab { Diagram, Source }

private sealed interface MermaidRenderState {
    data object Loading : MermaidRenderState
    data object Ready : MermaidRenderState
    data class Failed(val message: String) : MermaidRenderState
}

@Composable
private fun MermaidViewerDialog(source: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val dark = IosTheme.colors.isDark
    val pageBackground = IosTheme.colors.groupedBackground
    var tab by remember { mutableStateOf(MermaidViewerTab.Diagram) }
    var renderState by remember(source) { mutableStateOf<MermaidRenderState>(MermaidRenderState.Loading) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var saving by remember { mutableStateOf(false) }

    // WebView 只在创建时挂一次 JS 接口，桥接对象不能随深浅色切换重建。
    val bridge = remember(source) {
        MermaidBridge(
            onRendered = { renderState = MermaidRenderState.Ready },
            onError = { message ->
                renderState = MermaidRenderState.Failed(message)
                // 语法异常时直接切到源码，保证内容始终可读。
                tab = MermaidViewerTab.Source
            },
            onExported = { base64 ->
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching { saveMermaidPng(context, Base64.decode(base64, Base64.DEFAULT)) }
                    }
                    saving = false
                    Toast.makeText(
                        context,
                        if (result.isSuccess) "图表已保存到相册 Pictures/LinuxDo" else "保存失败：${result.exceptionOrNull()?.message ?: "未知错误"}",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
            onExportFailed = {
                // 画布导出受限时退回截取当前可见区域。
                val view = webView
                if (view == null || view.width <= 0 || view.height <= 0) {
                    saving = false
                    Toast.makeText(context, "保存失败：图表尚未渲染完成", Toast.LENGTH_SHORT).show()
                } else {
                    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                    view.draw(android.graphics.Canvas(bitmap))
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val bytes = java.io.ByteArrayOutputStream().use { out ->
                                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                                    out.toByteArray()
                                }
                                saveMermaidPng(context, bytes)
                            }
                        }
                        bitmap.recycle()
                        saving = false
                        Toast.makeText(
                            context,
                            if (result.isSuccess) "已保存当前可见区域到相册" else "保存失败：${result.exceptionOrNull()?.message ?: "未知错误"}",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            },
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(pageBackground)
                .systemBarsPadding(),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "✕",
                    fontSize = 18.sp,
                    color = IosTheme.colors.label,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
                Row(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    MermaidViewerTab.entries.forEach { item ->
                        val selected = tab == item
                        Text(
                            if (item == MermaidViewerTab.Diagram) "图表" else "源码",
                            style = IosTheme.type.subheadline,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) IosTheme.colors.accent else IosTheme.colors.secondaryLabel,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) IosTheme.colors.accent.copy(alpha = 0.12f) else Color.Transparent)
                                .clickable { tab = item }
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
                Text(
                    "复制",
                    style = IosTheme.type.subheadline,
                    color = IosTheme.colors.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            clipboard.setText(AnnotatedString(source))
                            Toast.makeText(context, "已复制图表源码", Toast.LENGTH_SHORT).show()
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
                val canSave = renderState == MermaidRenderState.Ready && !saving
                Text(
                    if (saving) "保存中" else "保存",
                    style = IosTheme.type.subheadline,
                    color = if (canSave) IosTheme.colors.accent else IosTheme.colors.tertiaryLabel,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = canSave) {
                            val view = webView ?: return@clickable
                            saving = true
                            tab = MermaidViewerTab.Diagram
                            val token = bridge.armExport()
                            view.evaluateJavascript("window.linuxdoExportPng && window.linuxdoExportPng('$token')", null)
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                // WebView 始终保留在组合树里：切到源码再切回不必重新渲染。
                AndroidView(
                    factory = { ctx ->
                        createMermaidWebView(ctx, bridge)?.also { webView = it }
                            ?: android.view.View(ctx).also { bridge.failed("图表渲染组件初始化失败") }
                    },
                    update = { rawView ->
                        val view = rawView as? WebView ?: return@AndroidView
                        // 深浅色切换时按新主题重新渲染一次。
                        val html = buildMermaidHtml(source, dark, pageBackground.toArgb())
                        if (view.tag != html.hashCode()) {
                            if (view.tag != null) renderState = MermaidRenderState.Loading
                            view.tag = html.hashCode()
                            view.setBackgroundColor(pageBackground.toArgb())
                            view.loadDataWithBaseURL(MERMAID_BASE_URL, html, "text/html", "utf-8", null)
                        }
                    },
                    onRelease = { rawView ->
                        val view = rawView as? WebView ?: return@AndroidView
                        webView = null
                        runCatching { view.removeJavascriptInterface(MERMAID_JS_BRIDGE) }
                        destroyWebViewSafely(view)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                if (tab == MermaidViewerTab.Diagram && renderState == MermaidRenderState.Loading) {
                    Column(
                        Modifier.fillMaxSize().background(pageBackground),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        IosActivityIndicator(diameter = 24.dp)
                        Text(
                            "正在本地渲染图表…",
                            style = IosTheme.type.footnote,
                            color = IosTheme.colors.secondaryLabel,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                }
                if (tab == MermaidViewerTab.Source) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .background(pageBackground)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                    ) {
                        (renderState as? MermaidRenderState.Failed)?.let { failed ->
                            Text(
                                "图表无法渲染，已显示源码：${failed.message}",
                                style = IosTheme.type.footnote,
                                color = IosTheme.colors.destructive,
                                modifier = Modifier.padding(bottom = 12.dp),
                            )
                        }
                        SelectionContainer {
                            Text(
                                source,
                                fontFamily = FontFamily.Monospace,
                                style = IosTheme.type.footnote,
                                color = IosTheme.colors.label,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(IosTheme.colors.fieldBackground)
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp),
                            )
                        }
                    }
                }
            }
            if (tab == MermaidViewerTab.Diagram && renderState == MermaidRenderState.Ready) {
                Text(
                    "双指缩放查看细节 · 离线渲染，不访问网络",
                    style = IosTheme.type.caption,
                    color = IosTheme.colors.tertiaryLabel,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { bridge.disarm() }
    }
}

/** JS → Kotlin 回调统一切回主线程；导出结果必须带本次点击生成的口令，页面内容无法自行触发保存。 */
private class MermaidBridge(
    private val onRendered: () -> Unit,
    private val onError: (String) -> Unit,
    private val onExported: (String) -> Unit,
    private val onExportFailed: () -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var exportToken: String? = null
    @Volatile private var active = true

    fun armExport(): String = UUID.randomUUID().toString().replace("-", "").also { exportToken = it }

    fun disarm() {
        active = false
        exportToken = null
    }

    @JavascriptInterface
    fun rendered() {
        if (active) mainHandler.post(onRendered)
    }

    @JavascriptInterface
    fun failed(message: String?) {
        val text = message?.take(300)?.ifBlank { null } ?: "语法错误"
        if (active) mainHandler.post { onError(text) }
    }

    @JavascriptInterface
    fun exported(token: String?, base64Png: String?) {
        if (!active || token == null || token != exportToken || base64Png.isNullOrEmpty()) return
        exportToken = null
        mainHandler.post { onExported(base64Png) }
    }

    @JavascriptInterface
    fun exportFailed(token: String?) {
        if (!active || token == null || token != exportToken) return
        exportToken = null
        mainHandler.post(onExportFailed)
    }
}

/**
 * 受限 WebView：只允许从 APK assets 读取渲染脚本，其余一切请求（含图表内的外链图片）都返回空响应；
 * 禁止文件访问、新窗口与页面跳转。
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
private fun createMermaidWebView(context: Context, bridge: MermaidBridge): WebView? {
    val assetLoader = WebViewAssetLoader.Builder()
        .setDomain(MERMAID_ASSET_DOMAIN)
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
        .build()
    return org.linuxdo.android.net.WebViewSafety.createSafeWebView(context, "Mermaid")?.apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            mediaPlaybackRequiresUserGesture = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        isVerticalScrollBarEnabled = true
        isHorizontalScrollBarEnabled = true
        addJavascriptInterface(bridge, MERMAID_JS_BRIDGE)
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                return assetLoader.shouldInterceptRequest(request.url)
                    ?: WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                (context.applicationContext as? org.linuxdo.android.App)?.container?.diagnostics
                    ?.log("Mermaid WebView渲染进程退出(didCrash=${detail.didCrash()})，已切回源码")
                bridge.failed("图表渲染进程异常退出")
                runCatching { view.removeJavascriptInterface(MERMAID_JS_BRIDGE) }
                destroyWebViewSafely(view)
                return true
            }
        }
    }
}

private fun buildMermaidHtml(source: String, dark: Boolean, backgroundArgb: Int): String {
    // JSON 字符串字面量 + 转义 "</"，源码无法闭合 script 标签注入页面。
    val sourceLiteral = JsonPrimitive(source).toString().replace("</", "<\\/")
    val background = String.format("#%06X", 0xFFFFFF and backgroundArgb)
    val theme = if (dark) "dark" else "default"
    return """
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, minimum-scale=0.2, maximum-scale=10, user-scalable=yes">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src https://$MERMAID_ASSET_DOMAIN 'unsafe-inline' 'unsafe-eval'; style-src 'unsafe-inline'; img-src data:; font-src data:;">
<style>
html, body { margin: 0; padding: 0; background: $background; }
#diagram { padding: 16px; box-sizing: border-box; }
#diagram svg { display: block; margin: 0 auto; max-width: 100%; height: auto; }
</style>
</head>
<body>
<div id="diagram"></div>
<script src="https://$MERMAID_ASSET_DOMAIN/assets/mermaid/mermaid.min.js"></script>
<script>
(function () {
  var bridge = window.$MERMAID_JS_BRIDGE;
  var source = $sourceLiteral;
  function fail(error) {
    var message = (error && (error.message || error.str)) || String(error);
    bridge.failed(String(message));
  }
  if (!window.mermaid) { fail('图表渲染组件加载失败'); return; }
  try {
    mermaid.initialize({
      startOnLoad: false,
      securityLevel: 'strict',
      theme: '$theme',
      htmlLabels: false,
      flowchart: { htmlLabels: false },
      suppressErrorRendering: true,
      fontFamily: 'sans-serif'
    });
  } catch (error) { fail(error); return; }
  Promise.resolve(mermaid.parse(source)).then(function () {
    return mermaid.render('linuxdo-mermaid-' + Date.now(), source);
  }).then(function (result) {
    document.getElementById('diagram').innerHTML = result.svg;
    bridge.rendered();
  }).catch(fail);

  window.linuxdoExportPng = function (token) {
    try {
      var svg = document.querySelector('#diagram svg');
      if (!svg) { bridge.exportFailed(token); return; }
      var box = svg.viewBox && svg.viewBox.baseVal;
      var rect = svg.getBoundingClientRect();
      var width = (box && box.width) || rect.width;
      var height = (box && box.height) || rect.height;
      var scale = Math.max(1, Math.min(3, 4096 / Math.max(width, height)));
      var clone = svg.cloneNode(true);
      clone.setAttribute('width', width);
      clone.setAttribute('height', height);
      clone.style.maxWidth = 'none';
      var xml = new XMLSerializer().serializeToString(clone);
      var image = new Image();
      image.onload = function () {
        try {
          var canvas = document.createElement('canvas');
          canvas.width = Math.ceil(width * scale);
          canvas.height = Math.ceil(height * scale);
          var context = canvas.getContext('2d');
          context.fillStyle = '$background';
          context.fillRect(0, 0, canvas.width, canvas.height);
          context.drawImage(image, 0, 0, canvas.width, canvas.height);
          bridge.exported(token, canvas.toDataURL('image/png').split(',')[1]);
        } catch (error) { bridge.exportFailed(token); }
      };
      image.onerror = function () { bridge.exportFailed(token); };
      image.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(xml);
    } catch (error) { bridge.exportFailed(token); }
  };
})();
</script>
</body>
</html>
""".trimIndent()
}

private fun saveMermaidPng(context: Context, bytes: ByteArray) {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "LINUXDO_mermaid_${System.currentTimeMillis()}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= 29) {
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/LinuxDo")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error("无法创建相册图片")
    try {
        requireNotNull(resolver.openOutputStream(uri)).use { it.write(bytes) }
        if (Build.VERSION.SDK_INT >= 29) {
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        }
    } catch (error: Throwable) {
        resolver.delete(uri, null, null)
        throw error
    }
}

/** 取首个有效行的关键字作为图表类型名，只用于卡片标题展示。 */
private fun mermaidDiagramLabel(source: String): String {
    val lines = source.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("%%") }.toList()
    // 跳过 --- 包裹的 front-matter（title / config）。
    val body = if (lines.firstOrNull() == "---") {
        val end = lines.drop(1).indexOf("---")
        if (end >= 0) lines.drop(end + 2) else lines
    } else {
        lines
    }
    val keyword = body.firstOrNull()?.split(' ', '\t', ';', '{')?.firstOrNull().orEmpty()
    return when (keyword.lowercase()) {
        "graph", "flowchart", "flowchart-elk" -> "流程图"
        "sequencediagram" -> "时序图"
        "classdiagram", "classdiagram-v2" -> "类图"
        "statediagram", "statediagram-v2" -> "状态图"
        "erdiagram" -> "ER 图"
        "gantt" -> "甘特图"
        "pie" -> "饼图"
        "journey" -> "用户旅程"
        "gitgraph" -> "Git 分支图"
        "mindmap" -> "思维导图"
        "timeline" -> "时间线"
        "quadrantchart" -> "象限图"
        "xychart-beta", "xychart" -> "XY 图表"
        "sankey-beta", "sankey" -> "桑基图"
        "block-beta", "block" -> "块图"
        "architecture-beta", "architecture" -> "架构图"
        "requirementdiagram" -> "需求图"
        "c4context", "c4container", "c4component", "c4dynamic", "c4deployment" -> "C4 架构图"
        else -> "图表"
    }
}

private const val MERMAID_PREVIEW_LINES = 6
private const val MERMAID_ASSET_DOMAIN = WebViewAssetLoader.DEFAULT_DOMAIN
private const val MERMAID_BASE_URL = "https://${WebViewAssetLoader.DEFAULT_DOMAIN}/mermaid/"
private const val MERMAID_JS_BRIDGE = "LinuxDoMermaid"
