package io.github.mangi.eta.pixel

import android.app.NotificationManager
import android.content.Context
import io.github.mangi.eta.agent.accessibility.AgentAccessibilityService
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import org.json.JSONArray
import org.json.JSONObject

/** 本机唯一验证过的构建号；命令目录与设备检查都按整串相等比较。 */
internal const val PIXEL_VERIFIED_BUILD = "CP3A.261005.005"

/** 设备检查的一项结果。detail 只放构建号、域、权限状态这类可公开展示的事实。 */
internal data class PixelCheck(
    val id: String,
    val ok: Boolean,
    val detail: String,
)

/**
 * Pixel 设备事实：构建号、Root 域、SELinux、无障碍与通知权限。
 * 判定只读系统属性与授权状态，不改变设备。
 */
internal data class PixelDeviceStatus(
    val buildId: String,
    val rootAvailable: Boolean,
    val rootDomain: String,
    val selinux: String,
    val accessibilityAvailable: Boolean,
    val notificationsAllowed: Boolean,
    val checks: List<PixelCheck>,
) {
    val ok: Boolean get() = checks.all(PixelCheck::ok)

    fun toJson(): JSONObject = JSONObject()
        .put("ok", ok)
        .put("tool", PixelToolCatalog.DEVICE_CHECK)
        .put("build", buildId)
        .put("build_verified", buildId == PIXEL_VERIFIED_BUILD)
        .put("verified_build", PIXEL_VERIFIED_BUILD)
        .put("root_available", rootAvailable)
        .put("root_domain", rootDomain)
        .put("selinux", selinux)
        .put("accessibility_available", accessibilityAvailable)
        .put("notifications_allowed", notificationsAllowed)
        .put(
            "checks",
            JSONArray().also { array ->
                checks.forEach { check ->
                    array.put(
                        JSONObject()
                            .put("id", check.id)
                            .put("ok", check.ok)
                            .put("detail", check.detail),
                    )
                }
            },
        )
}

internal object PixelDeviceProfile {

    fun inspect(context: Context, root: BoundedRootCommandExecutor): PixelDeviceStatus {
        val idResult = root.execute("id")
        val rootAvailable = idResult.ok && parseRootUid(idResult.stdout) == 0
        val rootDomain = parseRootDomain(idResult.stdout).orEmpty()

        val selinux = root.execute("getenforce").stdout.trim()
        val buildId = root.execute("getprop ro.build.display.id").stdout.trim()
        val accessibility = AgentAccessibilityService.isAvailable()
        val notifications = context.getSystemService(NotificationManager::class.java)
            ?.areNotificationsEnabled() == true

        val checks = listOf(
            PixelCheck("root", rootAvailable, if (rootAvailable) "uid=0" else "未取得 root"),
            PixelCheck(
                "root_domain",
                rootDomain == ROOT_DOMAIN,
                rootDomain.ifBlank { "未知域" },
            ),
            PixelCheck("selinux", selinux == "Enforcing", selinux.ifBlank { "未知" }),
            PixelCheck(
                "build",
                buildId == PIXEL_VERIFIED_BUILD,
                buildId.ifBlank { "未知构建" },
            ),
            PixelCheck("accessibility", accessibility, if (accessibility) "已连接" else "未连接"),
            PixelCheck(
                "notifications",
                notifications,
                if (notifications) "已允许" else "未允许",
            ),
        )
        return PixelDeviceStatus(
            buildId = buildId,
            rootAvailable = rootAvailable,
            rootDomain = rootDomain,
            selinux = selinux,
            accessibilityAvailable = accessibility,
            notificationsAllowed = notifications,
            checks = checks,
        )
    }

    /** `uid=0(root)` 里的 uid；读不出返回 null。 */
    fun parseRootUid(idOutput: String): Int? =
        ROOT_UID.find(idOutput)?.groupValues?.get(1)?.toIntOrNull()

    /** `context=u:r:magisk:s0` 里的域；读不出返回 null。 */
    fun parseRootDomain(idOutput: String): String? =
        ROOT_CONTEXT.find(idOutput)?.groupValues?.get(1)

    private const val ROOT_DOMAIN = "magisk"

    private val ROOT_UID = Regex("""\buid=(\d+)\(""")
    private val ROOT_CONTEXT = Regex("""context=u:r:([A-Za-z0-9_]+):s0""")
}
