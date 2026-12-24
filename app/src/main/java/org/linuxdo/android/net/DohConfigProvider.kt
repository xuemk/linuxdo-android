package org.linuxdo.android.net

/**
 * DoH 配置能力接口，由宿主 App 的存储层实现，供 Tunnel 模块解耦读取。
 */
interface DohConfigProvider {
    /** 是否开启 DoH 直连 */
    fun isDohEnabled(): Boolean

    /** 是否开启自动故障切换 */
    fun isDohAutoFailoverEnabled(): Boolean

    /** 当前选中的 DoH 服务器 URL */
    fun getDohServerUrl(): String?

    /** 全部 DoH 节点的 JSON 序列化字符串 */
    fun getDohServersJson(): String?

    /** 用户自定义节点的 JSON 序列化字符串 */
    fun getDohCustomServersJson(): String?

    /** 是否在开启系统代理/VPN 时强制保持 DoH + ECH 直连（默认开启） */
    fun isDohForceOverProxyEnabled(): Boolean = true

    /** 是否开启定时优选（按优先级回到可用的更靠前节点） */
    fun isDohAutoOptimizeEnabled(): Boolean = false

    /** 当前节点是否由用户手动指定：手动指定的节点不会被定时优选换掉，故障切走后会优先切回 */
    fun isDohServerPinned(): Boolean = false

    /** 记录自动选出的节点（不算用户手动指定） */
    fun saveAutoSelectedDohServer(url: String) {}

    /** 是否已完成新增预设节点的一次性迁移注入（防用户手动删除后被强行复活） */
    fun isBackupDohPresetMigrated(): Boolean = true
    fun markBackupDohPresetMigrated() {}
    fun saveMigratedDohServersJson(json: String) {}
}
