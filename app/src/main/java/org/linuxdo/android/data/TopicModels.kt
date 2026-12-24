package org.linuxdo.android.data

import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.jsonPrimitive
import androidx.annotation.StringRes
import org.linuxdo.android.Config
import org.linuxdo.android.R
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val MINI_APP_ID = Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")

@Serializable
data class MiniAppEntry(
    val id: String,
    val name: String,
    val iconUrl: String? = null,
    val ratingAverage: Double? = null,
    val ratingCount: Long? = null,
    val usageCount: Long? = null,
) {
    val url: String get() = "${Config.BASE_URL}/apps/$id"

    companion object {
        fun fromJson(data: JsonObject): MiniAppEntry? {
            val id = (data["app_id"] as? JsonPrimitive)?.contentOrNull ?: return null
            val name = (data["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (!MINI_APP_ID.matches(id) || name.isBlank()) return null
            val icon = (data["icon_url"] as? JsonPrimitive)?.contentOrNull?.toHttpUrlOrNull()
                ?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }
            val ratingAvg = (data["rating_average"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
                ?.takeIf { it.isFinite() && it in 0.0..5.0 }
            val ratingCnt = (data["rating_count"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
                ?.takeIf { it >= 0L }
            val usageCnt = (data["usage_count"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
                ?.takeIf { it >= 0L }
            return MiniAppEntry(
                id = id,
                name = name,
                iconUrl = icon?.toString(),
                ratingAverage = ratingAvg,
                ratingCount = ratingCnt,
                usageCount = usageCnt,
            )
        }

        fun idFromUrl(value: String?): String? {
            val url = value?.toHttpUrlOrNull() ?: return null
            if (!url.isHttps || url.host != Config.HOST || url.port != 443 ||
                url.username.isNotEmpty() || url.password.isNotEmpty()) return null
            val path = url.pathSegments.dropLastWhile(String::isEmpty)
            return path.takeIf { it.size >= 2 && (it[0] == "apps" || it[0] == "apps-sandbox") }
                ?.get(1)?.takeIf(MINI_APP_ID::matches)
        }

        fun isSandboxUrl(value: String?): Boolean {
            val url = value?.toHttpUrlOrNull() ?: return false
            if (!url.isHttps || url.host != Config.HOST || url.port != 443 ||
                url.username.isNotEmpty() || url.password.isNotEmpty()) return false
            val path = url.pathSegments.dropLastWhile(String::isEmpty)
            return path.firstOrNull() == "apps-sandbox"
        }
    }
}

enum class MiniAppSort(val apiValue: String, val label: String, val favorite: Boolean = false) {
    Hot("hot", "最热"),
    Latest("latest", "最新上线"),
    Rating("rating", "评分最高"),
    Used("used", "使用最多"),
    Favorites("latest", "已收藏", favorite = true);
}

data class MiniAppDirectoryPage(val apps: List<MiniAppEntry>, val hasMore: Boolean) {
    companion object {
        fun parse(data: JsonObject, page: Int): MiniAppDirectoryPage {
            require(page >= 0 && (data["page"] as? JsonPrimitive)?.intOrNull == page) { "小程序目录页码不匹配" }
            val perPage = (data["per_page"] as? JsonPrimitive)?.intOrNull ?: 0
            val total = (data["total"] as? JsonPrimitive)?.intOrNull ?: -1
            require(perPage > 0 && total >= 0) { "小程序目录分页信息无效" }
            val entries = data["apps"] as? JsonArray ?: error("小程序目录缺少应用列表")
            return MiniAppDirectoryPage(
                entries.mapNotNull { (it as? JsonObject)?.let(MiniAppEntry::fromJson) }.distinctBy { it.id },
                entries.isNotEmpty() && (page + 1L) * perPage < total,
            )
        }
    }
}

@Serializable
data class MiniAppLibraryState(
    val recent: List<MiniAppEntry> = emptyList(),
    val favorites: List<MiniAppEntry> = emptyList(),
) {
    fun visit(app: MiniAppEntry): MiniAppLibraryState = copy(
        recent = (listOf(app) + recent.filterNot { it.id == app.id }).take(40),
        favorites = favorites.map { if (it.id == app.id) app else it },
    )

    fun addFavorite(app: MiniAppEntry): MiniAppLibraryState = copy(
        favorites = if (favorites.any { it.id == app.id }) {
            favorites.map { if (it.id == app.id) app else it }
        } else {
            favorites + app
        },
    )

    fun removeFavorite(id: String): MiniAppLibraryState = copy(
        favorites = favorites.filterNot { it.id == id },
    )

    fun removeRecent(id: String): MiniAppLibraryState = copy(
        recent = recent.filterNot { it.id == id },
    )

    fun toggleFavorite(app: MiniAppEntry): MiniAppLibraryState = copy(
        favorites = if (favorites.any { it.id == app.id }) favorites.filterNot { it.id == app.id }
            else favorites + app,
    )

    fun moveRecent(id: String, offset: Int): MiniAppLibraryState {
        val from = recent.indexOfFirst { it.id == id }
        if (from < 0) return this
        val target = (from.toLong() + offset).coerceIn(0L, recent.lastIndex.toLong()).toInt()
        if (target == from) return this
        return copy(recent = recent.toMutableList().apply { add(target, removeAt(from)) })
    }

    fun reorderRecent(fromIndex: Int, toIndex: Int): MiniAppLibraryState {
        if (fromIndex !in recent.indices || toIndex !in recent.indices || fromIndex == toIndex) return this
        return copy(recent = recent.toMutableList().apply { add(toIndex, removeAt(fromIndex)) })
    }

    fun moveFavorite(id: String, offset: Int): MiniAppLibraryState {
        val from = favorites.indexOfFirst { it.id == id }
        if (from < 0) return this
        val target = (from.toLong() + offset).coerceIn(0L, favorites.lastIndex.toLong()).toInt()
        if (target == from) return this
        return copy(favorites = favorites.toMutableList().apply { add(target, removeAt(from)) })
    }

    fun reorderFavorite(fromIndex: Int, toIndex: Int): MiniAppLibraryState {
        if (fromIndex !in favorites.indices || toIndex !in favorites.indices || fromIndex == toIndex) return this
        return copy(favorites = favorites.toMutableList().apply { add(toIndex, removeAt(fromIndex)) })
    }

    fun updateEntry(app: MiniAppEntry): MiniAppLibraryState = copy(
        recent = recent.map { if (it.id == app.id) app else it },
        favorites = favorites.map { if (it.id == app.id) app else it },
    )
}

/** 首页顶部支持切换的 4 个 Feed 类别。默认是 Latest。 */
enum class HomeFeedType(@StringRes val labelRes: Int, val apiPath: String) {
    Latest(R.string.feed_latest, "/latest.json"),
    Unread(R.string.feed_unread, "/unseen.json"),
    Hot(R.string.feed_hot, "/hot.json"),
    Posted(R.string.feed_my_posts, "/posted.json");

    companion object {
        fun fromName(name: String?): HomeFeedType =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: Latest
    }
}

/** 话题列表排序方式，与 Discourse API 参数及 FluxDO 对齐。 */
enum class TopicSortOrder(@StringRes val labelRes: Int, val apiValue: String?) {
    Default(R.string.sort_default, null),
    Activity(R.string.sort_activity, "activity"),
    Created(R.string.sort_created, "created"),
    Likes(R.string.sort_likes, "likes"),
    Views(R.string.sort_views, "views"),
    Posts(R.string.sort_posts, "posts"),
    Posters(R.string.sort_posters, "posters");

    companion object {
        fun fromName(name: String?): TopicSortOrder =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: Default
    }
}

/** 辅助悬浮球支持的快捷动作类型。最多配置 8 项，用户可调整顺序与开启状态。 */
enum class FloatingAction(
    val id: String,
    val title: String,
    val shortLabel: String,
    val description: String,
) {
    CreateTopic("create_topic", "发帖", "发帖", "快速发布新话题"),
    Bookmarks("bookmarks", "我的收藏", "收藏", "查看我收藏的话题"),
    Following("following", "我的关注", "关注", "查看关注的用户与话题"),
    Likes("likes", "点赞", "点赞", "查看我的点赞与获赞"),
    Replies("replies", "回帖", "回帖", "查看我发表的回复"),
    Connect("connect", "等级积分", "等级积分", "查看升级进度与我的积分"),
    History("history", "历史", "历史", "查看阅读历史记录"),
    Chat("chat", "聊天", "聊天", "进入实时聊天室"),
    Sort("sort", "排序", "排序", "切换话题列表排序"),
    Drafts("drafts", "草稿", "草稿", "查看与编辑草稿"),
    Search("search", "搜索", "搜索", "全站快捷搜索"),
    Categories("categories", "分类", "分类", "浏览全部话题分类"),
    Apps("apps", "应用广场", "应用", "进入 L 站应用广场小程序"),
    LdcStore("ldc_store", "LDCstore", "商店", "打开 LDCstore 商店"),
    LdcMail("ldc_mail", "专属邮箱", "邮箱", "打开 L 站 H5 邮箱");

    companion object {
        const val MAX_ACTIONS = 5
        val DEFAULT_ACTIONS = listOf(CreateTopic, Bookmarks, History, Following, Sort)
        private const val OLD_DEFAULT_SERIALIZED_2 = "create_topic,bookmarks,following,likes,replies"
        private const val OLD_DEFAULT_SERIALIZED = "create_topic,sort,drafts,search,categories"

        fun fromId(id: String?): FloatingAction? =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) || it.name.equals(id, ignoreCase = true) }

        fun parseActions(serialized: String?): List<FloatingAction> {
            if (serialized.isNullOrBlank() || serialized == OLD_DEFAULT_SERIALIZED || serialized == OLD_DEFAULT_SERIALIZED_2) return DEFAULT_ACTIONS
            val list = serialized.split(",")
                .mapNotNull { fromId(it.trim()) }
                .distinct()
            return if (list.isEmpty()) DEFAULT_ACTIONS else list.take(MAX_ACTIONS)
        }

        fun serializeActions(actions: List<FloatingAction>): String =
            actions.distinct().take(MAX_ACTIONS).joinToString(",") { it.id }
    }
}

/**
 * 桌面图标长按快捷菜单的可选动作。与悬浮球重叠的条目通过 [floatingAction] 关联同一个动作定义，
 * 用户可勾选多项并排序，但系统桌面只展示排在最前的 [LAUNCHER_VISIBLE_LIMIT] 项。
 */
enum class LauncherShortcutAction(
    val id: String,
    val title: String,
    val shortLabel: String,
    val description: String,
    val requiresLogin: Boolean,
    val floatingAction: FloatingAction? = null,
) {
    WelfareCategory("welfare_category", "福利羊毛", "福利羊毛", "直达福利羊毛分类话题", requiresLogin = false),
    LdcStore("ldc_store", "LDC 商店", "LDC商店", "打开 LDCstore 商店", requiresLogin = false, floatingAction = FloatingAction.LdcStore),
    Connect("connect", "等级和积分", "等级积分", "查看升级进度与我的积分", requiresLogin = true, floatingAction = FloatingAction.Connect),
    CreateTopic("create_topic", "发帖", "发帖", "快速发布新话题", requiresLogin = true, floatingAction = FloatingAction.CreateTopic),
    ClearCache("clear_cache", "清理缓存", "清理缓存", "停止播放并清理图片、视频与网络临时缓存", requiresLogin = false),
    Sort("sort", "话题排序", "话题排序", "回到首页并打开排序面板", requiresLogin = false, floatingAction = FloatingAction.Sort),
    Bookmarks("bookmarks", "我的收藏", "收藏", "查看我收藏的话题", requiresLogin = true, floatingAction = FloatingAction.Bookmarks),
    Following("following", "我的关注", "关注", "查看关注的用户", requiresLogin = true, floatingAction = FloatingAction.Following),
    Likes("likes", "我的点赞", "点赞", "查看我的点赞", requiresLogin = true, floatingAction = FloatingAction.Likes),
    Replies("replies", "我的回帖", "回帖", "查看我发表的回复", requiresLogin = true, floatingAction = FloatingAction.Replies),
    History("history", "浏览历史", "历史", "查看阅读历史记录", requiresLogin = false, floatingAction = FloatingAction.History),
    Chat("chat", "实时聊天", "聊天", "进入实时聊天室", requiresLogin = true, floatingAction = FloatingAction.Chat),
    Drafts("drafts", "草稿箱", "草稿", "查看与编辑草稿", requiresLogin = true, floatingAction = FloatingAction.Drafts),
    Search("search", "全站搜索", "搜索", "打开发现页搜索", requiresLogin = false, floatingAction = FloatingAction.Search),
    Categories("categories", "全部分类", "分类", "浏览全部话题分类", requiresLogin = false, floatingAction = FloatingAction.Categories),
    Apps("apps", "应用广场", "应用广场", "进入 L 站应用广场", requiresLogin = false, floatingAction = FloatingAction.Apps),
    LdcMail("ldc_mail", "专属邮箱", "邮箱", "打开 L 站 H5 邮箱", requiresLogin = true, floatingAction = FloatingAction.LdcMail),
    PendingPosts("pending_posts", "待审内容", "待审", "查看等待审核的帖子", requiresLogin = true),
    ExportDiagnostics("export_diagnostics", "导出诊断日志", "导出日志", "打包脱敏诊断日志并分享或保存", requiresLogin = false);

    companion object {
        /** 主流桌面长按面板稳定展示的条数；超出部分系统不显示，设置页会明确标出。 */
        const val LAUNCHER_VISIBLE_LIMIT = 4
        val DEFAULT_ACTIONS = listOf(WelfareCategory, LdcStore, Connect, CreateTopic)

        fun fromId(id: String?): LauncherShortcutAction? =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) || it.name.equals(id, ignoreCase = true) }

        /** null 表示从未配置（用默认 4 项）；空串表示用户主动关闭了全部快捷方式。 */
        fun parseActions(serialized: String?): List<LauncherShortcutAction> {
            if (serialized == null) return DEFAULT_ACTIONS
            return serialized.split(",").mapNotNull { fromId(it.trim()) }.distinct()
        }

        fun serializeActions(actions: List<LauncherShortcutAction>): String =
            actions.distinct().joinToString(",") { it.id }
    }
}

/** 用户在社区的回复历史数据项。 */
data class UserReplyItem(
    val id: String,
    val topicId: Long,
    val postNumber: Int?,
    val title: String,
    val categoryId: Long?,
    val categoryName: String?,
    val categoryColor: String?,
    val createdAt: String?,
    val commentExcerpt: String,
    val username: String,
    val avatarUrl: String?,
)

data class UserRepliesUiState(
    val items: List<UserReplyItem> = emptyList(),
    val loading: Boolean = false,
    val initialLoading: Boolean = true,
    val hasMore: Boolean = false,
    val cursor: Int = 0,
    val error: String? = null,
)

/**
 * linux.do 的 tags 下发的是对象数组(`[{"id":444,"name":"人工智能"}]`),
 * 而原版 Discourse 多数端点给的是字符串数组。两种都要能解析,否则整个列表会解析失败。
 */
object TagNameSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("TopicTagName", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String {
        val element = (decoder as JsonDecoder).decodeJsonElement()
        return when (element) {
            is JsonPrimitive -> element.content
            is JsonObject -> element["name"]?.jsonPrimitive?.content.orEmpty()
            else -> ""
        }
    }

    override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)
}

object FlexibleStringSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleString", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String {
        val element = (decoder as JsonDecoder).decodeJsonElement()
        return when (element) {
            is JsonPrimitive -> element.content
            else -> element.toString().trim('"')
        }
    }

    override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)
}

