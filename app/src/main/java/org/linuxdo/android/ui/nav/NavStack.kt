package org.linuxdo.android.ui.nav

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import org.linuxdo.android.R
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.listSaver
import java.io.Serializable

/** 第一期的全部路由。密封类便于后续从 URL 解析(通知跳转、深链)时集中扩展。 */
sealed interface Route : Serializable {
    data object TopicList : Route
    data class TopicDetail(
        val topicId: Long,
        val title: String,
        val postNumber: Int? = null,
        val savedPosition: org.linuxdo.android.data.TopicReadingPosition? = null,
    ) : Route
    data object CategoryList : Route
    data class CategoryTopics(val categoryId: Int, val slug: String, val name: String) : Route
    data class TagTopics(val tag: String) : Route
    data object Search : Route
    data object Profile : Route
    data object Diagnostics : Route
    data object Settings : Route
    data class SettingsDetail(val page: SettingsPage) : Route
    data object Notifications : Route
    data class UserTopics(val username: String, val title: String, val isBookmark: Boolean = false) : Route
    data class UserReplies(val username: String, val title: String = "我的回复", val filter: String = "5") : Route
    data object Drafts : Route
    data object PendingPosts : Route
    data object InviteLinks : Route
    data object BrowsingHistory : Route
    data object Chat : Route
    data class ChatRoom(val channelId: Long, val title: String) : Route
    data class FollowList(val username: String) : Route
    data object Blacklist : Route
    data class UserProfile(
        val username: String,
        val initialAvatarUrl: String? = null,
        val initialStaticAvatarUrl: String? = null,
    ) : Route
}

/** 设置的二级子页。标题同时用作首页品目名与子页导航栏标题。 */
enum class SettingsPage(@StringRes val titleRes: Int) {
    Appearance(R.string.settings_page_appearance),
    Reading(R.string.settings_page_reading),
    FloatingBall(R.string.settings_page_floating_ball),
    LauncherShortcuts(R.string.settings_page_launcher_shortcuts),
    Notifications(R.string.settings_page_notifications),
    Network(R.string.settings_page_network),
}

enum class Pane { Primary, Secondary }

/**
 * 宽屏分栏时同一个导航栈的两个视图：左栏是第一个话题详情之前的页面，右栏是从它开始的页面。
 *
 * 单栏时 Primary 视图与 [NavStack] 行为完全一致。页面代码只通过它导航，同一份路由代码放在任一栏都能正确压栈与返回：
 * 左栏打开话题会替换右栏内容，打开其他页面留在左栏；右栏里的跳转留在右栏。
 * 折叠屏开合只是重新划分同一组条目，不搬动、不重建页面。
 */
class PaneNavigator(private val stack: NavStack, val pane: Pane, private val split: Boolean) {
    private val splitIndex: Int get() = splitIndexOf(stack.entries, split)

    val entries: List<NavEntry>
        get() = when {
            !split -> if (pane == Pane.Primary) stack.entries else emptyList()
            pane == Pane.Primary -> stack.entries.take(splitIndex)
            else -> stack.entries.drop(splitIndex)
        }

    val current: Route get() = entries.lastOrNull()?.route ?: stack.current

    val canPop: Boolean
        get() = when {
            !split -> pane == Pane.Primary && stack.canPop
            pane == Pane.Primary -> splitIndex > 1
            else -> splitIndex < stack.entries.size
        }

    fun push(route: Route) {
        if (!split || pane == Pane.Secondary) {
            stack.push(route)
            return
        }
        val index = splitIndex
        if (route is Route.TopicDetail) {
            val detail = stack.entries.drop(index)
            val showing = detail.singleOrNull()?.route as? Route.TopicDetail
            // 重复点击右栏正在阅读的话题不重建页面，保留阅读位置。
            if (showing?.topicId == route.topicId && route.postNumber == null) return
            stack.replaceFrom(index, route)
        } else {
            stack.insertAt(index, route)
        }
    }

