package com.windrr.jibrro.presentation.commute

import com.windrr.jibrro.data.commute.Homebound

/** Message shown instead of arrivals when the nearest station has no homebound trains to list. */
internal fun homeboundNotice(homebound: Homebound): String? = when (homebound) {
    Homebound.NoHome -> "집을 설정하면 집으로 가는 방향의 열차만 알려드려요."
    Homebound.NearHome -> null
    is Homebound.Unavailable -> homebound.message
    is Homebound.Rides -> if (homebound.legs.isEmpty()) "이 역에서는 집으로 가는 지하철이 없어요." else null
}

/** Section label for the nearest station: near home it lists every direction, elsewhere only homebound trains. */
internal fun nearbyStationLabel(homebound: Homebound?): String =
    if (homebound == Homebound.NearHome) "집 근처 역" else "가까운 지하철역 · 집 방향"

/** Explains why every direction is listed when the nearest station is already the one by home. */
internal const val NEAR_HOME_CAPTION = "지금 집 근처에 있어요. 집 근처 역의 모든 방향 열차를 보여드려요."
