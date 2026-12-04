package io.github.mangi.eta.pixel

import android.content.Context
import android.net.wifi.WifiManager
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import org.json.JSONObject

/**
 * Pixel 工具的单一分发入口。所有参数在进入 Root 命令前先按目录校验；
 * 不把模型给的字符串拼进 shell。
 */
internal class PixelTools(
    private val context: Context,
    private val root: BoundedRootCommandExecutor,
    private val gui: PixelGuiDevice,
) {

    fun execute(name: String, args: JSONObject): String = when (name) {
        PixelToolCatalog.DEVICE_CHECK -> PixelDeviceProfile.inspect(context, root).toJson().toString()
        PixelToolCatalog.VERIFIED_COMMAND -> PixelVerifiedCommands.execute(
            id = args.optString("id"),
            args = args.optJSONObject("args") ?: JSONObject(),
            root = root,
        ).toString()
        PixelToolCatalog.OPEN_WLAN -> PixelOpenWlan(
            gui = gui,
            openSettings = ::openSettings,
            wifiEnabled = ::wifiEnabled,
            enableWifi = ::enableWifi,
        ).run().toString()
        else -> errorJson("UNKNOWN_PIXEL_TOOL", "未知 Pixel 工具：$name")
    }

    private fun openSettings(): Boolean = PixelVerifiedCommands.execute(
        id = PixelCommandId.OpenSettings.id,
        args = JSONObject(),
        root = root,
    ).optBoolean("ok")

    private fun wifiEnabled(): Boolean? = when (context.getSystemService(WifiManager::class.java)?.wifiState) {
        WifiManager.WIFI_STATE_ENABLED -> true
        WifiManager.WIFI_STATE_DISABLED -> false
        else -> null
    }

    /**
     * 无障碍树不暴露设置页的开关节点时的固定兜底：开启后轮询系统状态确认生效。
     * 命令不由模型提供，参数固定。
     */
    private fun enableWifi(): Boolean {
        if (!root.execute("cmd wifi set-wifi-enabled enabled", timeoutMillis = 10_000).ok) return false
        repeat(10) {
            if (wifiEnabled() == true) return true
            Thread.sleep(200)
        }
        return wifiEnabled() == true
    }

    companion object {
        fun errorJson(code: String, message: String): String = JSONObject()
            .put("ok", false)
            .put("code", code)
            .put("message", message)
            .toString()
    }
}
