package io.github.mangi.eta.pixel

import android.os.Build
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import org.json.JSONObject

/**
 * 已验证命令目录。命令字符串只出现在本文件，模型只能提交命令 ID 和类型化参数。
 *
 * 整行只在本机 `CP3A.261005.005` 上验证过；构建号不一致时整批拒绝，不尝试兼容。
 */
internal object PixelVerifiedCommands {

    /** 目录里所有整行只在这台设备的这个构建上验证过。 */
    const val VERIFIED_BUILD = PIXEL_VERIFIED_BUILD

    private const val TIMEOUT_MS = 15_000L

    /** 允许 `am start` / `resolve-activity` 的目标应用，新增要重新做设备验证。 */
    val verifiedPackages: List<String> = listOf(
        "com.android.settings",
        "com.google.android.deskclock",
    )

    val all: List<PixelCommandId> = PixelCommandId.entries

    /** 只做 ID、构建号和参数的本地校验，不执行命令；执行器与测试共用同一条入口。 */
    fun prepare(
        id: String,
        args: JSONObject,
        buildId: String = Build.ID,
    ): PixelPrepared {
        val command = PixelCommandId.entries.firstOrNull { it.id == id }
            ?: return PixelPrepared.Rejected(error("UNKNOWN_COMMAND", "未知命令 ID：$id"))
        if (buildId != VERIFIED_BUILD) {
            return PixelPrepared.Rejected(
                error("BUILD_MISMATCH", "当前构建号 $buildId 不在已验证范围内，已拒绝执行"),
            )
        }
        val values = runCatching { command.bind(args) }.getOrElse { failure ->
            return PixelPrepared.Rejected(error("INVALID_ARGUMENT", failure.message ?: "参数不合法"))
        }
        val line = runCatching { command.render(values) }.getOrElse { failure ->
            return PixelPrepared.Rejected(error("INVALID_ARGUMENT", failure.message ?: "参数无法渲染"))
        }
        return PixelPrepared.Ready(command, line)
    }

    fun execute(
        id: String,
        args: JSONObject,
        root: BoundedRootCommandExecutor,
        buildId: String = Build.ID,
    ): JSONObject {
        val prepared = when (val result = prepare(id, args, buildId)) {
            is PixelPrepared.Rejected -> return result.json
            is PixelPrepared.Ready -> result
        }
        val command = prepared.command
        val result = root.execute(prepared.line, timeoutMillis = TIMEOUT_MS)
        if (result.timedOut) return error("COMMAND_TIMEOUT", "命令超过 15 秒，已终止")
        if (!result.ok) {
            val detail = result.errorCode.ifBlank { "exit=${result.exitCode}" }
            return error("COMMAND_FAILED", "命令失败（$detail）", result.stderr)
        }
        if (result.stdout.isBlank() && !command.allowsEmptyStdout) {
            return error("COMMAND_FAILED", "命令没有输出", result.stderr)
        }
        return JSONObject()
            .put("ok", true)
            .put("command", command.id)
            .put("stdout", result.stdout.trim())
            .put("truncated", result.truncated)
    }

    private fun error(code: String, message: String, stderr: String = ""): JSONObject = JSONObject()
        .put("ok", false)
        .put("code", code)
        .put("message", message)
        .apply { if (stderr.isNotBlank()) put("stderr", stderr.trim().take(4_000)) }
}

/** [PixelVerifiedCommands.prepare] 的结果：要么可以交给 shell 的整行，要么是一条拒绝结果。 */
internal sealed interface PixelPrepared {
    data class Ready(val command: PixelCommandId, val line: String) : PixelPrepared

    data class Rejected(val json: JSONObject) : PixelPrepared
}

/** 参数类型决定允许的取值范围，渲染前全部校验，任何一项不合法整条命令都不执行。 */
internal sealed interface PixelCommandParam {
    val name: String

    fun value(args: JSONObject): Any
}

internal class PixelIntParam(
    override val name: String,
    private val minimum: Int,
    private val maximum: Int,
) : PixelCommandParam {
    override fun value(args: JSONObject): Any {
        val raw = args.opt(name)
        require(raw is Number) { "$name 必须是整数" }
        val value = raw.toInt()
        require(value in minimum..maximum) { "$name 超出范围 $minimum..$maximum：$value" }
        return value
    }
}

internal class PixelPackageParam(override val name: String) : PixelCommandParam {
    override fun value(args: JSONObject): Any {
        val raw = args.opt(name)
        require(raw is String) { "$name 必须是字符串" }
        return requireNotNull(PixelVerifiedCommands.verifiedPackages.firstOrNull { it == raw }) {
            "$name 不在已验证应用清单：$raw"
        }
    }
}