@Serializable
data class DiscourseTag(
    @Serializable(with = FlexibleStringSerializer::class) val id: String = "",
    val name: String = "",
    val text: String = "",
    val count: Int = 0,
    @SerialName("topic_count") val topicCount: Int = 0,
    @SerialName("staff_topic_count") val staffTopicCount: Int = 0,
    @SerialName("pm_count") val pmCount: Int = 0,
    val description: String? = null,
) {
    val displayName: String
        get() = name.ifBlank { text.ifBlank { id } }

    val effectiveCount: Int
        get() = maxOf(count, topicCount, staffTopicCount)
}

@Serializable
data class DiscourseTagGroupItem(
    @Serializable(with = FlexibleStringSerializer::class) val id: String = "",
    val name: String = "",
    val tags: List<DiscourseTag> = emptyList(),
)

@Serializable
data class DiscourseCategoryTagsItem(
    @Serializable(with = FlexibleStringSerializer::class) val id: String = "",
    val tags: List<DiscourseTag> = emptyList(),
)

@Serializable
data class DiscourseTagsExtras(
    @SerialName("tag_groups") val tagGroups: List<DiscourseTagGroupItem> = emptyList(),
    val categories: List<DiscourseCategoryTagsItem> = emptyList(),
)

@Serializable
data class DiscourseTagsResponse(
    val tags: List<DiscourseTag> = emptyList(),
    val extras: DiscourseTagsExtras? = null,
) {
    /**
     * 对齐 FluxDO (getSiteTagGroups)：
     * 开启 tags_listed_by_group 的站点（如 Linux.do）大部分核心标签位于 extras.tag_groups（及 extras.categories）中，
     * 顶层 tags 仅存放未归入分组的兜底标签。汇总全部分组、分类及顶层标签，合并真实话题数并按话题数倒序排序。
     */
    fun allTagsSorted(): List<DiscourseTag> {
        val merged = linkedMapOf<String, DiscourseTag>()

        fun upsertGlobal(tag: DiscourseTag) {
            val key = tag.displayName.trim()
            if (key.isEmpty()) return
            val normalizedCount = tag.effectiveCount
            val existing = merged[key]
            if (existing == null) {
                merged[key] = tag.copy(
                    name = tag.name.ifBlank { key },
                    text = tag.text.ifBlank { key },
                    count = normalizedCount,
                )
            } else {
                merged[key] = existing.copy(
                    count = maxOf(existing.count, normalizedCount),
                    description = existing.description ?: tag.description,
                )
            }
        }

        // 1. 优先解析 extras.tag_groups（与 FluxDO 顺序一致）
        extras?.tagGroups?.forEach { group ->
            group.tags.forEach(::upsertGlobal)
        }

        // 2. 解析顶层未分组标签 tags
        tags.forEach(::upsertGlobal)

        // 3. 解析 extras.categories（分类限定标签，同一标签跨多个分类时累加分类内计数并与全局计数取最大值）
        val categorySums = linkedMapOf<String, Int>()
        extras?.categories?.forEach { categoryGroup ->
            val seenInCategory = hashSetOf<String>()
            categoryGroup.tags.forEach { tag ->
                val key = tag.displayName.trim()
                if (key.isNotEmpty() && seenInCategory.add(key)) {
                    val c = tag.effectiveCount
                    categorySums[key] = (categorySums[key] ?: 0) + c
                    if (key !in merged) {
                        merged[key] = tag.copy(
                            name = tag.name.ifBlank { key },
                            text = tag.text.ifBlank { key },
                            count = c,
                        )
                    }
                }
            }
        }
        categorySums.forEach { (key, sumCount) ->
            val existing = merged[key] ?: return@forEach
            if (sumCount > existing.count) {
                merged[key] = existing.copy(count = sumCount)
            }
        }

        return merged.values.sortedWith(
            compareByDescending<DiscourseTag> { it.count }
                .thenBy { it.displayName.lowercase() }
        )
    }
}

@Serializable
data class Topic(
    val id: Long,
    val title: String,
    val slug: String? = null,
    @SerialName("posts_count") val postsCount: Int = 0,
    @SerialName("reply_count") val replyCount: Int = 0,
    @SerialName("last_read_post_number") val lastReadPostNumber: Int? = null,
    val views: Int = 0,
    @SerialName("like_count") val likeCount: Int = 0,
    @SerialName("category_id") val categoryId: Int? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("last_posted_at") val lastPostedAt: String? = null,
    @SerialName("bumped_at") val bumpedAt: String? = null,
    val pinned: Boolean = false,
    val closed: Boolean = false,
    val unseen: Boolean = false,
    val excerpt: String? = null,
    @SerialName("image_url") val imageUrl: String? = null,
    val thumbnails: List<TopicThumbnail>? = null,
    val tags: List<@Serializable(with = TagNameSerializer::class) String> = emptyList(),
    @SerialName("last_poster_username") val lastPosterUsername: String? = null,
    val posters: List<Poster> = emptyList(),
    @SerialName("notification_level") val notificationLevel: Int? = null,
    @SerialName("highest_post_number") val highestPostNumber: Int? = null,
) {
    /**
     * 列表要显示的"总回复数",口径与网页端一致。
     *
     * reply_count 只统计挂在楼层下的直接回复(楼中楼),直接回复整个话题的楼层压根不计入,
     * 所以热门帖常出现"列表显示 3 回复、点进去有 80 楼"。posts_count 含 1 楼主贴,减 1 才是回复数;
     * 取两者较大值兜住个别端点不下发 posts_count 的情况。
     */
    val totalReplies: Int get() = (postsCount - 1).coerceAtLeast(replyCount).coerceAtLeast(0)
}

/** Discourse 列表接口随话题下发的服务端缩略图。 */
@Serializable
data class TopicThumbnail(
    @SerialName("max_width") val maxWidth: Int? = null,
    @SerialName("max_height") val maxHeight: Int? = null,
    val width: Int? = null,
    val height: Int? = null,
    val url: String? = null,
)

/**
 * 选取列表所需的服务端派生缩略图，避免将 `/original/` 原图作为常规列表资源。
 * 只有服务端没下发派生图时，才回退到原图 URL。
 */
fun Topic.thumbnailUrlForList(targetWidth: Int = 400): String? {
    val valid = thumbnails.orEmpty().mapNotNull { thumbnail ->
        val url = normalizeTopicImageUrl(thumbnail.url) ?: return@mapNotNull null
        val width = thumbnail.maxWidth ?: thumbnail.width
        ThumbnailCandidate(
            url = url,
            width = width,
            isDerived = thumbnail.maxWidth != null,
        )
    }
    val derived = valid.filter { it.isDerived && it.width != null }
    val candidates = if (derived.isNotEmpty()) derived else valid.filter { it.width != null }
    val selected = candidates.minByOrNull { candidate ->
        kotlin.math.abs(candidate.width!! - targetWidth)
    }
    return selected?.url ?: normalizeTopicImageUrl(imageUrl)
}

/** 仅用于缩略图拉取失败时的最后回退，正常列表路径优先 [thumbnailUrlForList]。 */
fun Topic.originalImageUrl(): String? = normalizeTopicImageUrl(imageUrl)

private val SENSITIVE_COVER_KEYWORDS = listOf(
    "nsfw", "r18", "18+", "慎点", "慎入", "重口", "剧透", "spoiler", "福利图", "擦边", "社死", "高能慎入", "密集恐惧",
)

/** 零请求未读兜底：按标题与标签判断列表封面是否默认套用磨玻璃保护。 */
fun Topic.hasSensitiveCoverKeyword(): Boolean {
    val haystack = buildString {
        append(title.lowercase())
        if (tags.isNotEmpty()) {
            append(' ')
            tags.forEach { tag -> append(tag.lowercase()).append(' ') }
        }
    }
    return SENSITIVE_COVER_KEYWORDS.any { keyword -> haystack.contains(keyword) }
}

private data class ThumbnailCandidate(
    val url: String,
    val width: Int?,
    val isDerived: Boolean,
)

private fun normalizeTopicImageUrl(rawUrl: String?): String? {
    val url = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val resolved = when {
        url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true) -> url
        url.startsWith("//") -> "https:$url"
        url.startsWith("/") -> url
        else -> "/$url"
    }
    return Config.resolveUrlWithCdn(resolved)
}

@Serializable
data class Poster(
    @SerialName("user_id") val userId: Long? = null,
    val description: String? = null,
    val user: DiscourseUser? = null,
)

@Serializable
data class DiscourseUser(
    val id: Long = 0L,
    val username: String = "",
    val name: String? = null,
    @SerialName("avatar_template") val avatarTemplate: String? = null,
    @SerialName("animated_avatar") val animatedAvatar: String? = null,
    /** 信任等级(Lv0~Lv4)。列表接口在 users[] 里下发,话题详情的楼层里没有。 */
    @SerialName("trust_level") val trustLevel: Int? = null,
    /** 网页端个人偏好「启用签名」(discourse-signatures see_signatures)，默认关闭。 */
    @SerialName("see_signatures") val seeSignatures: Boolean? = null,
    @SerialName("gamification_score") val gamificationScore: Int? = null,
)

@Serializable
data class Category(
    val id: Int,
    val name: String,
    val slug: String = "",
    /** Discourse 下发的是不带 # 的十六进制,例如 "0088CC"。 */
    val color: String? = null,
    @SerialName("text_color") val textColor: String? = null,
    val description: String? = null,
    @SerialName("topic_count") val topicCount: Int = 0,
    @SerialName("parent_category_id") val parentCategoryId: Int? = null,
    /**
     * include_subcategories=true 时,子分类是嵌在父分类里的,而不是平铺进 categories 数组。
     * 不展开就查不到子分类,列表里那些帖子会没有分类标签。
     */
    @SerialName("subcategory_list") val subcategoryList: List<Category> = emptyList(),
    @SerialName("allowed_tags") val allowedTags: List<String> = emptyList(),
    @SerialName("read_restricted") val readRestricted: Boolean = false,
    val permission: Int? = null,
    @SerialName("minimum_required_tags") val minimumRequiredTags: Int = 0,
    @SerialName("required_tag_groups") val requiredTagGroups: List<RequiredTopicTagGroup> = emptyList(),
    @SerialName("allowed_tag_groups") val allowedTagGroups: List<String> = emptyList(),
    @SerialName("allow_global_tags") val allowGlobalTags: Boolean = true,
) {
    /**
     * 当前用户是否可在该分类下创建话题（对齐 FluxDO `Category.canCreateTopic` 与 Discourse 权限定义）：
     * - 排除默认“未分类”（`id != uncategorizedId`）
     * - `permission <= 1`（0 = full, 1 = create/reply；2 = reply only、3 = see 或 null 均不可发帖）
     */
    fun canCreateTopic(uncategorizedId: Int = 1): Boolean =
        id != uncategorizedId && permission != null && permission <= 1
}

@Serializable
data class RequiredTopicTagGroup(val name: String = "", @SerialName("min_count") val minCount: Int = 1)

data class TopicMetadata(
    val topicId: Long,
    val title: String,
    val categoryId: Int?,
    val tags: List<String>,
    val canEdit: Boolean,
    val privateMessage: Boolean = false,
)

data class TopicEditRules(
    val categories: List<Category> = emptyList(),
    val canTagTopics: Boolean = false,
    val minTitleLength: Int = 15,
    val minPmTitleLength: Int = 2,
    val uncategorizedId: Int = 1,
) {
    val selectableCategories: List<Category>
        get() = creatableCategories(categories, uncategorizedId)
}

data class TopicMetadataPatch(val title: String? = null, val categoryId: Int? = null, val tags: List<String>? = null) {
    val changed: Boolean get() = title != null || categoryId != null || tags != null

