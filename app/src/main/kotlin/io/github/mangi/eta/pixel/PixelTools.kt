package io.github.mangi.eta.pixel

import android.content.Context
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import org.json.JSONObject

/**
 * Pixel 工具的单一分发入口。所有参数在进入 Root 命令前先按目录校验；
 * 不把模型给的字符串拼进 shell。
 */
internal class PixelTools(
    private val context: Context,
    private val root: BoundedRootCommandExecutor,
) {

    fun execute(name: String, args: JSONObject): String = when (name) {
        PixelToolCatalog.DEVICE_CHECK -> PixelDeviceProfile.inspect(context, root).toJson().toString()
        else -> errorJson("UNKNOWN_PIXEL_TOOL", "未知 Pixel 工具：$name")
    }

    companion object {
        fun errorJson(code: String, message: String): String = JSONObject()
            .put("ok", false)
            .put("code", code)
            .put("message", message)
            .toString()
    }
}
