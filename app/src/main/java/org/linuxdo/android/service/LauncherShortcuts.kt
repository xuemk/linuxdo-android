package org.linuxdo.android.service

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import org.linuxdo.android.MainActivity
import org.linuxdo.android.data.LauncherShortcutAction

/**
 * 桌面图标长按快捷菜单同步：按用户排序把前 [LauncherShortcutAction.LAUNCHER_VISIBLE_LIMIT] 项写成动态快捷方式。
 *
 * 快捷方式只携带动作 id，点击后由 MainActivity 交给 ViewModel 单次消费；
 * 不在这里做任何网络请求，图标在本地绘制，不新增资源文件。
 */
object LauncherShortcuts {
    const val EXTRA_ACTION = "app_shortcut_action"
    private const val SHORTCUT_ID_PREFIX = "launcher_"

    /** 签名包含图标版本，图标样式调整后升级版本号即可在下次启动时刷新。 */
    private const val ICON_VERSION = 1

    fun signatureOf(actions: List<LauncherShortcutAction>): String =
        "v$ICON_VERSION:" + actions.take(LauncherShortcutAction.LAUNCHER_VISIBLE_LIMIT).joinToString(",") { it.id }

    /**
     * 同步到系统桌面，返回实际写入的条数；桌面不支持或系统拒绝时返回 null，调用方据此决定是否记录签名。
     * ShortcutManager 调用是跨进程 IPC，应在后台线程执行。
     */
    fun sync(context: Context, actions: List<LauncherShortcutAction>): Int? = runCatching {
        val appContext = context.applicationContext
        val systemLimit = ShortcutManagerCompat.getMaxShortcutCountPerActivity(appContext).takeIf { it > 0 }
            ?: LauncherShortcutAction.LAUNCHER_VISIBLE_LIMIT
        val visible = actions.distinct().take(minOf(LauncherShortcutAction.LAUNCHER_VISIBLE_LIMIT, systemLimit))
        if (visible.isEmpty()) {
            ShortcutManagerCompat.removeAllDynamicShortcuts(appContext)
            return@runCatching 0
        }
        val shortcuts = visible.mapIndexed { rank, action -> buildShortcut(appContext, action, rank) }
        if (!ShortcutManagerCompat.setDynamicShortcuts(appContext, shortcuts)) return@runCatching null
        shortcuts.size
    }.getOrNull()

    /** 从启动 Intent 中取出快捷动作；调用方负责随后 removeExtra，避免重建时重复跳转。 */
    fun actionFrom(intent: Intent?): LauncherShortcutAction? =
        intent?.getStringExtra(EXTRA_ACTION)?.let(LauncherShortcutAction::fromId)

    private fun buildShortcut(context: Context, action: LauncherShortcutAction, rank: Int): ShortcutInfoCompat {
        val intent = Intent(context, MainActivity::class.java).apply {
            this.action = Intent.ACTION_VIEW
            putExtra(EXTRA_ACTION, action.id)
        }
        return ShortcutInfoCompat.Builder(context, SHORTCUT_ID_PREFIX + action.id)
            .setShortLabel(action.shortLabel)
            .setLongLabel(action.title)
            .setIcon(IconCompat.createWithAdaptiveBitmap(drawIcon(context, action)))
            .setIntent(intent)
            .setRank(rank)
            .build()
    }

    /** 自适应图标：108dp 画布，图形落在中心 66dp 安全区内，四周铺满浅色底以适配各家桌面的遮罩形状。 */
    private fun drawIcon(context: Context, action: LauncherShortcutAction): Bitmap {
        val density = context.resources.displayMetrics.density
        val size = (108 * density).toInt().coerceIn(108, 432)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val (background, glyph) = iconStyle(action)
        canvas.drawColor(background)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = size * 0.36f
            typeface = Typeface.DEFAULT_BOLD
        }
        val baseline = size / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(glyph, size / 2f, baseline, paint)
        return bitmap
    }

    /** 图标底色（ARGB）与图形；设置页预览复用同一份，保证与桌面显示一致。 */
    fun iconStyle(action: LauncherShortcutAction): Pair<Int, String> = when (action) {
        LauncherShortcutAction.WelfareCategory -> 0xFFFFF1E0.toInt() to "🎁"
        LauncherShortcutAction.LdcStore -> 0xFFFFF4D6.toInt() to "🛒"
        LauncherShortcutAction.Connect -> 0xFFE3F0FF.toInt() to "📈"
        LauncherShortcutAction.CreateTopic -> 0xFFFFE8E3.toInt() to "✏️"
        LauncherShortcutAction.ClearCache -> 0xFFFFF4E5.toInt() to "🧹"
        LauncherShortcutAction.Sort -> 0xFFE3F2FD.toInt() to "↕️"
        LauncherShortcutAction.Bookmarks -> 0xFFFFF7DB.toInt() to "⭐"
        LauncherShortcutAction.Following -> 0xFFE6EEFF.toInt() to "👥"
        LauncherShortcutAction.Likes -> 0xFFFFE6E7.toInt() to "❤️"
        LauncherShortcutAction.Replies -> 0xFFDFF7F2.toInt() to "💬"
        LauncherShortcutAction.History -> 0xFFEFE7FA.toInt() to "🕘"
        LauncherShortcutAction.Chat -> 0xFFFDE4EE.toInt() to "💭"
        LauncherShortcutAction.Drafts -> 0xFFF3E5F5.toInt() to "📝"
        LauncherShortcutAction.Search -> 0xFFE0F2F1.toInt() to "🔍"
        LauncherShortcutAction.Categories -> 0xFFE1F5FE.toInt() to "🗂️"
        LauncherShortcutAction.Apps -> 0xFFE2F7EA.toInt() to "🧩"
        LauncherShortcutAction.LdcMail -> 0xFFE3EEFF.toInt() to "✉️"
        LauncherShortcutAction.PendingPosts -> 0xFFFFF3E0.toInt() to "⏳"
        LauncherShortcutAction.ExportDiagnostics -> 0xFFE8F8F5.toInt() to "🩺"
    }
}
