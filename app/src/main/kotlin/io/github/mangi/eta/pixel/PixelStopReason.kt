package io.github.mangi.eta.pixel

/**
 * Pixel 安全层与命令层的停止原因。枚举名是审计日志的稳定码，中文文案只用于回给用户。
 * Eta 自己的取消机制不变，这里只补齐原因与审计。
 */
internal enum class PixelStopReason(
    val auditCode: String,
    val message: String,
    val failure: Boolean = false,
) {
    UserStop("UserStop", "你已停止任务"),
    PasswordScreen("SensitivePassword", "当前界面包含密码输入框，已停止任务"),
    PaymentScreen("SensitivePayment", "当前界面包含支付信息，已停止任务"),
    NotificationShade("NotificationShade", "当前界面是通知栏，已停止任务"),
    Lockscreen("Lockscreen", "当前界面是锁屏，已停止任务"),
    Hollow("HollowDump", "当前界面没有可读内容，已停止任务"),
    NodeLimit("NodeLimit", "界面节点过多，已停止任务"),
    Budget("Budget", "本次任务已超出预算，已停止任务"),
    BuildMismatch("BuildMismatch", "当前构建号不在已验证范围内，已拒绝执行"),
    CommandRejected("CommandRejected", "命令不在白名单或参数不合法，已拒绝执行"),
    DeviceCheckFailed("DeviceCheckFailed", "设备检查未通过，已拒绝执行", failure = true),
    CommandFailed("CommandFailed", "命令执行失败", failure = true),
}