    fun applyTo(original: TopicMetadata): TopicMetadata = original.copy(
        title = title ?: original.title, categoryId = categoryId ?: original.categoryId, tags = tags ?: original.tags,
    )

    fun formBody(): String {
        fun encode(value: String) = java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8.name())
        val fields = mutableListOf<Pair<String, String>>()
        title?.let { fields += "title" to it }
        categoryId?.let { fields += "category_id" to it.toString() }
        tags?.let { values ->
            if (values.isEmpty()) fields += "tags[]" to ""
            else values.forEach { fields += "tags[]" to it }
        }
        return fields.joinToString("&") { (key, value) -> "${encode(key)}=${encode(value)}" }
    }
}

internal fun topicMetadataPatch(original: TopicMetadata, title: String, categoryId: Int?, tags: List<String>, canTag: Boolean): TopicMetadataPatch {
    val cleaned = tags.map(String::trim).filter(String::isNotEmpty).distinct()
    return TopicMetadataPatch(
        title.trim().takeIf { it != original.title.trim() },
        categoryId?.takeIf { !original.privateMessage && it != original.categoryId },
        cleaned.takeIf { !original.privateMessage && canTag && it.sorted() != original.tags.distinct().sorted() },
    )
}

internal fun validateTopicMetadata(original: TopicMetadata, rules: TopicEditRules, patch: TopicMetadataPatch): String? {
    if (!original.canEdit) return "当前账号无权编辑此话题"
    val result = patch.applyTo(original)
    if (patch.title != null) {
        val title = patch.title.trim()
        val minimum = if (original.privateMessage) rules.minPmTitleLength else rules.minTitleLength
        if (title.isBlank()) return "请输入话题标题"
        if (title.length < minimum) return "标题至少需要 $minimum 个字符"
        if (title.length > 200) return "标题最多 200 个字符"
    }
    if (original.privateMessage && (patch.categoryId != null || patch.tags != null)) return "私信不支持修改分类和标签"
    if (patch.categoryId != null && rules.selectableCategories.none { it.id == patch.categoryId }) return "当前账号不能使用这个分类"
    if (patch.tags != null && !rules.canTagTopics) return "当前账号不能修改标签"
    if (patch.tags != null && patch.tags.size > 5) return "最多选择 5 个标签"
    if (!original.privateMessage) {
        val category = rules.categories.firstOrNull { it.id == result.categoryId } ?: return "请选择有效分类"
        if (result.tags.size < category.minimumRequiredTags) return "该分类至少需要 ${category.minimumRequiredTags} 个标签"
    }
    return null
}

/** 获取该分类支持的固定标签列表；不同分类可能不同，不可自定义随意输入。 */
fun fixedTagsForCategory(category: Category?): List<String> {
    if (category != null && category.allowedTags.isNotEmpty()) {
        return category.allowedTags.distinct()
    }
    val name = category?.name.orEmpty()
    return when {
        name.contains("资源") || name.contains("福利") -> listOf("软件", "工具", "教程", "福利", "影视", "音乐", "游戏", "电子书", "开源")
        name.contains("开发") || name.contains("代码") || name.contains("技术") || name.contains("调优") -> listOf("前端", "后端", "Python", "Java", "Docker", "Linux", "开源", "Bug", "架构", "运维")
        name.contains("AI") || name.contains("人工智能") || name.contains("模型") -> listOf("ChatGPT", "Claude", "Gemini", "DeepSeek", "API", "提示词", "本地部署", "生图")
        name.contains("问答") || name.contains("求助") || name.contains("快问") -> listOf("求助", "咨询", "配置", "排错", "推荐", "新手")
        name.contains("运营") || name.contains("站务") || name.contains("公告") -> listOf("公告", "反馈", "建议", "活动", "规则")
        name.contains("羊毛") || name.contains("打折") -> listOf("活动", "优惠", "免费", "薅羊毛", "限免")
        else -> listOf("教程", "经验分享", "工具推荐", "求助", "日常", "讨论", "资讯", "测试")
    }
}

/** 把嵌套的分类树摊平成一维,便于按 id 查找。展开时补齐子分类的 parentCategoryId。 */
fun flattenCategories(categories: List<Category>): List<Category> =
    categories.flatMap { parent ->
        listOf(parent) + flattenCategories(
            parent.subcategoryList.map { sub ->
                if (sub.parentCategoryId == null) sub.copy(parentCategoryId = parent.id) else sub
            },
        )
    }

/**
 * 提取可用于创建/移入话题的平铺分类列表（排除“未分类”与无发帖权限分类，对齐 FluxDO）。
 * 同时清空 `subcategoryList`，防止后续 [compactCategoryGroups] 再次展开父分类时将已过滤掉的只读子分类带回。
 */
fun creatableCategories(categories: List<Category>, uncategorizedId: Int = 1): List<Category> {
    val all = flattenCategories(categories).distinctBy { it.id }
    val hasPermissionInfo = all.any { it.permission != null }
    return all
        .filter { if (hasPermissionInfo) it.canCreateTopic(uncategorizedId) else it.id != uncategorizedId }
        .map { it.copy(subcategoryList = emptyList()) }
}

/** 只有与父模块同名的 Lv 子分类合并,具名子模块保留独立入口。 */
fun compactCategoryGroups(categories: List<Category>): List<Pair<Category, List<Category>>> {
    val flattened = flattenCategories(categories).distinctBy { it.id }
    val parents = mutableMapOf<Int, Category>()
    flattened.forEach { parent -> parent.subcategoryList.forEach { parents[it.id] = parent } }
    val byId = flattened.associateBy { it.id }
    fun parentOf(category: Category) = parents[category.id] ?: byId[category.parentCategoryId]
    fun isLevel(category: Category): Boolean {
        val parent = parentOf(category) ?: return false
        val suffix = Regex("[,，\\s]+Lv\\s*\\d+$", RegexOption.IGNORE_CASE)
        return suffix.containsMatchIn(category.name) && category.name.replace(suffix, "").trim() == parent.name.trim()
    }
    return flattened.filterNot(::isLevel).map { parent ->
        parent to flattened.filter { parentOf(it)?.id == parent.id && isLevel(it) }
    }
}

fun orderedCategoryGroups(categories: List<Category>, order: List<Long>): List<Pair<Category, List<Category>>> {
    val positions = order.distinct().withIndex().associate { it.value to it.index }
    return compactCategoryGroups(categories).sortedBy { positions[it.first.id.toLong()] ?: Int.MAX_VALUE }
}

@Serializable
data class CustomSectionLink(
    val id: String = java.util.UUID.randomUUID().toString(),
    val icon: String = "🔗",
    val name: String = "",
    val url: String = "",
    val serverId: Long? = null,
)

@Serializable
data class CustomSection(
    val id: String = "custom_section_default",
    val title: String = "自定义版块",
    val links: List<CustomSectionLink> = emptyList(),
    val serverId: Long? = null,
)

object CustomSectionIconMapper {
    private val EMOJI_TO_FA = mapOf(
        "⭐" to "star",
        "🌟" to "star",
        "🔥" to "fire",
        "🚀" to "rocket",
        "💡" to "lightbulb",
        "📌" to "thumbtack",
        "💬" to "comments",
        "💭" to "comments",
        "📚" to "book",
        "📖" to "book",
        "💻" to "code",
        "🔧" to "wrench",
        "🎯" to "bullseye",
        "☕" to "mug-hot",
        "❤️" to "heart",
        "💖" to "heart",
        "🎉" to "champagne-glasses",
        "✨" to "wand-magic-sparkles",
        "⚡" to "bolt",
        "🔒" to "lock",
        "⚙️" to "gear",
        "🔔" to "bell",
        "📢" to "bullhorn",
        "🔖" to "bookmark",
        "🏷️" to "tag",
        "🌐" to "globe",
        "🔍" to "magnifying-glass",
        "🔗" to "link",
        "📁" to "folder",
        "📂" to "folder-open",
        "👤" to "user",
        "👥" to "users",
        "🚩" to "flag",
        "✈️" to "paper-plane",
        "🎖️" to "certificate",
    )

    private val FA_TO_EMOJI = mapOf(
        "star" to "⭐",
        "fire" to "🔥",
        "rocket" to "🚀",
        "lightbulb" to "💡",
        "thumbtack" to "📌",
        "comments" to "💬",
        "comment" to "💬",
        "book" to "📚",
        "code" to "💻",
        "wrench" to "🔧",
        "bullseye" to "🎯",
        "mug-hot" to "☕",
        "heart" to "❤️",
        "champagne-glasses" to "🎉",
        "wand-magic-sparkles" to "✨",
        "bolt" to "⚡",
        "lock" to "🔒",
        "gear" to "⚙️",
        "bell" to "🔔",
        "bullhorn" to "📢",
        "bookmark" to "🔖",
        "tag" to "🏷️",
        "globe" to "🌐",
        "magnifying-glass" to "🔍",
        "search" to "🔍",
        "link" to "🔗",
        "external-link" to "🔗",
        "layer-group" to "📂",
        "folder" to "📁",
        "folder-open" to "📂",
        "user" to "👤",
        "users" to "👥",
        "user-group" to "👥",
        "inbox" to "📥",
        "flag" to "🚩",
        "paper-plane" to "✈️",
        "certificate" to "🎖️",
        "filter" to "🔎",
        "circle-info" to "ℹ️",
        "circle-question" to "❓",
    )

    /**
     * 将输入的图标（Emoji 或文本）转为 Discourse PC 端能够合法接受并正常渲染的 FontAwesome 图标名。
     * 服务端要求 validates :icon, presence: true，兜底为 "link"。
     */
    fun toFontAwesome(input: String?): String {
        val trimmed = input?.trim().orEmpty()
        if (trimmed.isEmpty()) return "link"
        if (trimmed.matches(Regex("^[a-z0-9-]+$"))) return trimmed
        return EMOJI_TO_FA[trimmed] ?: "link"
    }

    /**
     * 将 PC 端的 FontAwesome 图标名转换为手机端美观的 Emoji。
     */
    fun toDisplayIcon(icon: String?): String {
        val trimmed = icon?.trim().orEmpty()
        if (trimmed.isEmpty()) return "🔗"
        FA_TO_EMOJI[trimmed.lowercase()]?.let { return it }
        return trimmed
    }
}

data class InternalTopicLink(
    val topicId: Long = 0L,
    val postNumber: Int? = null,
    val miniAppUrl: String? = null,
) {
    val isMiniApp: Boolean get() = !miniAppUrl.isNullOrBlank()
}

/**
 * 从剪贴板文本中解析 linux.do 轻应用链接 (/apps/...) 或话题链接 (/t/...)。
 * 返回 (原始 URL, 解析后的 InternalTopicLink)。
 */
fun parseTopicLinkFromText(text: String?): Pair<String, InternalTopicLink>? {
    if (text.isNullOrBlank()) return null
    val appRegex = Regex("""https?://(?:[a-zA-Z0-9\-]+\.)?linux\.do/apps(?:-sandbox)?(?:/[^\s\r\n"'<>()\[\]\uFF08\uFF09\u3010\u3011\u300A\u300B\u201C\u201D\u2018\u2019\uFF0C\u3002\uFF01\uFF1F\uFF1B\uFF1A,!]*)?""")
    appRegex.find(text)?.let { match ->
        var rawAppUrl = match.value.trim()
        rawAppUrl = rawAppUrl.trimEnd('.', ',', '!', ';', ':', ')', ']', '}', '>', '\u3002', '\uff0c', '\uff01', '\uff1f', '\uff1b', '\uff1a', '\uff09', '\u3011', '\u201d', '\u2019')
        val validAppUrl = parseInternalMiniAppUrl(rawAppUrl)
        if (validAppUrl != null) {
            return Pair(validAppUrl, InternalTopicLink(topicId = 0L, miniAppUrl = validAppUrl))
        }
    }
    val regex = Regex("""https?://(?:[a-zA-Z0-9\-]+\.)?linux\.do/t/[^\s\r\n"'<>()\[\]\uFF08\uFF09\u3010\u3011\u300A\u300B\u201C\u201D\u2018\u2019\uFF0C\u3002\uFF01\uFF1F\uFF1B\uFF1A,!?]+""")
    val match = regex.find(text) ?: return null
    var rawUrl = match.value.trim()
    rawUrl = rawUrl.trimEnd('.', ',', '!', '?', ';', ':', ')', ']', '}', '>', '\u3002', '\uff0c', '\uff01', '\uff1f', '\uff1b', '\uff1a', '\uff09', '\u3011', '\u201d', '\u2019')
    val link = parseInternalTopicUrl(rawUrl) ?: return null
    return Pair(rawUrl, link)
}

fun parseInternalMiniAppUrl(url: String): String? = runCatching {
    val uri = android.net.Uri.parse(url.trim())
    val scheme = uri.scheme?.lowercase() ?: return null
    if (scheme != "http" && scheme != "https") return null
    val host = uri.host?.lowercase()?.trimEnd('.') ?: return null
    if (host != Config.HOST && !host.endsWith(".${Config.HOST}")) return null
    val path = uri.path?.lowercase().orEmpty()
    if (path == "/apps" || path.startsWith("/apps/") ||
        path == "/apps-sandbox" || path.startsWith("/apps-sandbox/")) url.trim() else null
}.getOrNull()

/**
 * ?????linux.do?????????
 * - `https://linux.do/t/{slug}/{topicId}`
 * - `https://linux.do/t/{slug}/{topicId}/{postNumber}`
 * - `https://linux.do/t/{topicId}`
 * - `https://linux.do/t/{topicId}/{postNumber}`
 */