    fun pop(): Boolean {
        if (!split) return pane == Pane.Primary && stack.pop()
        val index = splitIndex
        return when (pane) {
            Pane.Primary -> if (index > 1) { stack.removeAt(index - 1); true } else false
            // 右栏至少有一个话题页，且根页面在左栏，栈深必然大于 1，pop 一定成功；右栏清空后自动收起。
            Pane.Secondary -> index < stack.entries.size && stack.pop()
        }
    }

    fun replaceCurrent(route: Route) {
        if (!split || pane == Pane.Secondary) {
            stack.replaceCurrent(route)
            return
        }
        stack.replaceAt(splitIndex - 1, route)
    }

    companion object {
        /** 第一个话题详情所在下标；不分栏或栈内没有话题详情时返回栈大小（右栏为空）。 */
        fun splitIndexOf(entries: List<NavEntry>, split: Boolean): Int {
            if (!split) return entries.size
            val index = entries.indexOfFirst { it.route is Route.TopicDetail }
            return if (index > 0) index else entries.size
        }
    }
}

/**
 * 栈内条目带稳定 id,而不是用下标做 key —— 同一个路由可能重复入栈(详情跳详情),
 * 且下标会随出栈变化,拿它当 key 会让页面状态(滚动位置)错乱。
 */
data class NavEntry(val id: Long, val route: Route) : Serializable

/**
 * 极简导航栈。没有用 navigation-compose:第一期无深链需求,
 * 而 iOS 边缘滑动返回要求上一页跟随手指位移,自己持有栈才好做这个联动。
 */
class NavStack(root: Route) {
    private var nextId = 1L

    var entries by mutableStateOf(listOf(NavEntry(nextId++, root)))
        private set

    val current: Route get() = entries.last().route

    val canPop: Boolean get() = entries.size > 1

    fun push(route: Route) {
        entries = entries + NavEntry(nextId++, route)
    }

    fun pop(): Boolean {
        if (!canPop) return false
        entries = entries.dropLast(1)
        return true
    }

    fun popToRoot() {
        if (canPop) entries = entries.take(1)
    }

    fun replaceCurrent(route: Route) {
        entries = if (entries.isEmpty()) {
            listOf(NavEntry(nextId++, route))
        } else {
            entries.dropLast(1) + entries.last().copy(route = route)
        }
    }

    fun switchSavedTopic(route: Route.TopicDetail) {
        // 新条目 id 隔离 Compose 保存状态；切换暂存不会无限累积返回栈。
        if (current is Route.TopicDetail) entries = entries.dropLast(1) + NavEntry(nextId++, route)
        else push(route)
    }

    /** 在 [index] 处插入新页面；根页面（下标 0）始终保留在最底层。 */
    fun insertAt(index: Int, route: Route) {
        val at = index.coerceIn(1, entries.size)
        entries = entries.take(at) + NavEntry(nextId++, route) + entries.drop(at)
    }

    fun removeAt(index: Int) {
        if (index in 1 until entries.size) entries = entries.filterIndexed { i, _ -> i != index }
    }

    fun replaceAt(index: Int, route: Route) {
        if (index in entries.indices) entries = entries.mapIndexed { i, entry -> if (i == index) entry.copy(route = route) else entry }
    }

    /** 丢弃 [index] 及其上方的页面，换成一个新页面（分栏时切换右栏话题）。 */
    fun replaceFrom(index: Int, route: Route) {
        val at = index.coerceIn(1, entries.size)
        entries = entries.take(at) + NavEntry(nextId++, route)
    }

    fun updateTopicTitle(topicId: Long, title: String) {
        entries = entries.map { entry ->
            val route = entry.route
            if (route is Route.TopicDetail && route.topicId == topicId) entry.copy(route = route.copy(title = title)) else entry
        }
    }

    companion object {
        val Saver = listSaver<NavStack, NavEntry>(
            save = { it.entries },
            restore = { saved -> NavStack(saved.first().route).apply {
                entries = saved
                nextId = saved.maxOf { it.id } + 1
            } },
        )
    }
}
