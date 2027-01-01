package com.borgorninja.androtask

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.CopyOnWriteArrayList

/** Persistent, shareable diagnostic log. Password and typed field contents are never logged. */
object AppLogger {
    enum class Level { D, I, W, E }
    data class Entry(val time: Long, val level: Level, val tag: String, val message: String)
    private val buffer = CopyOnWriteArrayList<Entry>()
    private val lock = Any()
    @Volatile private var logFile: File? = null
    private const val MAX = 2_000

    fun init(context: Context) {
        synchronized(lock) {
            val file = File(context.applicationContext.filesDir, "runtime.log")
            logFile = file
            if (buffer.isEmpty() && file.exists()) runCatching {
                file.readLines().takeLast(MAX).forEach { line ->
                    val p = line.split('|', limit = 4)
                    if (p.size == 4) {
                        val time = p[0].toLongOrNull() ?: return@forEach
                        val level = runCatching { Level.valueOf(p[1]) }.getOrNull() ?: return@forEach
                        buffer.add(Entry(time, level, p[2], p[3]))
                    }
                }
            }
            i("Logger", "运行日志已初始化，当前 ${buffer.size} 条")
        }
    }

    @JvmStatic fun d(tag: String, msg: String) = append(Level.D, tag, msg)
    @JvmStatic fun i(tag: String, msg: String) = append(Level.I, tag, msg)
    @JvmStatic fun w(tag: String, msg: String) = append(Level.W, tag, msg)
    @JvmStatic fun e(tag: String, msg: String) = append(Level.E, tag, msg)

    private fun append(level: Level, tag: String, msg: String) {
        val safeTag = tag.replace('|', '/').take(48)
        val safeMessage = msg.replace('|', '/').replace('\n', ' ').take(1000)
        val entry = Entry(System.currentTimeMillis(), level, safeTag, safeMessage)
        Log.println(when(level) { Level.D -> Log.DEBUG; Level.I -> Log.INFO; Level.W -> Log.WARN; Level.E -> Log.ERROR }, "AutoCheckin/$safeTag", safeMessage)
        synchronized(lock) {
            buffer.add(entry)
            while (buffer.size > MAX) buffer.removeAt(0)
            runCatching {
                val file = logFile ?: return@runCatching
                if (buffer.size == MAX) file.writeText(buffer.joinToString("\n", postfix = "\n") { "${it.time}|${it.level}|${it.tag}|${it.message}" })
                else file.appendText("${entry.time}|${entry.level}|${entry.tag}|${entry.message}\n")
            }
        }
    }

    fun entries(): List<Entry> = buffer.toList()
    fun clear() { synchronized(lock) { buffer.clear(); runCatching { logFile?.writeText("") } }; i("Logger", "用户清空了运行日志") }
    fun export(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
        return buildString {
            appendLine("=== 自动签到助手运行日志 ===")
            appendLine("导出时间：${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())}")
            appendLine("日志条数：${buffer.size}")
            appendLine("注意：日志不应包含密码或输入框内容。")
            appendLine("=".repeat(48))
            buffer.forEach { appendLine("[${fmt.format(Date(it.time))}] [${it.level}] [${it.tag}] ${it.message}") }
        }
    }
}