fun parseInternalTopicUrl(url: String): InternalTopicLink? = runCatching {
    val uri = android.net.Uri.parse(url)
    val host = uri.host?.lowercase() ?: return null
    if (host != Config.HOST && !host.endsWith(".${Config.HOST}")) return null
    val segments = uri.pathSegments ?: return null
    if (segments.size < 2 || segments[0] != "t") return null
    val secondAsId = segments[1].toLongOrNull()
    when {
        secondAsId == null -> {
            val topicId = segments.getOrNull(2)?.toLongOrNull() ?: return null
            val postNum = segments.getOrNull(3)?.toIntOrNull()?.takeIf { it > 1 }
            InternalTopicLink(topicId = topicId, postNumber = postNum)
        }
        segments.size == 2 -> InternalTopicLink(topicId = secondAsId, postNumber = null)
        segments.size >= 4 -> {
            val topicId = segments[2].toLongOrNull() ?: return null
            val postNum = segments[3].toIntOrNull()?.takeIf { it > 1 }
            InternalTopicLink(topicId = topicId, postNumber = postNum)
        }
        else -> {
            val thirdAsLong = segments[2].toLongOrNull() ?: return null
            if (thirdAsLong > secondAsId && thirdAsLong >= 1000L) {
                InternalTopicLink(topicId = thirdAsLong, postNumber = null)
            } else {
                InternalTopicLink(topicId = secondAsId, postNumber = thirdAsLong.toInt().takeIf { it > 1 })
            }
        }
    }
}.getOrNull()

private val PROFILE_USERNAME_PATTERN = Regex("[\\p{L}\\p{N}_][\\p{L}\\p{N}_.-]*")

/** 只接管论坛个人主页；设置、登录及子站链接仍由原来的网页入口处理。 */
internal fun parseInternalUserProfileUrl(url: String): String? {
    val parsed = Config.BASE_URL.toHttpUrlOrNull()?.resolve(url.trim()) ?: return null
    val host = parsed.host.trimEnd('.')
    if (host != Config.HOST && host != "www.${Config.HOST}") return null
    if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
    if (parsed.port != if (parsed.isHttps) 443 else 80) return null

    val segments = parsed.pathSegments.dropLastWhile { it.isEmpty() }
    if (segments.size != 2 && !(segments.size == 3 && segments[2] == "summary")) return null
    if (segments[0] != "u" && segments[0] != "users") return null
    val username = segments[1]
    if (!PROFILE_USERNAME_PATTERN.matches(username) || username.endsWith(".json", ignoreCase = true)) return null
    if (username in setOf("search", "email-login", "account-created", "activate-account", "password-reset")) return null
    return username
}

internal data class InternalCategoryLink(
    val categoryId: Int?,
    val slug: String,
)

/** 解析站内分类链接（/c/{slug}/{id}、/c/{parent}/{child}/{id}、/c/.../l/latest、/c/{slug}）。 */
internal fun parseInternalCategoryUrl(url: String): InternalCategoryLink? {
    val parsed = Config.BASE_URL.toHttpUrlOrNull()?.resolve(url.trim()) ?: return null
    val host = parsed.host.trimEnd('.').lowercase()
    if (host != Config.HOST && host != "www.${Config.HOST}") return null
    if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
    if (parsed.port != if (parsed.isHttps) 443 else 80) return null

    val segments = parsed.pathSegments.dropLastWhile { it.isEmpty() }
    if (segments.size < 2 || segments[0] != "c") return null
    val tail = segments.last()
    if (tail.endsWith(".json", ignoreCase = true) || tail.endsWith(".rss", ignoreCase = true)) return null

    val tailStop = (2 until segments.size).firstOrNull {
        segments[it] == "l" && segments.getOrNull(it + 1) != null
    } ?: segments.size
    val core = segments.subList(1, tailStop)
    if (core.isEmpty()) return null

    val lastNumeric = core.last().toIntOrNull()?.takeIf { it > 0 }
    if (lastNumeric != null) {
        val slugPart = core.dropLast(1).lastOrNull { it !in setOf("none", "all") }.orEmpty()
        return InternalCategoryLink(categoryId = lastNumeric, slug = slugPart)
    }
    val slugOnly = core.lastOrNull { it !in setOf("none", "all") }?.takeIf { it.isNotBlank() } ?: return null
    return InternalCategoryLink(categoryId = null, slug = slugOnly)
}

/** 解析站内标签链接（/tag/{tag}、/tags/{tag}、/tags/c/.../{tag}）。 */
internal fun parseInternalTagUrl(url: String): String? {
    val parsed = Config.BASE_URL.toHttpUrlOrNull()?.resolve(url.trim()) ?: return null
    val host = parsed.host.trimEnd('.').lowercase()
    if (host != Config.HOST && host != "www.${Config.HOST}") return null
    if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
    if (parsed.port != if (parsed.isHttps) 443 else 80) return null

    val segments = parsed.pathSegments.dropLastWhile { it.isEmpty() }
    if (segments.size < 2 || (segments[0] != "tag" && segments[0] != "tags")) return null
    val candidate = segments.last().takeIf { it.isNotBlank() && it !in setOf("none", "all", "intersection") } ?: return null
    if (candidate.endsWith(".json", ignoreCase = true) || candidate.endsWith(".rss", ignoreCase = true)) return null
    return candidate
}

enum class TopicNotificationLevel(
    val code: Int,
    val title: String,
    val badgeLabel: String,
    val description: String,
) {
    Watching(
        code = 3,
        title = "关注",
        badgeLabel = "关注",
        description = "您将在此话题有新回复时收到通知，并且会显示新回复数量。",
    ),
    Tracking(
        code = 2,
        title = "跟踪",
        badgeLabel = "跟踪",
        description = "将显示此话题的新回复数量。您会在别人 @ 您或回复您时收到通知。",
    ),
    Regular(
        code = 1,
        title = "常规",
        badgeLabel = "常规",
        description = "您会在别人 @ 您或回复您时收到通知。",
    ),
    Muted(
        code = 0,
        title = "免打扰",
        badgeLabel = "免打扰",
        description = "您永远不会收到有关此话题的任何通知，它也不会出现在最新话题中。",
    );

    companion object {
        fun fromCode(code: Int?): TopicNotificationLevel =
            entries.firstOrNull { it.code == code } ?: Regular
    }
}

/** 列表行要展示的全部信息:帖子本体 + 已 join 出的作者与分类。 */
data class TopicListItem(
    val topic: Topic,
    val authorUsername: String?,
    val authorName: String? = null,
    val avatarUrl: String?,
    val staticAvatarUrl: String? = null,
    val category: Category?,
    val trustLevel: Int? = null,
    val notificationLevel: TopicNotificationLevel? = null,
    val notificationLevelUpdating: Boolean = false,
    /** 搜索命中或书签指向的楼层；为空时按普通进入话题处理。 */
    val targetPostNumber: Int? = null,
    /** 书签列表条目的独立书签 ID；同一话题可有多条。 */
    val bookmarkId: Long? = null,
) {
    /** 列表 key：书签按书签 ID 区分，其余按话题 ID。 */
    val listKey: String get() = bookmarkId?.let { "bm$it" }
        ?: targetPostNumber?.let { "${topic.id}:$it" } ?: topic.id.toString()

    /** 优先展示论坛昵称（如“用户已注销”），无昵称则回退到用户名（如“NullUser”），对齐 fluxdo */
    val displayName: String
        get() = authorName?.trim()?.takeIf { it.isNotEmpty() } ?: authorUsername.orEmpty()
}

data class TopicPage(
    val items: List<TopicListItem>,
    val hasMore: Boolean,
)

/** 只回写统计快照；保留行顺序、作者、已读状态和本地操作状态。 */
internal fun mergeTopicCounters(items: List<TopicListItem>, fresh: Map<Long, Topic>): List<TopicListItem> {
    var changed = false
    val merged = items.map { item ->
        val source = fresh[item.topic.id] ?: return@map item
        val nextPostsCount = source.postsCount.takeIf { it > 0 } ?: item.topic.postsCount
        val nextHighest = source.highestPostNumber
            ?: item.topic.highestPostNumber?.takeIf { nextPostsCount <= item.topic.postsCount }
        val topic = item.topic.copy(
            postsCount = nextPostsCount,
            replyCount = source.replyCount,
            views = maxOf(source.views, item.topic.views),
            likeCount = source.likeCount,
            lastPostedAt = source.lastPostedAt ?: item.topic.lastPostedAt,
            bumpedAt = source.bumpedAt ?: item.topic.bumpedAt,
            highestPostNumber = nextHighest,
        )
        if (topic == item.topic) item else item.copy(topic = topic).also { changed = true }
    }
    return if (changed) merged else items
}

internal fun mergeConfirmedTopicRead(topic: Topic, confirmedPosts: Set<Int>): Topic {
    val highest = confirmedPosts.maxOrNull() ?: return topic
    return topic.copy(unseen = false, lastReadPostNumber = maxOf(topic.lastReadPostNumber ?: 0, highest))
}

/** 服务端草稿条目（兼容创建新话题草稿与话题回复草稿）。 */
data class DraftItem(
    val draftKey: String,
    val sequence: Long = 0L,
    val title: String = "",
    val raw: String = "",
    val excerpt: String = "",
    val categoryId: Int? = null,
    val category: Category? = null,
    val tags: List<String> = emptyList(),
    val action: String = "createTopic",
    val topicId: Long? = null,
    val replyToPostNumber: Int? = null,
    val postId: Long? = null,
    val createdAt: String? = null,
    val username: String? = null,
    val avatarUrl: String? = null,
    val closed: Boolean = false,
    val archetype: String = "regular",
) {
    val isNewTopic: Boolean
        get() = action == "createTopic" || draftKey.startsWith("new_topic") || topicId == null || topicId <= 0L
}

sealed class PostResult {
    data class Success(val post: Post) : PostResult()
    data class Enqueued(
        val pendingId: Long? = null,
        val pendingRaw: String? = null,
        val createdAt: String? = null,
    ) : PostResult()

    companion object {
        fun decode(response: JsonElement, json: Json): PostResult {
            val root = response as? JsonObject
                ?: error("提交结果无法确认，请先检查回复是否已发布")
            val action = (root["action"] as? JsonPrimitive)?.contentOrNull
            val queued = (root["queued"] as? JsonPrimitive)?.booleanOrNull == true
            val pendingObj = root["pending_post"] as? JsonObject
            if (action == "enqueued" || pendingObj != null || queued) {
                val pendingId = (pendingObj?.get("id") as? JsonPrimitive)?.longOrNull
                val pendingRaw = (pendingObj?.get("raw") as? JsonPrimitive)?.contentOrNull
                    ?: (pendingObj?.get("raw_text") as? JsonPrimitive)?.contentOrNull
                val createdAt = (pendingObj?.get("created_at") as? JsonPrimitive)?.contentOrNull
                return Enqueued(
                    pendingId = pendingId,
                    pendingRaw = pendingRaw,
                    createdAt = createdAt,
                )
            }
            return Success(json.decodeFromJsonElement(Post.serializer(), root))
        }
    }
}

@Serializable
data class Post(
    val id: Long,
    val username: String = "",
    val name: String? = null,
    @SerialName("avatar_template") val avatarTemplate: String? = null,
    @SerialName("animated_avatar") val animatedAvatar: String? = null,
    @SerialName("post_number") val postNumber: Int = 0,
    @SerialName("created_at") val createdAt: String? = null,
    val cooked: String = "",
    @SerialName("topic_id") val topicId: Long = 0,
    val blurb: String = "",
    @SerialName("reply_to_post_number") val replyToPostNumber: Int? = null,
    @SerialName("reply_count") val replyCount: Int = 0,
    @SerialName("user_id") val userId: Long? = null,
    val polls: List<DiscoursePoll> = emptyList(),
    @SerialName("polls_votes") val pollsVotes: Map<String, List<String>> = emptyMap(),
    val boosts: List<Boost> = emptyList(),
    val reactions: List<Reaction> = emptyList(),
    @SerialName("current_user_reaction") val currentUserReaction: Reaction? = null,
    val yours: Boolean = false,
    @SerialName("read") val read: Boolean = false,
    @SerialName("can_boost") val canBoost: Boolean = false,
    @SerialName("can_accept_answer") val canAcceptAnswer: Boolean = false,
    @SerialName("can_unaccept_answer") val canUnacceptAnswer: Boolean = false,
    @SerialName("accepted_answer") val acceptedAnswer: Boolean = false,
    @SerialName("can_edit") val canEdit: Boolean = false,
    @SerialName("can_delete") val canDelete: Boolean = false,
    val version: Int = 1,
    @SerialName("can_view_edit_history") val canViewEditHistory: Boolean = false,
    @SerialName("bookmarked") val bookmarked: Boolean = false,
    @SerialName("bookmark_id") val bookmarkId: Long? = null,
    /** 帖子签名 URL（由服务端 discourse-signatures 插件在帖子数据中下发，不触发额外接口请求）。 */
    @SerialName("user_signature") val userSignature: String? = null,
    /** post_stream 里的楼层不带 raw,编辑前要单独取一次。 */
    val raw: String? = null,
) {
    /** 优先展示论坛昵称（如“用户已注销”），无昵称则回退到用户名（如“NullUser”），对齐 fluxdo */
    val displayName: String
        get() = name?.trim()?.takeIf { it.isNotEmpty() } ?: username
}

data class EditorSuggestion(
    val insertion: String,
    val label: String,
    val description: String = "",
    val avatarUrl: String? = null,
    val isGroup: Boolean = false,
    val isLocalParticipant: Boolean = false,
)

data class EditorCompletionRequest(
    val marker: Char,
    val term: String,
    val topicId: Long? = null,
    val categoryId: Int? = null,
    val includeGroups: Boolean = true,
)

