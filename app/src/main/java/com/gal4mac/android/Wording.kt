package com.gal4mac.android

import com.gal4mac.core.Runner
import com.gal4mac.core.RunnerResolver
import java.util.Calendar

/** 给普通用户看的运行方式名称，不出现 Wine、WebView 等技术词。 */
fun runnerLabel(runner: Runner, recommended: Boolean): String {
    val name = when (runner) {
        RunnerResolver.RUNTIME -> "内置运行环境"
        RunnerResolver.TYRANO_WEBVIEW -> "内置网页播放器"
        RunnerResolver.WINLATOR -> "Winlator 应用"
        RunnerResolver.KIRIKIROID2 -> "Kirikiroid2 应用"
        RunnerResolver.JOIPLAY -> "JoiPlay 应用"
        RunnerResolver.ONSCRIPTER -> "ONScripter 应用"
        else -> runner.displayName
    }
    return if (recommended) "$name（推荐）" else name
}

/** 上次游玩时间：刚刚 / 今天 / 昨天 / N天前 / M月d日 / yyyy年M月d日；从没玩过返回 null。 */
fun formatLastPlayed(millis: Long?): String? {
    if (millis == null || millis <= 0) return null
    val now = System.currentTimeMillis()
    if (now - millis in 0 until 5 * 60_000L) return "刚刚"

    fun startOfDay(time: Long) = Calendar.getInstance().apply {
        timeInMillis = time
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    val today = startOfDay(now)
    val day = startOfDay(millis)
    // 按日历日计算相差天数（四舍五入以消除夏令时带来的一小时误差）。
    val days = Math.round((today.timeInMillis - day.timeInMillis) / 86_400_000.0)
    return when {
        days <= 0L -> "今天"
        days == 1L -> "昨天"
        days < 7L -> "${days}天前"
        day.get(Calendar.YEAR) == today.get(Calendar.YEAR) ->
            "${day.get(Calendar.MONTH) + 1}月${day.get(Calendar.DAY_OF_MONTH)}日"
        else -> "${day.get(Calendar.YEAR)}年${day.get(Calendar.MONTH) + 1}月${day.get(Calendar.DAY_OF_MONTH)}日"
    }
}
