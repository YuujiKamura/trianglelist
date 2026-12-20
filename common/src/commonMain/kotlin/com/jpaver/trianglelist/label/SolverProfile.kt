package com.jpaver.trianglelist.label

/**
 * PC (LiveModelCP) と Android (app) で同一の配置エンジンを動かすための JSON 設定プロファイル。
 * パラメータや段階制御を外部 JSON から差し替えることで、リビルドなしの調整とアプリ版の無改修適用を両立する。
 */
data class SolverProfile(
    val name: String = "default",
    val twoStage: Boolean = false,
    val reserveShortEdgePenalty: Double = 0.0,
    val shortEdgeRatio: Double = 0.95,
    val circleAnglesDeg: List<Double> = listOf(0.0),
    val circleReaches: List<Double> = listOf(1.6, 2.3),
    val maxLeaderRadiusRatio: Double = 6.5,
    val leaderLengthWeight: Double = 0.5,
    val anglePenaltyDeg: Double = 0.25,
    val minInsideClearanceRatio: Double = 0.0,
    val useTextWidthForDimFlags: Boolean = false,
    val screenExtraLiftLevels: List<Int> = listOf(4, 8, 12, 16),
    val screenExtraSlideSteps: List<Int> = listOf(0, -4, 4),
    val flagCost: Double = 15.0,
    val liftPerStep: Double = 0.8,
    val slidePerStep: Double = 0.6,
    val neighborMargin: Double = 6.0,
    val screenTextScaleRatio: Double = 0.016,
) {
    fun toJson(): String = buildString {
        append('{')
        append("\"name\":\"").append(name.replace("\"", "\\\"")).append("\",")
        append("\"twoStage\":").append(twoStage).append(',')
        append("\"reserveShortEdgePenalty\":").append(reserveShortEdgePenalty).append(',')
        append("\"shortEdgeRatio\":").append(shortEdgeRatio).append(',')
        append("\"circleAnglesDeg\":[").append(circleAnglesDeg.joinToString(",")).append("],")
        append("\"circleReaches\":[").append(circleReaches.joinToString(",")).append("],")
        append("\"maxLeaderRadiusRatio\":").append(maxLeaderRadiusRatio).append(',')
        append("\"leaderLengthWeight\":").append(leaderLengthWeight).append(',')
        append("\"anglePenaltyDeg\":").append(anglePenaltyDeg).append(',')
        append("\"minInsideClearanceRatio\":").append(minInsideClearanceRatio).append(',')
        append("\"useTextWidthForDimFlags\":").append(useTextWidthForDimFlags).append(',')
        append("\"screenExtraLiftLevels\":[").append(screenExtraLiftLevels.joinToString(",")).append("],")
        append("\"screenExtraSlideSteps\":[").append(screenExtraSlideSteps.joinToString(",")).append("],")
        append("\"flagCost\":").append(flagCost).append(',')
        append("\"liftPerStep\":").append(liftPerStep).append(',')
        append("\"slidePerStep\":").append(slidePerStep).append(',')
        append("\"neighborMargin\":").append(neighborMargin).append(',')
        append("\"screenTextScaleRatio\":").append(screenTextScaleRatio)
        append('}')
    }

    companion object {
        fun fromJson(json: String, base: SolverProfile = SolverProfile()): SolverProfile {
            val root = MiniJsonParser(json).parseObject()
            fun numList(key: String, fallback: List<Double>): List<Double> {
                val raw = root[key] as? List<*> ?: return fallback
                return raw.mapNotNull { (it as? Number)?.toDouble() }.ifEmpty { fallback }
            }
            fun intList(key: String, fallback: List<Int>): List<Int> {
                val raw = root[key] as? List<*> ?: return fallback
                return raw.mapNotNull { (it as? Number)?.toInt() }.ifEmpty { fallback }
            }
            return SolverProfile(
                name = (root["name"] as? String) ?: base.name,
                twoStage = (root["twoStage"] as? Boolean) ?: base.twoStage,
                reserveShortEdgePenalty = (root["reserveShortEdgePenalty"] as? Number)?.toDouble() ?: base.reserveShortEdgePenalty,
                shortEdgeRatio = (root["shortEdgeRatio"] as? Number)?.toDouble() ?: base.shortEdgeRatio,
                circleAnglesDeg = numList("circleAnglesDeg", base.circleAnglesDeg),
                circleReaches = numList("circleReaches", base.circleReaches),
                maxLeaderRadiusRatio = (root["maxLeaderRadiusRatio"] as? Number)?.toDouble() ?: base.maxLeaderRadiusRatio,
                leaderLengthWeight = (root["leaderLengthWeight"] as? Number)?.toDouble() ?: base.leaderLengthWeight,
                anglePenaltyDeg = (root["anglePenaltyDeg"] as? Number)?.toDouble() ?: base.anglePenaltyDeg,
                minInsideClearanceRatio = (root["minInsideClearanceRatio"] as? Number)?.toDouble() ?: base.minInsideClearanceRatio,
                useTextWidthForDimFlags = (root["useTextWidthForDimFlags"] as? Boolean) ?: base.useTextWidthForDimFlags,
                screenExtraLiftLevels = intList("screenExtraLiftLevels", base.screenExtraLiftLevels),
                screenExtraSlideSteps = intList("screenExtraSlideSteps", base.screenExtraSlideSteps),
                flagCost = (root["flagCost"] as? Number)?.toDouble() ?: base.flagCost,
                liftPerStep = (root["liftPerStep"] as? Number)?.toDouble() ?: base.liftPerStep,
                slidePerStep = (root["slidePerStep"] as? Number)?.toDouble() ?: base.slidePerStep,
                neighborMargin = (root["neighborMargin"] as? Number)?.toDouble() ?: base.neighborMargin,
                screenTextScaleRatio = (root["screenTextScaleRatio"] as? Number)?.toDouble() ?: base.screenTextScaleRatio,
            )
        }
    }
}

object SolverProfilePolicy {
    var active: SolverProfile = SolverProfile()
}
