package com.bongdatv.box.model

enum class MatchCategory {
    LIVE,
    UPCOMING,
    SCHEDULE
}

data class MatchItem(
    val id: String,
    val matchTitle: String,
    val leagueName: String,
    val homeTeam: String,
    val awayTeam: String,
    val homeLogo: String,
    val awayLogo: String,
    val scoreOrVs: String,
    val timeOrStatus: String,
    val matchUrl: String,
    val category: MatchCategory
)