@Serializable
data class PostRevision(
    @SerialName("current_revision") val currentRevision: Int = 1,
    @SerialName("previous_revision") val previousRevision: Int = 1,
    @SerialName("next_revision") val nextRevision: Int? = null,
    @SerialName("last_revision") val lastRevision: Int = 1,
    val username: String = "",
    @SerialName("display_username") val displayUsername: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("edit_reason") val editReason: String? = null,
    @SerialName("current_hidden") val currentHidden: Boolean = false,
    @SerialName("previous_hidden") val previousHidden: Boolean = false,
    @SerialName("diff_error") val diffError: Boolean = false,
    @SerialName("body_changes") val bodyChanges: RevisionBodyChanges? = null,
    @SerialName("title_changes") val titleChanges: JsonElement? = null,
)

@Serializable
data class RevisionBodyChanges(
    @SerialName("inline") val inlineHtml: String? = null,
    @SerialName("side_by_side_markdown") val markdownHtml: String? = null,
)

@Serializable
data class DiscoursePollOption(
    val id: String,
    val html: String = "",
    val votes: Int = 0,
)

@Serializable
data class DiscoursePoll(
    val id: Long = 0L,
    val name: String,
    val type: String = "regular",
    val status: String = "open",
    val results: String = "always",
    val options: List<DiscoursePollOption> = emptyList(),
    val voters: Int = 0,
    @SerialName("chart_type") val chartType: String? = null,
    val title: String? = null,
)

/**
 * Discourse / LINUX DO 信任等级称号映射 (TL0 ~ TL4)
 */
fun trustLevelTitle(level: Int?): String = when (level) {
    0 -> "新用户"
    1 -> "基本用户"
    2 -> "成员"
    3 -> "活跃用户"
    4 -> "领导者"
    else -> "基本用户"
}

@Serializable
data class UserCardData(
    val id: Long = 0L,
    val username: String,
    val name: String? = null,
    @SerialName("avatar_template") val avatarTemplate: String? = null,
    @SerialName("animated_avatar") val animatedAvatar: String? = null,
    @SerialName("profile_background_upload_url") val profileBackgroundUploadUrl: String? = null,
    @SerialName("card_background_upload_url") val cardBackgroundUploadUrl: String? = null,
    @SerialName("trust_level") val trustLevel: Int? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
    @SerialName("bio_excerpt") val bioExcerpt: String? = null,
    @SerialName("post_count") val postCount: Int = 0,
    @SerialName("likes_received") val likesReceived: Int = 0,
    @SerialName("topic_count") val topicCount: Int = 0,
    @SerialName("topic_post_count") val rawTopicPostCount: JsonElement? = null,
    @SerialName("can_follow") val canFollow: Boolean = false,
    val following: Boolean = false,
    @SerialName("gamification_score") val gamificationScore: Int? = null,
    val badges: List<SummaryBadgeItem> = emptyList(),
) {
    /** 与 FluxDO 一致：优先个人主页背景，其次资料卡背景。 */
    val backgroundUrl: String?
        get() {
            val path = profileBackgroundUploadUrl?.trim()?.takeIf { it.isNotEmpty() }
                ?: cardBackgroundUploadUrl?.trim()?.takeIf { it.isNotEmpty() }
                ?: return null
            val resolved = when {
                path.startsWith("//") -> "https:$path"
                path.startsWith("https://", ignoreCase = true) || path.startsWith("http://", ignoreCase = true) -> path
                else -> "/" + path.trimStart('/')
            }
            return Config.resolveUrlWithCdn(resolved)
        }

    val topicPostCount: Int?
        get() = when (val elem = rawTopicPostCount) {
            is JsonPrimitive -> elem.intOrNull
            is JsonObject -> elem.values.firstOrNull()?.jsonPrimitive?.intOrNull
            else -> null
        }

    val cleanDisplayName: String
        get() {
            val raw = name?.trim()
            val valid = raw?.filterNot {
                it.isWhitespace() ||
                    it in '\u2000'..'\u200F' ||
                    it in '\u2028'..'\u202F' ||
                    it in '\uFE00'..'\uFE0F' ||
                    it == '\uFEFF' ||
                    it == '\u00A0'
            }
            return if (!valid.isNullOrBlank()) raw else username
        }
}

@Serializable
data class FollowUser(
    val username: String,
    val name: String? = null,
    @SerialName("avatar_template") val avatarTemplate: String? = null,
    @SerialName("animated_avatar") val animatedAvatar: String? = null,
    @SerialName("trust_level") val trustLevel: Int? = null,
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
)

@Serializable
data class BlockedUser(
    val username: String,
    val name: String? = null,
    @SerialName("avatar_template") val avatarTemplate: String? = null,
    @SerialName("trust_level") val trustLevel: Int? = null,
    @SerialName("blocked_at") val blockedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class ChatChannelSummary(
    val id: Long,
    val title: String? = null,
    @SerialName("chatable_type") val chatableType: String = "Category",
    @SerialName("category_name") val categoryName: String? = null,
    @SerialName("unread_count") val unreadCount: Int = 0,
    @SerialName("last_message") val lastMessage: ChatMessageSummary? = null,
    @SerialName("current_user_membership") val membership: ChatMembership? = null,
    val dmUsers: List<ChatUserSummary> = emptyList(),
) {
    val isDirectMessage: Boolean get() = chatableType == "DirectMessage"
    val isOneOnOneDm: Boolean get() = isDirectMessage && dmUsers.size == 1
    val displayTitle: String get() = title?.takeIf { it.isNotBlank() }
        ?: if (isDirectMessage) (dmUsers.firstOrNull()?.let { it.name ?: it.username } ?: "私聊")
        else (categoryName ?: "聊天频道")
}

@Serializable
data class ChatMembership(
    val following: Boolean = false,
    val muted: Boolean = false,
    @SerialName("last_read_message_id") val lastReadMessageId: Long? = null,
)

/** 聊天消息中的上传附件（图片或文件） */
@Serializable
data class ChatUpload(
    val id: Long = 0L,
    val url: String = "",
    @SerialName("original_filename") val originalFilename: String = "",
    val width: Int? = null,
    val height: Int? = null,
    @SerialName("thumbnail_url") val thumbnailUrl: String? = null,
    val extension: String? = null,
    val filesize: Long = 0L,
) {
    /** 判断是否为图片类型 */
    val isImage: Boolean
        get() = extension?.lowercase() in setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp")

    /** 补全相对路径为完整 URL */
    fun absoluteUrl(base: String): String = if (url.startsWith("http")) url else "$base$url"

    /** 获取缩略图完整 URL，若无则退回原图 */
    fun absoluteThumbnailUrl(base: String): String =
        thumbnailUrl?.let { if (it.startsWith("http")) it else "$base$it" } ?: absoluteUrl(base)
}

@Serializable
data class ChatMessageSummary(
    val id: Long,
    @SerialName("channel_id") val channelId: Long = 0L,
    val message: String = "",
    val cooked: String = "",
    @SerialName("created_at") val createdAt: String? = null,
    val user: ChatUserSummary? = null,
    /** PC 端发送图片时携带的附件列表，移动端通过此字段渲染图片 */
    val uploads: List<ChatUpload> = emptyList(),
)

@Serializable
data class ChatUserSummary(
    val username: String = "",
    val name: String? = null,
    @SerialName("avatar_template") val avatarTemplate: String? = null,
)

@Serializable
data class ChatMessagesPage(
    val messages: List<ChatMessageSummary> = emptyList(),
    val canLoadMorePast: Boolean = false,
    val canLoadMoreFuture: Boolean = false,
)

enum class PostFlagReason(val id: Int, val title: String, val description: String) {
    Spam(8, "垃圾信息", "广告、推销或垃圾信息"),
    Inappropriate(4, "不当内容", "冒犯性、攻击性或违规内容"),
    OffTopic(3, "跑题内容", "与本话题讨论主题无关"),
    NotifyModerators(7, "其他问题", "需要版主协助处理，请补充说明");

    val requiresMessage: Boolean get() = this == NotifyModerators
}

@Serializable
data class Boost(
    val id: Long,
    val cooked: String = "",
    val user: DiscourseUser? = null,
    @SerialName("can_delete") val canDelete: Boolean = false,
    @SerialName("can_flag") val canFlag: Boolean = false,
    @SerialName("user_flag_status") val userFlagStatus: Int? = null,
    @SerialName("available_flags") val availableFlags: List<String> = emptyList(),
)

/**
 * 简评的长度。discourse-boosts 对"可见字符"和"表情"分别设限,任一项超了都会被服务端拒掉,
 * 所以提交前必须先在本地算一遍 —— 否则用户要等一个来回才知道写长了。
 */
data class BoostLength(val visible: Int, val emoji: Int) {
    val overVisible: Boolean get() = visible > MAX_VISIBLE
    val overEmoji: Boolean get() = emoji > MAX_EMOJI
    val submittable: Boolean get() = !overVisible && !overEmoji && (visible > 0 || emoji > 0)

    companion object {
        const val MAX_VISIBLE = 16
        const val MAX_EMOJI = 5

        /** 输入框的原始字符上限。给 `:shortcode:` 留足空间,不是服务端规则。 */
        const val RAW_INPUT_CAP = 120
    }
}

private val EMOJI_SHORTCODE = Regex(":[a-zA-Z0-9_+-]{1,40}:")
private const val ZERO_WIDTH_JOINER = 0x200D

/**
 * 统计简评长度。
 *
 * 表情有两种写法:`:smile:` 这种 shortcode,和直接输入的 Unicode 表情。
 * Unicode 这边按"基字符 + 紧跟的修饰符"算一个:肤色、变体选择符、ZWJ 连起来的后续字符
 * 以及成对的区域指示符(国旗)都并入前一个表情,不另外计数。
 *
 * 这是对服务端规则的近似 —— 站方的确切计数方式没有公开,所以界面同时把实时计数显示出来,
 * 真被拒时也仍然会把服务端原话展示给用户。
 */
fun measureBoost(raw: String): BoostLength {
    var emoji = 0
    val stripped = EMOJI_SHORTCODE.replace(raw.trim()) { emoji++; "" }
    var visible = 0
    var index = 0
    var joinNext = false
    var pendingRegional = false
    while (index < stripped.length) {
        val code = stripped.codePointAt(index)
        index += Character.charCount(code)
        when {
            code == ZERO_WIDTH_JOINER -> joinNext = true
            isEmojiModifier(code) -> Unit
            isRegionalIndicator(code) -> {
                // 两个区域指示符拼成一面国旗,只算一个表情。
                if (pendingRegional) pendingRegional = false else { emoji++; pendingRegional = true }
                joinNext = false
            }
            isEmojiBase(code) -> {
                if (!joinNext) emoji++
                joinNext = false
                pendingRegional = false
            }
            else -> {
                visible++
                joinNext = false
                pendingRegional = false
            }
        }
    }
    return BoostLength(visible, emoji)
}

private fun isEmojiModifier(code: Int): Boolean =
    code in 0xFE00..0xFE0F || code in 0x1F3FB..0x1F3FF || code == 0x20E3

private fun isRegionalIndicator(code: Int): Boolean = code in 0x1F1E6..0x1F1FF

private fun isEmojiBase(code: Int): Boolean =
    code in 0x1F000..0x1FAFF || code in 0x2600..0x27BF || code in 0x2B00..0x2BFF

/**
 * 站方对上传的限制。都以服务端实际报错为准,客户端先拦一道,免得用户传完才被拒。
 *
 * 服务端原话:
 * - "允许的扩展名：jpg、jpeg、png、gif、heic、heif、webp、avif、svg、txt、pdf、doc、docx、csv、zip、7z、gz、xz、jxl、md"
 * - "您尝试上传的文件太大（大小上限为 4 MB）"
 */
object UploadLimits {
    const val MAX_BYTES = 4 * 1024 * 1024
    private const val TOO_LARGE_MESSAGE = "文件超过 4 MB 上限"

    val ALLOWED_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "gif", "heic", "heif", "webp", "avif", "svg",
        "txt", "pdf", "doc", "docx", "csv", "zip", "7z", "gz", "xz", "jxl", "md",
    )

    /** 能用 BitmapFactory 解码重编码的位图格式。GIF 会丢动画,SVG 是矢量,AVIF/JXL 解码支持不稳,都不碰。 */
    private val COMPRESSIBLE = setOf("jpg", "jpeg", "png", "webp", "heic", "heif")

    /** 解码时先降采样,限制位图占用的内存。 */
    const val MAX_IMAGE_EDGE = 2560
    const val JPEG_QUALITY = 85

    fun extensionOf(fileName: String): String = fileName.substringAfterLast('.', "").lowercase()

    fun isAllowed(fileName: String): Boolean = extensionOf(fileName) in ALLOWED_EXTENSIONS

    fun isCompressibleImage(fileName: String): Boolean = extensionOf(fileName) in COMPRESSIBLE

    fun rejectReason(fileName: String, bytes: Long?): String? = when {
        bytes != null && bytes > MAX_BYTES -> TOO_LARGE_MESSAGE
        bytes == 0L -> "文件为空，无法上传"
        !isAllowed(fileName) ->
            "不支持的文件类型 .${extensionOf(fileName).ifBlank { "未知" }}，可传：" +
                ALLOWED_EXTENSIONS.joinToString("、")
        else -> null
    }

    /** 元数据只做预检；实际最多读取上限加 1 字节,防止大小缺失、失真或文件在读取时变大。 */
    fun readBytes(fileName: String, reportedSize: Long?, openStream: () -> InputStream?): ByteArray {
        rejectReason(fileName, reportedSize)?.let { throw IllegalArgumentException(it) }
        return (openStream() ?: throw IllegalStateException("无法读取所选文件")).use { input ->
            val output = ByteArrayOutputStream(DEFAULT_BUFFER_SIZE)
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val remaining = MAX_BYTES - output.size()
                var count = input.read(buffer, 0, minOf(buffer.size, remaining + 1))
                if (count == 0) {
                    val next = input.read()
                    if (next == -1) break
                    buffer[0] = next.toByte()
                    count = 1
                }
                if (count == -1) break
                require(count <= remaining) { TOO_LARGE_MESSAGE }
                output.write(buffer, 0, count)
            }
            rejectReason(fileName, output.size().toLong())?.let { throw IllegalArgumentException(it) }
            output.toByteArray()
        }
    }
}

