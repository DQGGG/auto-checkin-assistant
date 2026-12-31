package com.dqggg.autocheckinassistant.scheduler.adapter

import com.dqggg.autocheckinassistant.data.PlatformEntity

/**
 * All platform integrations enter through this interface.
 * Implementations must respect platform terms and never bypass human verification.
 */
interface CheckinAdapter {
    suspend fun execute(platform: PlatformEntity): CheckinAdapterResult
}

data class CheckinAdapterResult(
    val status: String,
    val detail: String
)

/**
 * Safe baseline adapter: deliberately performs no network, login, or UI actions.
 * Replace with a platform-specific implementation only after the user configures
 * an authorized target and the required execution method.
 */
private class SafeNoopAdapter(
    private val platformLabel: String
) : CheckinAdapter {
    override suspend fun execute(platform: PlatformEntity): CheckinAdapterResult =
        CheckinAdapterResult(
            status = "未执行",
            detail = "${platformLabel}适配器入口已调用；当前为安全空操作模式，未联网、未登录、未操作平台。"
        )
}

object CheckinAdapterRegistry {
    private val websiteAdapter: CheckinAdapter = SafeNoopAdapter("网站")
    private val androidAppAdapter: CheckinAdapter = SafeNoopAdapter("Android App")
    private val unsupportedAdapter: CheckinAdapter = object : CheckinAdapter {
        override suspend fun execute(platform: PlatformEntity) = CheckinAdapterResult(
            status = "不支持",
            detail = "暂不支持的平台类型：${platform.platformType}。未执行任何操作。"
        )
    }

    fun adapterFor(platformType: String): CheckinAdapter = when (platformType) {
        "网站" -> websiteAdapter
        "Android App" -> androidAppAdapter
        else -> unsupportedAdapter
    }
}
