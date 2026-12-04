package io.github.mangi.eta.pixel

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import org.json.JSONException
import org.json.JSONObject

/** 一条审计记录。只允许原因、工具名、节点编号或命令 ID、耗时，不记参数正文和屏幕文字。 */
internal data class PixelAuditEvent(
    val tool: String,
    val result: String,
    val arg: String? = null,
    val ms: Long? = null,
)

/**
 * `files/pixel/audit.jsonl` 的唯一入口。白名单字段、7 天或 1 MiB 先到先滚。
 * 写入失败只丢这一行，不影响工具结果。
 */
internal class PixelAuditLog(private val file: File) {

    private val lock = ReentrantLock()
    private val writer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "pixel-audit").apply { isDaemon = true }
    }

    /** 正常路径：按调用顺序在独立线程追加，不阻塞工具执行。 */
    fun record(event: PixelAuditEvent) {
        writer.execute {
            lock.withLock {
                runCatching { appendLocked(event) }
            }
        }
    }

    /** 停止/崩溃路径：调用方已在工作线程上，直接追加并限时拿锁。 */
    fun appendBlocking(event: PixelAuditEvent) {
        val acquired = try {
            lock.tryLock(LOCK_WAIT_SECONDS, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            return
        }
        if (!acquired) return
        try {
            runCatching { appendLocked(event) }
        } finally {
            lock.unlock()
        }
    }

    /** 读出仍在保留期内的行，从旧到新，不含行尾换行。 */
    fun snapshot(): List<String> = lock.withLock {
        runCatching { readFilterRewrite() }.getOrDefault(emptyList())
    }

    fun clear(): Boolean = lock.withLock {
        runCatching {
            Files.deleteIfExists(file.toPath())
            Files.deleteIfExists(tmpFile().toPath())
            true
        }.getOrDefault(false)
    }

    private fun appendLocked(event: PixelAuditEvent) {
        ensureParent()
        val incoming = encodedBytes(event)
        if (canFastAppend(incoming.size)) {
            FileOutputStream(file, true).use { stream -> stream.write(incoming) }
            return
        }
        val now = OffsetDateTime.now()
        val existing = if (file.isFile) file.readLines(Charsets.UTF_8) else emptyList()
        val fresh = existing.filter { line -> keepLine(line, now) }
        rewrite(dropOldest(fresh, incoming.size), incoming)
    }

    private fun readFilterRewrite(): List<String> {
        if (!file.exists()) return emptyList()
        if (!file.isFile) throw IOException("audit path is not a file")
        val original = file.readLines(Charsets.UTF_8)
        val now = OffsetDateTime.now()
        val fresh = original.filter { line -> keepLine(line, now) }
        val kept = dropOldest(fresh, incoming = 0)
        if (kept != original) {
            runCatching { rewrite(kept, incoming = null) }
                .onFailure { deleteTmpQuietly(); return emptyList() }
        }
        return kept
    }

    private fun canFastAppend(incoming: Int): Boolean {
        if (!file.isFile) return false
        val first = readFirstLine() ?: return false
        val time = lineTime(first) ?: return false
        if (Duration.between(time, OffsetDateTime.now()) > RETENTION) return false
        return file.length() + incoming <= MAX_BYTES
    }

    private fun readFirstLine(): String? {
        if (!file.isFile || file.length() == 0L) return null
        InputStreamReader(file.inputStream(), Charsets.UTF_8).buffered().use { reader ->
            return reader.readLine()
        }
    }

    private fun keepLine(line: String, now: OffsetDateTime): Boolean {
        val time = lineTime(line) ?: return false
        return Duration.between(time, now) <= RETENTION
    }

    private fun lineTime(line: String): OffsetDateTime? {
        if (line.isEmpty()) return null
        return try {
            val json = JSONObject(line)
            if (!json.has("t")) return null
            OffsetDateTime.parse(json.getString("t"))
        } catch (_: JSONException) {
            null
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private fun dropOldest(lines: List<String>, incoming: Int): List<String> {
        if (lines.isEmpty()) return lines
        val sizes = lines.map { line -> line.toByteArray(Charsets.UTF_8).size + 1 }
        var total = sizes.sum() + incoming
        var start = 0
        while (start < lines.size && total > MAX_BYTES) {
            total -= sizes[start]
            start += 1
        }
        return lines.subList(start, lines.size)
    }

    private fun rewrite(lines: List<String>, incoming: ByteArray?) {
        val tmp = tmpFile()
        try {
            FileOutputStream(tmp).use { out ->
                for (line in lines) {
                    out.write(line.toByteArray(Charsets.UTF_8))
                    out.write('\n'.code)
                }
                if (incoming != null) out.write(incoming)
            }
            moveIntoPlace(tmp, file)
        } catch (failure: IOException) {
            deleteTmpQuietly()
            throw failure
        }
    }

    private fun moveIntoPlace(tmp: File, target: File) {
        val source = tmp.toPath()
        val dest = target.toPath()
        try {
            Files.move(source, dest, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, dest, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun encodedBytes(event: PixelAuditEvent): ByteArray {
        val time = OffsetDateTime.now().withNano(0).format(TIME_FORMAT)
        val fields = ArrayList<String>(5)
        fields += stringField("t", time)
        fields += stringField("tool", event.tool)
        if (event.arg != null) fields += stringField("arg", event.arg)
        fields += stringField("result", event.result)
        if (event.ms != null) fields += "${JSONObject.quote("ms")}:${event.ms}"
        return ("{" + fields.joinToString(",") + "}\n").toByteArray(Charsets.UTF_8)
    }

    private fun stringField(name: String, value: String): String =
        "${JSONObject.quote(name)}:${JSONObject.quote(value)}"

    private fun ensureParent() {
        val parent = file.parentFile ?: return
        if (parent.isDirectory) return
        if (!parent.mkdirs() && !parent.isDirectory) throw IOException("cannot create ${parent.path}")
    }

    private fun tmpFile(): File = File(file.parentFile, "${file.name}.tmp")

    private fun deleteTmpQuietly() {
        runCatching { Files.deleteIfExists(tmpFile().toPath()) }
    }

    companion object {
        private val RETENTION: Duration = Duration.ofDays(7)
        private const val MAX_BYTES = 1024 * 1024
        private const val LOCK_WAIT_SECONDS = 2L
        private val TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX")

        @Volatile
        private var instance: PixelAuditLog? = null

        fun forContext(context: Context): PixelAuditLog {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: PixelAuditLog(
                    File(File(context.applicationContext.filesDir, "pixel"), "audit.jsonl"),
                ).also { instance = it }
            }
        }
    }
}