/** 一次上传的结果。short_url 是 Discourse 的内部短链,要原样写进正文 raw。 */
data class UploadedFile(
    val id: Long? = null,
    val shortUrl: String,
    val fileName: String,
    val width: Int = 0,
    val height: Int = 0,
    val url: String? = null,
) {
    /** 拼成 Discourse 正文里的 Markdown。图片带尺寸,其余走 attachment 语法。 */
    fun toMarkdown(): String =
        if (width > 0 && height > 0) "![$fileName|${width}x$height]($shortUrl)"
        else "[$fileName|attachment]($shortUrl)"
}

/**
 * 待提交或已上传的附件媒体信息。
 * 用户在发帖/评论时先原样预览缩略图与卡片，确认无误并在提交/保存草稿时自动转化为 Markdown 编码。
 */
data class AttachedMedia(
    val id: String = java.util.UUID.randomUUID().toString(),
    val name: String,
    val previewUrl: String,
    val uploaded: UploadedFile,
    val isImage: Boolean = true,
) {
    val uploadId: Long? get() = uploaded.id
    fun toMarkdown(): String = uploaded.toMarkdown()
}

@Serializable
data class Reaction(val id: String, val count: Int = 0, @SerialName("can_undo") val canUndo: Boolean = false)

const val DEFAULT_SUB_REPLY_LIMIT = 3

data class TreePost(
    val post: Post,
    val depth: Int,
    val childCount: Int,
    val parentMissing: Boolean,
    val replyToUsername: String? = null,
    val rootPostId: Long = post.id,
    val isFirstInSubtree: Boolean = false,
    val isLastInSubtree: Boolean = false,
    val rootChildCount: Int = childCount,
    val rootReplyCount: Int = post.replyCount,
    val subtreeSize: Int = childCount,
    val allLoadedCount: Int = subtreeSize,
    val totalSubtreeCount: Int = maxOf(childCount, post.replyCount),
    val unloadedCandidateIds: List<Long> = emptyList(),
)

private val ASIDE_TAG = Regex("""<aside\b[^>]*>""", RegexOption.IGNORE_CASE)
private val DATA_POST_ATTR = Regex("""\bdata-post\s*=\s*["'](\d+)["']""", RegexOption.IGNORE_CASE)
private val DATA_TOPIC_ATTR = Regex("""\bdata-topic\s*=\s*["'](\d+)["']""", RegexOption.IGNORE_CASE)

/**
 * 优先取服务端显式 reply_to_post_number；若为空（例如通过引用 `[quote="..., post:13"]` 回复），
 * 则从 cooked 首个同话题 quote 块提取 data-post 作为父楼层号，使客户端树形挂载与服务端 reply_count 口径对齐。
 */
fun Post.effectiveReplyToPostNumber(includeTopicPost: Boolean = false): Int? {
    val minimum = if (includeTopicPost) 1 else 2
    replyToPostNumber?.takeIf { it >= minimum && it < postNumber }?.let { return it }
    if (!cooked.contains("quote", ignoreCase = true)) return null
    val aside = ASIDE_TAG.find(cooked)?.value ?: return null
    val quotedTopic = DATA_TOPIC_ATTR.find(aside)?.groupValues?.getOrNull(1)?.toLongOrNull()
    if (quotedTopic != null && topicId > 0L && quotedTopic != topicId) return null
    return DATA_POST_ATTR.find(aside)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it >= minimum && it < postNumber }
}

fun flatPostRows(posts: List<Post>, descending: Boolean = false): List<TreePost> {
    val sorted = posts.distinctBy { it.id }.sortedBy { it.postNumber }
    val byNumber = sorted.associateBy { it.postNumber }
    val comments = sorted.filterNot { it.postNumber == 1 }.let { if (descending) it.asReversed() else it }
    return (sorted.filter { it.postNumber == 1 } + comments).map { post ->
        val parentNumber = post.effectiveReplyToPostNumber(includeTopicPost = true)
        val parent = byNumber[parentNumber]
        TreePost(post, 0, 0, parentNumber != null && parent == null, replyToUsername = parent?.username)
    }
}

/**
 * 缺失父楼层时保留为根节点,避免分页时漏掉可见回复。1 楼为主贴,不挂载楼中楼子回复。
 *
 * [descending] 只翻转一级主评论的先后,1 楼永远在首位,楼中楼子回复仍跟着自己的主评论
 * 并保持对话的时间正序 —— 把一段对话倒过来读是没有意义的。
 */
fun threadRows(
    posts: List<Post>,
    collapsed: Set<Long> = emptySet(),
    expanded: Set<Long> = emptySet(),
    previewLimit: Int = DEFAULT_SUB_REPLY_LIMIT,
    descending: Boolean = false,
): List<TreePost> {
    val ordered = posts.distinctBy { it.id }.sortedBy { it.postNumber }
    val byNumber = ordered.associateBy { it.postNumber }
    val children = ordered.groupBy { post ->
        val parent = post.effectiveReplyToPostNumber()?.let { byNumber[it] }
        if (parent != null && parent.postNumber > 1 && parent.postNumber < post.postNumber) parent.id else null
    }
    val result = mutableListOf<TreePost>()
    data class SubNode(val post: Post, val depth: Int, val parentUsername: String?)

    val allRoots = children[null].orEmpty()
    val opRoot = allRoots.filter { it.postNumber == 1 }
    val commentRoots = allRoots.filterNot { it.postNumber == 1 }
        .let { roots -> if (descending) roots.sortedByDescending { it.postNumber } else roots }

    for (root in opRoot + commentRoots) {
        val rootDirectReplies = children[root.id].orEmpty()
        // 先无视折叠/预览状态统计整棵子树的全部已加载后代及服务端未加载差额，确保预览和收起后条数统计始终准确。
        val allDescendants = mutableListOf<SubNode>()
        if (rootDirectReplies.isNotEmpty()) {
            val fullStack = java.util.ArrayDeque<SubNode>()
            rootDirectReplies.asReversed().forEach { fullStack.addLast(SubNode(it, 1, null)) }
            while (fullStack.isNotEmpty()) {
                val current = fullStack.removeLast()
                allDescendants += current
                children[current.post.id].orEmpty().asReversed().forEach { child ->
                    fullStack.addLast(SubNode(child, current.depth + 1, current.post.username))
                }
            }
        }
        val isFirstPost = root.postNumber == 1
        val effectiveRootReplyCount = if (isFirstPost) 0 else root.replyCount
        val totalSubtreeCount = if (isFirstPost) {
            0
        } else {
            maxOf(rootDirectReplies.size, effectiveRootReplyCount) +
                allDescendants.sumOf { node ->
                    maxOf(children[node.post.id].orEmpty().size, node.post.replyCount)
                }
        }
        val unloadedCandidateIds = if (isFirstPost) {
            emptyList()
        } else {
            buildList {
                if (effectiveRootReplyCount > rootDirectReplies.size) add(root.id)
                allDescendants.forEach { node ->
                    if (node.post.replyCount > children[node.post.id].orEmpty().size) {
                        add(node.post.id)
                    }
                }
            }
        }

        val uncollapsedDescendants = mutableListOf<SubNode>()
        if (root.id !in collapsed && rootDirectReplies.isNotEmpty()) {
            val stack = java.util.ArrayDeque<SubNode>()
            rootDirectReplies.asReversed().forEach { stack.addLast(SubNode(it, 1, null)) }
            while (stack.isNotEmpty()) {
                val current = stack.removeLast()
                uncollapsedDescendants += current
                if (current.post.id !in collapsed) {
                    children[current.post.id].orEmpty().asReversed().forEach { child ->
                        stack.addLast(SubNode(child, current.depth + 1, current.post.username))
                    }
                }
            }
        }
        val descendants = if (root.id !in expanded && previewLimit > 0) {
            uncollapsedDescendants.take(previewLimit)
        } else {
            uncollapsedDescendants
        }
        result += TreePost(
            post = root,
            depth = 0,
            childCount = rootDirectReplies.size,
            parentMissing = root.replyToPostNumber?.let { it > 1 && it !in byNumber } == true,
            rootPostId = root.id,
            rootChildCount = rootDirectReplies.size,
            rootReplyCount = effectiveRootReplyCount,
            subtreeSize = descendants.size,
            allLoadedCount = allDescendants.size,
            totalSubtreeCount = totalSubtreeCount,
            unloadedCandidateIds = unloadedCandidateIds,
        )
        descendants.forEachIndexed { idx, node ->
            val replies = children[node.post.id].orEmpty()
            result += TreePost(
                post = node.post,
                depth = node.depth,
                childCount = replies.size,
                parentMissing = node.post.replyToPostNumber?.let { it > 1 && it !in byNumber } == true,
                replyToUsername = node.parentUsername,
                rootPostId = root.id,
                isFirstInSubtree = idx == 0,
                isLastInSubtree = idx == descendants.lastIndex,
                rootChildCount = rootDirectReplies.size,
                rootReplyCount = root.replyCount,
                subtreeSize = descendants.size,
                allLoadedCount = allDescendants.size,
                totalSubtreeCount = totalSubtreeCount,
                unloadedCandidateIds = unloadedCandidateIds,
            )
        }
    }
    return result
}

/** 与树形排列使用同一父子约束,仅展开通知目标的祖先。 */
fun postAncestorIds(posts: List<Post>, postNumber: Int): Set<Long> {
    val byNumber = posts.associateBy { it.postNumber }
    var current = byNumber[postNumber] ?: return emptySet()
    val ancestors = mutableSetOf<Long>()
    while (true) {
        val parent = current.effectiveReplyToPostNumber()?.let { byNumber[it] } ?: break
        if (parent.postNumber >= current.postNumber || !ancestors.add(parent.id)) break
        current = parent
    }
    return ancestors
}

@Serializable
data class PostStream(
    val posts: List<Post> = emptyList(),
    val stream: List<Long> = emptyList(),
)

/** 话题级权限。没有 can_create_post 字段的旧响应按"可回复"处理,由服务端最终裁决。 */
@Serializable
data class TopicDetails(
    /** 话题标题/分类/标签的编辑权限，对齐 FluxDO：缺失按 false，等级与身份由服务端判定。 */
    @SerialName("can_edit") val canEdit: Boolean = false,
    @SerialName("can_create_post") val canCreatePost: Boolean = true,
    @SerialName("notification_level") val notificationLevel: Int = 1,
)

@Serializable
data class TopicPendingPost(
    val id: Long = 0L,
    val raw: String = "",
    @SerialName("raw_text") val rawText: String = "",
    @SerialName("created_at") val createdAt: String? = null,
) {
    val body: String get() = raw.ifBlank { rawText }
}

@Serializable
data class TopicDetail(
    val id: Long,
    val title: String,
    val slug: String = "",
    @SerialName("posts_count") val postsCount: Int = 0,
    @SerialName("reply_count") val replyCount: Int = 0,
    val views: Int = 0,
    @SerialName("like_count") val likeCount: Int = 0,
    @SerialName("last_posted_at") val lastPostedAt: String? = null,
    @SerialName("last_read_post_number") val lastReadPostNumber: Int? = null,
    @SerialName("category_id") val categoryId: Int? = null,
    @SerialName("post_stream") val postStream: PostStream = PostStream(),
    @SerialName("valid_reactions") val validReactions: List<String> = emptyList(),
    val closed: Boolean = false,
    val archived: Boolean = false,
    val details: TopicDetails = TopicDetails(),
    @SerialName("message_bus_last_id") val messageBusLastId: Long? = null,
    @SerialName("highest_post_number") val highestPostNumber: Int? = null,
    val tags: List<@Serializable(with = TagNameSerializer::class) String> = emptyList(),
    val archetype: String = "regular",
    @SerialName("shared_issue_visible") val sharedIssueVisible: Boolean = false,
    @SerialName("can_create_shared_issue") val canCreateSharedIssue: Boolean = false,
    @SerialName("shared_issue_count") val sharedIssueCount: Int = 0,
    @SerialName("user_created_shared_issue") val userCreatedSharedIssue: Boolean = false,
    @SerialName("pending_posts") val pendingPosts: List<TopicPendingPost> = emptyList(),
) {
    val canReply: Boolean get() = details.canCreatePost && !closed && !archived
    val isPrivateMessage: Boolean get() = archetype == "private_message"
}

/**
 * 用户签名（「小尾巴」）解析与域名白名单策略，对齐 linux.do 网页端 `discourse-signatures` 插件行为：
 * 仅放行官方允许的签名宿主与主站上传域的 HTTPS 链接，防止加载来路不明的外链资源或跟踪像素。
 */