/** 组件写法固定为 `包名/类名`，包名必须在清单内，类名只允许标识符与点号。 */
internal class PixelComponentParam(override val name: String) : PixelCommandParam {
    override fun value(args: JSONObject): Any {
        val raw = args.opt(name)
        require(raw is String) { "$name 必须是字符串" }
        val match = COMPONENT.matchEntire(raw) ?: throw IllegalArgumentException("$name 不是合法的组件：$raw")
        val packageName = match.groupValues[1]
        require(PixelVerifiedCommands.verifiedPackages.contains(packageName)) {
            "$name 不在已验证应用清单：$packageName"
        }
        return raw
    }

    private companion object {
        val COMPONENT = Regex("""([A-Za-z0-9_]+(?:\.[A-Za-z0-9_]+)+)/([A-Za-z0-9_$]+(?:\.[A-Za-z0-9_$]+)*)""")
    }
}

internal enum class PixelCommandId(
    val id: String,
    val line: String,
    val allowsEmptyStdout: Boolean = false,
    val params: List<PixelCommandParam> = emptyList(),
) {
    PressHome("press_home", "input keyevent KEYCODE_HOME", allowsEmptyStdout = true),
    PressBack("press_back", "input keyevent KEYCODE_BACK", allowsEmptyStdout = true),
    PressRecents("press_recents", "input keyevent KEYCODE_APP_SWITCH", allowsEmptyStdout = true),
    PressEnter("press_enter", "input keyevent KEYCODE_ENTER", allowsEmptyStdout = true),
    Tap("tap", "input tap {x} {y}", allowsEmptyStdout = true, params = listOf(
        PixelIntParam("x", 0, 20_000),
        PixelIntParam("y", 0, 20_000),
    )),
    Swipe("swipe", "input swipe {x1} {y1} {x2} {y2} {durationMs}", allowsEmptyStdout = true, params = listOf(
        PixelIntParam("x1", 0, 20_000),
        PixelIntParam("y1", 0, 20_000),
        PixelIntParam("x2", 0, 20_000),
        PixelIntParam("y2", 0, 20_000),
        PixelIntParam("durationMs", 50, 5_000),
    )),
    ForegroundPackage("foreground_package", "dumpsys activity activities | grep -m1 ResumedActivity"),
    ResolveActivity("resolve_activity", "cmd package resolve-activity --brief {package}", params = listOf(
        PixelPackageParam("package"),
    )),
    StartActivity("start_activity", "am start -W -n {component}", params = listOf(
        PixelComponentParam("component"),
    )),
    OpenSettings("open_settings", "am start -W -a android.settings.SETTINGS --activity-clear-top"),
    ReadBrightness("read_brightness", "cmd display get-brightness --unit percentage"),
    ReadBrightnessMode("read_brightness_mode", "settings get system screen_brightness_mode"),
    WriteBrightness("write_brightness", "cmd display set-brightness {value} --unit percentage",
        allowsEmptyStdout = true, params = listOf(PixelIntParam("value", 0, 100))),
    ReadVolume("read_volume", "cmd media_session volume --stream 3 --get"),
    WriteVolume("write_volume", "cmd media_session volume --stream 3 --set {value}", params = listOf(
        PixelIntParam("value", 0, 200),
    ));

    /** 缺参、多参或类型不对时抛 [IllegalArgumentException]，调用方不把这一行交给 shell。 */
    fun bind(args: JSONObject): Map<String, Any> {
        val expected = params.map { it.name }.toSet()
        val actual = args.keys().asSequence().toSet()
        require(expected == actual) { "参数不匹配：需要 $expected，实际 $actual" }
        return params.associate { it.name to it.value(args) }
    }

    fun render(values: Map<String, Any>): String {
        var rendered = line
        val names = PLACEHOLDER.findAll(line).map { it.groupValues[1] }.toSet()
        require(names == values.keys) { "占位符不匹配：$names vs ${values.keys}" }
        for (name in names) {
            val value = values.getValue(name)
            require(value is Int || value is String) { "不支持的值类型：$name" }
            rendered = rendered.replace("{$name}", value.toString())
        }
        require(!rendered.contains('{') && !rendered.contains('}')) { "$id 仍有未渲染的占位符" }
        return rendered
    }

    private companion object {
        val PLACEHOLDER = Regex("""[{]([A-Za-z0-9_]+)[}]""")
    }
}
