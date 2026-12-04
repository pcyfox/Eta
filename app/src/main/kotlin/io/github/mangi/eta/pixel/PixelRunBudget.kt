package io.github.mangi.eta.pixel

import io.github.mangi.eta.config.Prefs

/**
 * 一次 run 的观察、动作和模型请求计数。预算只限制本 run，不从历史继承。
 *
 * 默认 60 / 50 / 40 覆盖日常多步任务；严格模式按「首轮 1 + 24 个动作复查 + 收尾」定成 27 / 24 / 25。
 */
internal class PixelRunBudget(
    val observationLimit: Int = OBSERVATION_LIMIT,
    val actionLimit: Int = ACTION_LIMIT,
    val requestLimit: Int = REQUEST_LIMIT,
) {
    var observations: Int = 0
        private set

    var actions: Int = 0
        private set

    var requests: Int = 0
        private set

    fun canObserve(): Boolean = observations < observationLimit

    fun canAct(): Boolean = actions < actionLimit

    fun canRequest(): Boolean = requests < requestLimit

    fun recordObservation() {
        observations += 1
    }

    fun recordAction() {
        actions += 1
    }

    fun recordRequest() {
        requests += 1
    }

    companion object {
        const val OBSERVATION_LIMIT = 60
        const val ACTION_LIMIT = 50
        const val REQUEST_LIMIT = 40

        const val STRICT_OBSERVATION_LIMIT = 27
        const val STRICT_ACTION_LIMIT = 24
        const val STRICT_REQUEST_LIMIT = 25

        fun fromPrefs(strict: Boolean = Prefs.isEnabled(Prefs.Keys.PIXEL_STRICT_MODE)): PixelRunBudget =
            if (strict) {
                PixelRunBudget(
                    observationLimit = STRICT_OBSERVATION_LIMIT,
                    actionLimit = STRICT_ACTION_LIMIT,
                    requestLimit = STRICT_REQUEST_LIMIT,
                )
            } else {
                PixelRunBudget()
            }
    }
}
