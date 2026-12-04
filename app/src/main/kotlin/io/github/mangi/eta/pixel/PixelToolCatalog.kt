package io.github.mangi.eta.pixel

import io.github.mangi.eta.agent.model.catalog.AgentToolSchema
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pixel 本地工具的模型目录。Schema 只在这里出现；工具名必须同时在 [io.github.mangi.eta.agent.tool.AgentToolRequirements] 登记。
 */
internal object PixelToolCatalog {
    const val DEVICE_CHECK = "pixel_device_check"
    const val VERIFIED_COMMAND = "pixel_verified_command"
    const val OPEN_WLAN = "pixel_open_wlan"

    val names: Set<String> = setOf(DEVICE_CHECK, VERIFIED_COMMAND, OPEN_WLAN)

    fun appendTo(tools: JSONArray) {
        tools.put(
            AgentToolSchema.function(
                name = DEVICE_CHECK,
                description = "检查这台 Pixel 的设备前提：构建号、Root 域、SELinux、无障碍与通知权限。" +
                    "返回 ok=false 时不要继续执行已验证命令；先按 checks 里的失败项修复授权或构建号。",
                parameters = parameters(JSONObject()),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = VERIFIED_COMMAND,
                description = buildString {
                    append("执行一条白名单 Root 命令，只能提交命令 ID 和类型化参数，不接受任意 shell。")
                    append("可用 ID：")
                    append(
                        PixelVerifiedCommands.all.joinToString("；") { command ->
                            if (command.params.isEmpty()) {
                                command.id
                            } else {
                                command.id + "(" + command.params.joinToString(",") { it.name } + ")"
                            }
                        },
                    )
                    append("。构建号不一致、未知 ID 或参数越界都会直接拒绝。")
                },
                parameters = parameters(
                    JSONObject()
                        .put("id", JSONObject().put("type", "string").put("description", "命令 ID"))
                        .put(
                            "args",
                            JSONObject()
                                .put("type", "object")
                                .put("description", "命令参数；键必须与该命令声明的参数完全一致")
                                .put("additionalProperties", true),
                        ),
                ).put("required", JSONArray().put("id")),
            ),
        )
        tools.put(
            AgentToolSchema.function(
                name = OPEN_WLAN,
                description = "确定性地打开 WLAN：设置 → 网络和互联网 → 互联网，读到 WLAN 页面。" +
                    "开关已开时只读取；未开时点开关行。成功后停在 WLAN 页面。只在中文系统界面下验证过。",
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
