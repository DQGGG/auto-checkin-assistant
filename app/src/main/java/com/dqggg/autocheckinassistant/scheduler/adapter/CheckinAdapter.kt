package com.dqggg.autocheckinassistant.scheduler.adapter

import android.content.Context
import com.dqggg.autocheckinassistant.data.PlatformEntity
import com.dqggg.autocheckinassistant.accessibility.ZeroRunAccessibilityService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

interface CheckinAdapter {
    suspend fun execute(platform: PlatformEntity): CheckinAdapterResult
}

data class CheckinAdapterResult(val status: String, val detail: String)

/** Checks a configured website entry page only; it never submits a sign-in request. */
private class WebsiteReachabilityAdapter : CheckinAdapter {
    override suspend fun execute(platform: PlatformEntity): CheckinAdapterResult =
        withContext(Dispatchers.IO) {
            val rawUrl = platform.entryUrl.trim()
            if (rawUrl.isBlank()) return@withContext CheckinAdapterResult(
                "待配置", "尚未填写网站入口地址；未发起网络请求，也未执行签到。"
            )
            val url = try {
                URL(rawUrl)
            } catch (_: Exception) {
                return@withContext CheckinAdapterResult("配置错误", "网站地址格式无效；未发起网络请求。")
            }
            if (url.protocol != "https" && url.protocol != "http") {
                return@withContext CheckinAdapterResult("配置错误", "仅允许 HTTP/HTTPS 网站地址；未发起网络请求。")
            }
            var connection: HttpURLConnection? = null
            try {
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    instanceFollowRedirects = false
                    useCaches = false
                    setRequestProperty("User-Agent", "AutoCheckinAssistant/1.7.4")
                }
                val code = connection.responseCode
                val message = connection.responseMessage ?: "无状态说明"
                CheckinAdapterResult(
                    if (code in 200..399) "待签到" else "连接失败",
                    "网站入口连通性检查：HTTP $code（$message）。本次仅检查页面响应，未登录、未提交签到请求，不能视为签到成功。"
                )
            } catch (error: Exception) {
                CheckinAdapterResult(
                    "连接失败",
                    "网站入口连接检查失败（${error.javaClass.simpleName}）；未提交任何签到操作。"
                )
            } finally {
                connection?.disconnect()
            }
        }
}

private class ZeroRunForegroundAdapter(private val context: Context) : CheckinAdapter {
    override suspend fun execute(platform: PlatformEntity): CheckinAdapterResult {
        val prefs = context.getSharedPreferences(ZeroRunAccessibilityService.PREFERENCES, Context.MODE_PRIVATE)
        val lastSeen = prefs.getLong(ZeroRunAccessibilityService.KEY_LAST_SEEN, 0L)
        val ageMs = System.currentTimeMillis() - lastSeen
        return if (lastSeen > 0L && ageMs in 0..120_000L) {
            CheckinAdapterResult(
                "已识别前台",
                "最近 ${ageMs / 1000} 秒内检测到零跑 App 进入前台。这里只确认应用前台识别正常，不代表已签到，也没有执行任何点击。"
            )
        } else {
            CheckinAdapterResult(
                "未检测到前台",
                "最近 2 分钟内没有收到零跑 App 前台事件。请确认无障碍服务已启用，并在点击“立即检查”后让零跑 App 保持前台至少 5 秒。本次未执行签到。"
            )
        }
    }
}

private class SafeNoopAdapter : CheckinAdapter {
    override suspend fun execute(platform: PlatformEntity) = CheckinAdapterResult(
        "待授权", "Android App 自动操作尚未接入；未启动其他应用或执行任何界面操作。"
    )
}

object CheckinAdapterRegistry {
    private val websiteAdapter: CheckinAdapter = WebsiteReachabilityAdapter()
    private val androidAppAdapter: CheckinAdapter = SafeNoopAdapter()
    private val zeroRunAdapter: CheckinAdapter = ZeroRunPendingAdapter()
    private val unsupportedAdapter: CheckinAdapter = object : CheckinAdapter {
        override suspend fun execute(platform: PlatformEntity) = CheckinAdapterResult(
            "不支持", "暂不支持的平台类型：${platform.platformType}。未执行任何操作。"
        )
    }

    fun adapterFor(platformType: String, context: Context): CheckinAdapter = when (platformType) {
        "网站" -> websiteAdapter
        "Android App" -> androidAppAdapter
        "零跑App" -> ZeroRunForegroundAdapter(context.applicationContext)
        else -> unsupportedAdapter
    }
}