internal object SignaturePolicy {
    private val IMG_SRC_REGEX = Regex(
        """<img\b[^>]*\bsrc\s*=\s*(?:"([^"]+)"|'([^']+)'|([^\s>]+))""",
        RegexOption.IGNORE_CASE,
    )
    private val ALLOWED_EXACT_HOSTS = setOf(
        "cdn3.ldstatic.com",
        "cdn.ldstatic.com",
        "prompt.iwooji.com",
        "idcflare.com",
        "app.acfun.win",
        "greeting.app.acfun.win",
    )
    private val RASTER_EXTENSIONS = setOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".avif")

    fun isAllowedHost(host: String): Boolean {
        val normalized = host.trim().lowercase().trimEnd('.')
        if (normalized.isEmpty()) return false
        return normalized in ALLOWED_EXACT_HOSTS ||
            normalized == Config.HOST ||
            normalized.endsWith(".${Config.HOST}") ||
            normalized == "ldstatic.com" ||
            normalized.endsWith(".ldstatic.com")
    }

    fun isAllowedImageUrl(url: okhttp3.HttpUrl): Boolean =
        url.isHttps && url.username.isEmpty() && url.password.isEmpty() && isAllowedHost(url.host)

    /** 是否属于走应用共享直连/DoH 通道的站内及静态资源域（含 ldstatic.com）。 */
    fun isSiteHostUrl(url: String): Boolean {
        val host = url.toHttpUrlOrNull()?.host?.lowercase()?.trimEnd('.') ?: return false
        return host == Config.HOST ||
            host.endsWith(".${Config.HOST}") ||
            host == "ldstatic.com" ||
            host.endsWith(".ldstatic.com")
    }

    fun resolveSignatureImageUrl(rawSignature: String?): String? {
        val raw = rawSignature?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val extracted = if (raw.startsWith("<")) {
            val match = IMG_SRC_REGEX.find(raw) ?: return null
            (match.groupValues[1].ifEmpty { match.groupValues[2].ifEmpty { match.groupValues[3] } })
                .replace("&amp;", "&", ignoreCase = true)
                .trim()
        } else {
            raw
        }
        if (extracted.isEmpty() ||
            extracted.equals("null", ignoreCase = true) ||
            extracted.equals("undefined", ignoreCase = true) ||
            extracted.startsWith("data:", ignoreCase = true)
        ) {
            return null
        }
        val candidate = when {
            extracted.startsWith("//") -> "https:$extracted"
            extracted.startsWith("/") -> "${Config.BASE_URL}$extracted"
            else -> extracted
        }.let(Config::resolveUrlWithCdn)
        val parsed = candidate.toHttpUrlOrNull() ?: return null
        if (!isAllowedImageUrl(parsed)) return null
        return parsed.toString()
    }

    fun isKnownRasterUrl(url: String): Boolean {
        val path = url.toHttpUrlOrNull()?.encodedPath?.lowercase() ?: return false
        return RASTER_EXTENSIONS.any { path.endsWith(it) }
    }

    fun isKnownSvgUrl(url: String): Boolean {
        val path = url.toHttpUrlOrNull()?.encodedPath?.lowercase() ?: return false
        return path.endsWith(".svg")
    }
}

data class SearchPage(
    val items: List<TopicListItem>,
    val excerpts: Map<Long, String>,
    val hasMore: Boolean,
)

/** 帖内搜索的单条命中。 */
data class TopicSearchHit(
    val postId: Long,
    val postNumber: Int,
    val username: String,
    val avatarUrl: String?,
    val createdAt: String?,
    val blurb: String,
)

data class TopicSearchPage(val hits: List<TopicSearchHit>, val hasMore: Boolean)

enum class SearchOrder(@StringRes val labelRes: Int, val key: String) {
    Relevance(R.string.search_order_relevance, ""), Latest(R.string.search_order_latest, "latest"),
    Likes(R.string.search_order_likes, "likes"), Views(R.string.search_order_views, "views"),
    LatestTopic(R.string.search_order_latest_topic, "latest_topic"), Read(R.string.search_order_read, "read"),
}

enum class ProfileSection(val label: String) {
    Summary("总结"), Activity("活动"), Notifications("通知"), Messages("消息"), Account("账号与邮箱"),
}

enum class NotificationFilter(@StringRes val labelRes: Int) {
    All(R.string.notification_filter_all), Replies(R.string.notification_filter_replies),
    Likes(R.string.notification_filter_likes), Messages(R.string.notification_filter_messages);

    fun includes(type: Int): Boolean = when (this) {
        All -> true
        Replies -> type in setOf(1, 2, 3, 15, 33, 43)
        Likes -> type in setOf(5, 19, 25)
        Messages -> type in setOf(6, 7, 16)
    }

    /**
     * Discourse 的 `filter_by_types` 参数值(用户菜单各 tab 用的就是它)。
     * 服务端若不认这个参数会直接忽略、返回全类型,此时由 Repository 的循环补页兜住,
     * 所以带上它只会变快、不会变错。
     */
    val serverTypes: String get() = when (this) {
        All -> ""
        Replies -> "mentioned,replied,quoted,group_mentioned,chat_quoted,boost"
        Likes -> "liked,liked_consolidated,reaction"
        Messages -> "private_message,invited_to_private_message,group_message_summary"
    }
}

@Serializable
internal data class NotificationCountItem(
    val id: Long,
    @SerialName("notification_type") val type: Int,
    val read: Boolean = true,
) {
    /**
     * 是否计入铃铛与桌面角标。
     *
     * 口径跟随用户在通知设置里选的作用域(全部 / 仅回复与互动类),
     * 与推送下发共用 NotificationScope.includes —— 后台弹过的,前台必须认账。
     */
    fun countsAsUnread(scope: NotificationScope): Boolean = !read && scope.includes(type)
}

@Serializable
internal data class UnreadNotificationPage(
    val notifications: List<NotificationCountItem> = emptyList(),
    @SerialName("total_rows_notifications") val totalRows: Long? = null,
) {
    // 服务端会在分页后剔除不可访问的话题,不能仅凭当前页条数判断已到末尾。
    fun hasMore(offset: Int, limit: Int): Boolean = totalRows?.let { offset.toLong() + limit < it }
        ?: (notifications.size >= limit)
}

data class UnreadSummary(
    val count: Int = 0,
    val unreadFilters: Set<NotificationFilter> = emptySet(),
    /**
     * 每个分类各自的未读条数。
     * 总 count 走的是铃铛/角标口径 —— 跟随通知设置的作用域(见 NotificationScope.includes),
     * 「仅回复与互动类」下点赞不计入。所以判断"某个分类有没有新东西"必须看这里的分项值,
     * 用 count 会让点赞分类永远判定为没变化。
     */
    val unreadByFilter: Map<NotificationFilter, Int> = emptyMap(),
    val recentEntries: List<ProfileEntry> = emptyList(),
    val hasMore: Boolean = false,
)

data class ProfileEntry(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val topicId: Long? = null,
    val unread: Boolean = false,
    val notificationType: Int = 0,
    val avatarUrl: String? = null,
    val actor: String? = null,
    val postNumber: Int? = null,
    /** 用于打开资料卡的真实用户名；[actor] 是展示文案，合并通知会是「xxx 和其他 N 人」。 */
    val actorUsername: String? = null,
    /** 通知原始 ISO-8601 时间戳（如 `2026-12-20T12:34:56.789Z`），用于同徽章多次获奖时精确匹配获奖记录。 */
    val createdAt: String? = null,
    /** 获赠徽章通知（notification_type == 12）携带的徽章元数据。 */
    val badgeId: Long? = null,
    val badgeSlug: String? = null,
    val badgeName: String? = null,
    val badgeUsername: String? = null,
)

data class BadgeNotificationTarget(
    val topicId: Long,
    val title: String,
    val postNumber: Int? = null,
)

data class ProfilePage(
    val fields: List<Pair<String, String>> = emptyList(),
    val entries: List<ProfileEntry> = emptyList(),
    val hasMore: Boolean = false,
    /**
     * 下一页游标。通知分区用于标记翻页进度（搭配 [nextPath] 使用服务端游标分页）；
     * 其余分区游标为页码。
     */
    val nextCursor: Int = 0,
    /** 通知分区的服务端下一页路径（Discourse 新版 `load_more_notifications`，使用 `before_created_at` + `before_id`，已废弃 `offset`）。 */
    val nextPath: String? = null,
)

/**
 * 全局用户头像与动图缓存：
 * Discourse 服务端的 /u/{username}/card.json（UserCardSerializer）不带 animated_avatar 字段，
 * 只有 basic_user 和 post 返回动图。
 * 因此客户端全局缓存所感知到的所有 animated_avatar，在打开个人资料卡与个人主页时自动回填，
 * 保证话题列表到个人信息页面的头像始终保持无限循环高刷动图播放。
 */
fun isAnimatedAvatarPath(path: String?): Boolean {
    if (path.isNullOrBlank()) return false
    val clean = path.substringBefore('?').substringBefore('#').trim().lowercase()
    return clean.endsWith(".gif") || clean.endsWith(".webp") || clean.contains("animated")
}

object AvatarCache {
    private const val MAX_ENTRIES = 512
    /** 标记值：已探测确认无动图头像，避免重复发起网络请求。 */
    private const val NON_ANIMATED_SENTINEL = "__non_animated__"
    private val lock = Any()
    private val cache = java.util.LinkedHashMap<String, String>(MAX_ENTRIES, 0.75f, true)

    private fun keyOf(username: String?): String? = username
        ?.trim()
        ?.removePrefix("@")
        ?.lowercase()
        ?.takeIf { it.isNotEmpty() }

    private fun trimLocked() {
        while (cache.size > MAX_ENTRIES) {
            val iterator = cache.entries.iterator()
            if (!iterator.hasNext()) return
            iterator.next()
            iterator.remove()
        }
    }

    fun record(username: String?, animatedAvatar: String?) {
        val key = keyOf(username) ?: return
        val url = animatedAvatar?.trim()?.takeIf { it.isNotEmpty() && isAnimatedAvatarPath(it) } ?: return
        synchronized(lock) {
            cache[key] = url
            trimLocked()
        }
    }

    /** 列表只提供已解析地址，主地址与静态回退地址不同时才记录为动图候选。 */
    fun recordIfDistinct(username: String?, avatarUrl: String?, staticAvatarUrl: String?) {
        val primary = avatarUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (primary == staticAvatarUrl?.trim()) return
        record(username, primary)
    }

    /**
     * 写入"已确认无动图"负缓存，避免后续重复探测同一用户。
     * 若该用户已有正向动图记录，则忽略此调用。
     */
    fun recordNonAnimated(username: String?) {
        val key = keyOf(username) ?: return
        synchronized(lock) {
            if (cache[key]?.let { it != NON_ANIMATED_SENTINEL && isAnimatedAvatarPath(it) } == true) return
            cache[key] = NON_ANIMATED_SENTINEL
            trimLocked()
        }
    }

    /** 返回是否已确认该用户无动图（负缓存命中）。 */
    fun isNonAnimated(username: String?): Boolean {
        val key = keyOf(username) ?: return false
        return synchronized(lock) { cache[key] == NON_ANIMATED_SENTINEL }
    }

    fun get(username: String?): String? {
        val key = keyOf(username) ?: return null
        val value = synchronized(lock) { cache[key] }
        return if (value == NON_ANIMATED_SENTINEL) null else value
    }

    fun clear() {
        synchronized(lock) { cache.clear() }
    }
}

object ExcerptCache {
    private const val MAX_ENTRIES = 500
    private val excerptMap = androidx.compose.runtime.mutableStateMapOf<Long, String>()
    private val coverMap = androidx.compose.runtime.mutableStateMapOf<Long, String>()
    private val visibilityMap = androidx.compose.runtime.mutableStateMapOf<Long, Int>()
    private var opStore: TopicOpStore? = null

    fun initialize(store: TopicOpStore) {
        opStore = store
    }

    fun record(
        topicId: Long,
        plainText: String?,
        coverImageUrl: String? = null,
        coverVisibility: Int = TopicOpStore.COVER_PUBLIC,
    ) {
        if (topicId <= 0L) return
        val text = plainText?.trim()?.takeIf { it.isNotEmpty() }
        val image = coverImageUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (text == null && image == null && coverVisibility == TopicOpStore.COVER_PUBLIC) return

        if (text != null) {
            if (excerptMap.size > MAX_ENTRIES) {
                val firstKey = excerptMap.keys.firstOrNull()
                if (firstKey != null) excerptMap.remove(firstKey)
            }
            excerptMap[topicId] = text
        }
        if (visibilityMap.size > MAX_ENTRIES) {
            val firstKey = visibilityMap.keys.firstOrNull()
            if (firstKey != null) visibilityMap.remove(firstKey)
        }
        visibilityMap[topicId] = coverVisibility
        if (coverVisibility == TopicOpStore.COVER_HIDDEN_DETAILS) {
            coverMap.remove(topicId)
        } else if (image != null) {
            if (coverMap.size > MAX_ENTRIES) {
                val firstKey = coverMap.keys.firstOrNull()
                if (firstKey != null) coverMap.remove(firstKey)
            }
            coverMap[topicId] = image
        }
        val persistedCover = if (coverVisibility == TopicOpStore.COVER_HIDDEN_DETAILS) null else (image ?: coverMap[topicId])
        opStore?.put(topicId, text ?: excerptMap[topicId], persistedCover, coverVisibility)
    }

    fun get(topicId: Long): String? {
        if (topicId <= 0L) return null
        excerptMap[topicId]?.let { return it }
        val record = opStore?.get(topicId)
        if (record != null) {
            record.excerpt?.let { excerptMap[topicId] = it }
            if (record.coverVisibility != TopicOpStore.COVER_HIDDEN_DETAILS) {
                record.coverImageUrl?.let { coverMap[topicId] = it }
            }
            visibilityMap[topicId] = record.coverVisibility
            return record.excerpt
        }
        return null
    }

    /** 只读内存态、不碰本地库；在组合中读取可订阅后续 [record] 写入，适合每次重组都调用。 */
    fun peekCoverImage(topicId: Long): String? = coverMap[topicId]

