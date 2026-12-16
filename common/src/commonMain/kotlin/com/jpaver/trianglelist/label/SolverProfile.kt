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
    val maxLeaderRadiusRatio: Double = 0.0,
    val leaderLengthWeight: Double = 0.0,
    val anglePenaltyDeg: Double = 0.25,
    val minInsideClearanceRatio: Double = 0.0,
    val useTextWidthForDimFlags: Boolean = false,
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
        append("\"useTextWidthForDimFlags\":").append(useTextWidthForDimFlags)
        append('}')
    }

    companion object {
        fun fromJson(json: String): SolverProfile {
            val root = MiniJsonParser(json).parseObject()
            val d = SolverProfile()
            fun numList(key: String, fallback: List<Double>): List<Double> {
                val raw = root[key] as? List<*> ?: return fallback
                return raw.mapNotNull { (it as? Number)?.toDouble() }.ifEmpty { fallback }
            }
            return SolverProfile(
                name = (root["name"] as? String) ?: d.name,
                twoStage = (root["twoStage"] as? Boolean) ?: d.twoStage,
                reserveShortEdgePenalty = (root["reserveShortEdgePenalty"] as? Number)?.toDouble() ?: d.reserveShortEdgePenalty,
                shortEdgeRatio = (root["shortEdgeRatio"] as? Number)?.toDouble() ?: d.shortEdgeRatio,
                circleAnglesDeg = numList("circleAnglesDeg", d.circleAnglesDeg),
                circleReaches = numList("circleReaches", d.circleReaches),
                maxLeaderRadiusRatio = (root["maxLeaderRadiusRatio"] as? Number)?.toDouble() ?: d.maxLeaderRadiusRatio,
                leaderLengthWeight = (root["leaderLengthWeight"] as? Number)?.toDouble() ?: d.leaderLengthWeight,
                anglePenaltyDeg = (root["anglePenaltyDeg"] as? Number)?.toDouble() ?: d.anglePenaltyDeg,
                minInsideClearanceRatio = (root["minInsideClearanceRatio"] as? Number)?.toDouble() ?: d.minInsideClearanceRatio,
                useTextWidthForDimFlags = (root["useTextWidthForDimFlags"] as? Boolean) ?: d.useTextWidthForDimFlags,
            )
        }
    }
}

object SolverProfilePolicy {
    var active: SolverProfile = SolverProfile()
}
