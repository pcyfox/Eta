package io.github.mangi.eta.pixel

import io.github.mangi.eta.agent.model.catalog.AgentToolSchema
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pixel 本地工具的模型目录。Schema 只在这里出现；工具名必须同时在 [io.github.mangi.eta.agent.tool.AgentToolRequirements] 登记。
 */
internal object PixelToolCatalog {
    const val DEVICE_CHECK = "pixel_device_check"

    val names: Set<String> = setOf(DEVICE_CHECK)

    fun appendTo(tools: JSONArray) {
        tools.put(
            AgentToolSchema.function(
                name = DEVICE_CHECK,
                description = "检查这台 Pixel 的设备前提：构建号、Root 域、SELinux、无障碍与通知权限。" +
                    "返回 ok=false 时不要继续执行已验证命令；先按 checks 里的失败项修复授权或构建号。",
                parameters = parameters(JSONObject()),
            ),
        )
    }

    private fun parameters(properties: JSONObject): JSONObject = JSONObject()
        .put("type", "object")
        .put("properties", properties)
        .put("required", JSONArray())
        .put("additionalProperties", false)
}