    fun getCoverImage(topicId: Long): String? {
        if (topicId <= 0L) return null
        coverMap[topicId]?.let { return it }
        val record = opStore?.get(topicId)
        if (record != null) {
            record.excerpt?.let { excerptMap[topicId] = it }
            if (record.coverVisibility != TopicOpStore.COVER_HIDDEN_DETAILS) {
                record.coverImageUrl?.let { coverMap[topicId] = it }
            }
            visibilityMap[topicId] = record.coverVisibility
            return if (record.coverVisibility == TopicOpStore.COVER_HIDDEN_DETAILS) null else record.coverImageUrl
        }
        return null
    }

    fun peekCoverVisibility(topicId: Long): Int? = visibilityMap[topicId]

    fun getCoverVisibility(topicId: Long): Int? {
        if (topicId <= 0L) return null
        visibilityMap[topicId]?.let { return it }
        val record = opStore?.get(topicId) ?: return null
        record.excerpt?.let { excerptMap[topicId] = it }
        if (record.coverVisibility != TopicOpStore.COVER_HIDDEN_DETAILS) {
            record.coverImageUrl?.let { coverMap[topicId] = it }
        }
        visibilityMap[topicId] = record.coverVisibility
        return record.coverVisibility
    }

    /**
     * 批量从本地持久库载入内存，用于列表刷新后 0ms 瞬间把历史正文和首图直接填满内存 Compose State。
     */
    fun loadBatchFromStore(topicIds: Collection<Long>) {
        val store = opStore ?: return
        val records = store.getAll(topicIds)
        records.forEach { (id, record) ->
            if (record.excerpt != null && !excerptMap.containsKey(id)) {
                excerptMap[id] = record.excerpt
            }
            if (!visibilityMap.containsKey(id)) {
                visibilityMap[id] = record.coverVisibility
            }
            if (record.coverVisibility != TopicOpStore.COVER_HIDDEN_DETAILS &&
                record.coverImageUrl != null && !coverMap.containsKey(id)
            ) {
                coverMap[id] = record.coverImageUrl
            }
        }
    }

    fun clear() {
        excerptMap.clear()
        coverMap.clear()
        visibilityMap.clear()
    }
}

/**
 * 头像地址解析：优先使用动图 animated_avatar（针对四级用户及管理组），对齐 fluxdo；
 * 静态 avatar_template 形如 `/user_avatar/linux.do/foo/{size}/123_2.png`，
 * 替换 {size} 并补全为绝对地址。默认尺寸使用标准 120。
 */
fun avatarUrlOf(
    template: String?,
    animatedAvatar: String? = null,
    size: Int = 120,
    username: String? = null,
): String? {
    if (!username.isNullOrBlank() && !animatedAvatar.isNullOrBlank()) {
        AvatarCache.record(username, animatedAvatar)
    }
    val candidateAnim = if (!animatedAvatar.isNullOrBlank()) animatedAvatar else AvatarCache.get(username)
    val effectiveAnim = candidateAnim?.takeIf { isAnimatedAvatarPath(it) }
    if (!effectiveAnim.isNullOrBlank()) {
        val safeAnimSize = when {
            size <= 48 -> 48
            size <= 64 -> 64
            size <= 96 -> 96
            size <= 120 -> 120
            else -> 144
        }
        val replaced = effectiveAnim.replace("{size}", safeAnimSize.toString())
        val animPath = if (replaced.startsWith("//")) "https:$replaced" else replaced
        val normalizedAnim = if (animPath.startsWith("http", ignoreCase = true)) animPath
        else if (animPath.startsWith("/")) animPath else "/$animPath"
        return Config.resolveUrlWithCdn(normalizedAnim)
    }
    if (template.isNullOrBlank()) return null
    val path = template.replace("{size}", size.toString())
    if (path.startsWith("//")) return Config.resolveUrlWithCdn("https:$path")
    val normalized = if (path.startsWith("http", ignoreCase = true)) path
    else if (path.startsWith("/")) path else "/$path"
    return Config.resolveUrlWithCdn(normalized)
}

fun avatarUrlOf(template: String?, size: Int): String? = avatarUrlOf(template, null, size)
fun avatarUrlOf(template: String?, size: Int, username: String?): String? = avatarUrlOf(template, null, size, username)

data class SummaryTopicItem(
    val id: Long,
    val title: String,
    val likeCount: Int = 0,
    val createdAt: String? = null,
    val categoryId: Long? = null,
)

data class SummaryReplyItem(
    val topicId: Long,
    val postNumber: Int,
    val title: String,
    val likeCount: Int = 0,
    val createdAt: String? = null,
)

data class SummaryLinkItem(
    val url: String,
    val title: String?,
    val clicks: Int = 0,
    val postNumber: Int? = null,
    val topicId: Long? = null,
    val topicTitle: String? = null,
)

data class SummaryUserItem(
    val id: Long,
    val username: String,
    val avatarTemplate: String?,
    val count: Int = 0,
)

data class SummaryCategoryItem(
    val id: Long,
    val name: String,
    val color: String?,
    val topicCount: Int = 0,
    val postCount: Int = 0,
)

@Serializable
data class SummaryBadgeItem(
    val id: Long,
    val name: String,
    val description: String?,
    val icon: String?,
    val badgeTypeId: Int = 0,
)

@Serializable
data class UserBadgeItem(
    val id: Long,
    val badgeId: Long,
    val name: String,
    val description: String?,
    val icon: String?,
    val imageUrl: String?,
    val badgeTypeId: Int, // 1: Gold, 2: Silver, 3: Bronze
    val badgeGroupingId: Int = 0,
    val grantCount: Int = 0,
    val grantedAt: String? = null,
    val count: Int = 1,
    val isEarned: Boolean = true,
)

data class UserSummaryData(
    val daysVisited: Int = 0,
    val postsReadCount: Int = 0,
    val likesReceived: Int = 0,
    val likesGiven: Int = 0,
    val topicCount: Int = 0,
    val postCount: Int = 0,
    val timeRead: Int = 0,
    val bookmarkCount: Int = 0,
    val topicsEntered: Int = 0,
    val topTopics: List<SummaryTopicItem> = emptyList(),
    val topReplies: List<SummaryReplyItem> = emptyList(),
    val topLinks: List<SummaryLinkItem> = emptyList(),
    val mostRepliedToUsers: List<SummaryUserItem> = emptyList(),
    val mostLikedByUsers: List<SummaryUserItem> = emptyList(),
    val mostLikedUsers: List<SummaryUserItem> = emptyList(),
    val topCategories: List<SummaryCategoryItem> = emptyList(),
    val badges: List<SummaryBadgeItem> = emptyList(),
)

@Serializable
data class LdcUserInfo(
    val id: Long = 0L,
    val username: String = "",
    val nickname: String = "",
    @SerialName("trust_level") val trustLevel: Int = 0,
    @SerialName("avatar_url") val avatarUrl: String = "",
    @SerialName("total_receive") val totalReceive: String = "0",
    @SerialName("total_payment") val totalPayment: String = "0",
    @SerialName("total_transfer") val totalTransfer: String = "0",
    @SerialName("total_community") val totalCommunity: String = "0",
    @SerialName("community_balance") val communityBalance: String = "0",
    @SerialName("available_balance") val availableBalance: String = "0",
    @SerialName("pay_score") val payScore: Int = 0,
    @SerialName("is_pay_key") val isPayKey: Boolean = false,
    @SerialName("is_admin") val isAdmin: Boolean = false,
    @SerialName("remain_quota") val remainQuota: String = "0",
    @SerialName("pay_level") val payLevel: Int = 0,
    @SerialName("daily_limit") val dailyLimit: Int = 0,
    @SerialName("gamification_score") val gamificationScore: Int? = null,
    @SerialName("gamification_score_updated_at") val gamificationScoreUpdatedAt: Long = 0L,
    @SerialName("today_income") val todayIncome: String? = null,
    @SerialName("today_income_date") val todayIncomeDate: String? = null,
    @SerialName("user_info_fetched_at") val userInfoFetchedAt: Long = 0L,
) {
    /**
     * 今日已结算入账的 LDC（来自 /api/v1/dashboard/stats/daily 当日 income）。
     */
    val todayIncomeDisplay: String?
        get() {
            val raw = todayIncome?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return runCatching {
                val bd = java.math.BigDecimal(raw)
                if (bd.compareTo(java.math.BigDecimal.ZERO) == 0) "0" else bd.stripTrailingZeros().toPlainString()
            }.getOrDefault(raw)
        }

    /**
     * 主站活跃度分缓存是否落后于本次积分站结算快照（需要补刷主站实时分）。
     */
    val isGamificationScoreStale: Boolean
        get() {
            val score = gamificationScore ?: return true
            if (gamificationScoreUpdatedAt <= 0L) return true
            val settled = communityBalance.toDoubleOrNull() ?: 0.0
            if (score + 0.001 < settled && (userInfoFetchedAt <= 0L || gamificationScoreUpdatedAt < userInfoFetchedAt)) {
                return true
            }
            if (userInfoFetchedAt > 0L && gamificationScoreUpdatedAt + 60_000L < userInfoFetchedAt) {
                return true
            }
            return false
        }

    /**
     * 今日实时新增、待明日凌晨结算的 LDC（= 主站实时 gamification_score - 积分站已结算 community_balance）。
     * 若本地主站分早于积分站拉取时间且低于已结算基线，属于跨凌晨结算后的旧缓存错位，返回 null 待实时分刷新后再展示。
     */
    val dailyGrowthLdc: Int?
        get() {
            val score = gamificationScore ?: return null
            val settled = communityBalance.toDoubleOrNull() ?: 0.0
            if (score + 0.001 < settled &&
                (gamificationScoreUpdatedAt <= 0L || userInfoFetchedAt <= 0L || gamificationScoreUpdatedAt < userInfoFetchedAt)
            ) {
                return null
            }
            return kotlin.math.round(score - settled).toInt()
        }
}

@Serializable
data class NativeMailCredentials(
    val address: String,
    val username: String,
    val password: String,
) {
    override fun toString(): String = "NativeMailCredentials(address=$address, password=[redacted])"
}

data class NativeMailSummary(
    val uid: Long,
    val uidValidity: Long,
    val subject: String,
    val sender: String,
    val dateMillis: Long,
    val seen: Boolean,
)

data class NativeMailPage(
    val messages: List<NativeMailSummary>,
    val total: Int,
    val nextSequence: Int,
    val uidValidity: Long,
)

data class NativeMailBody(
    val summary: NativeMailSummary,
    val recipients: String,
    val replyTo: String,
    val messageId: String?,
    val references: String?,
    val text: String,
    val html: String?,
    val attachments: List<String>,
    val truncated: Boolean,
)

data class NativeMailDraft(
    val recipients: String,
    val subject: String,
    val text: String,
    val inReplyTo: String? = null,
    val references: String? = null,
)

data class SharedIssueResult(
    val count: Int,
    val userCreatedSharedIssue: Boolean,
)

data class PendingPostItem(
    val id: Long,
    val raw: String,
    val title: String,
    val topicId: Long?,
    val categoryId: Int?,
    val createdAt: String?,
    val tags: List<String> = emptyList(),
    val replyToPostNumber: Int? = null,
    val replyTargetKnown: Boolean = false,
) {
    val isNewTopic: Boolean get() = topicId == null
}

@Serializable
data class InviteItem(
    val id: Long = 0L,
    val inviteKey: String = "",
    val inviteLink: String = "",
    val maxRedemptionsAllowed: Int = 1,
    val redemptionCount: Int = 0,
    val expired: Boolean = false,
    val createdAt: String? = null,
    val expiresAt: String? = null,
    val description: String? = null,
    val email: String? = null,
) {
    val resolvedLink: String
        get() = inviteLink.trim().ifBlank {
            inviteKey.trim().takeIf { it.isNotEmpty() }?.let { "${Config.BASE_URL}/invites/$it" }.orEmpty()
        }
}

@Serializable
data class ExportHistoryItem(
    val id: String,
    val topicId: Long,
    val title: String,
    /** "markdown_save" | "markdown_share" | "notion" */
    val kind: String,
    val target: String,
    val postCount: Int,
    val createdAtMillis: Long = System.currentTimeMillis(),
)

enum class LeaderboardPeriod(
    val apiValue: String,
    val label: String,
    val serverIndex: Int,
) {
    AllTime("all", "总榜", 0),
    Yearly("yearly", "年榜", 1),
    Quarterly("quarterly", "季榜", 2),
    Monthly("monthly", "月榜", 3),
    Weekly("weekly", "周榜", 4),
    Daily("daily", "日榜", 5);

    companion object {
        fun fromServer(raw: String?): LeaderboardPeriod {
            val trimmed = raw?.trim()?.lowercase(java.util.Locale.US).orEmpty()
            if (trimmed.isEmpty()) return AllTime
            trimmed.toIntOrNull()?.let { idx ->
                entries.firstOrNull { it.serverIndex == idx }?.let { return it }
            }
            return when (trimmed) {
                "all", "all_time" -> AllTime
                "yearly", "year" -> Yearly
                "quarterly", "quarter" -> Quarterly
                "monthly", "month" -> Monthly
                "weekly", "week" -> Weekly
                "daily", "day" -> Daily
                else -> AllTime
            }
        }
    }
}

data class LeaderboardEntry(
    val id: Long,
    val username: String,
    val name: String,
    val avatarUrl: String?,
    val totalScore: Int,
    val position: Int,
)

data class LeaderboardPageResult(
    val leaderboardId: Long,
    val leaderboardName: String,
    val period: LeaderboardPeriod,
    val periodFilterDisabled: Boolean,
    val updatedAt: String?,
    val personal: LeaderboardEntry?,
    val users: List<LeaderboardEntry>,
    val page: Int,
    val hasMore: Boolean,
    val pendingNotice: String? = null,
)
