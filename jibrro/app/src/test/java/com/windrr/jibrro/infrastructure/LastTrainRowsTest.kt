package com.windrr.jibrro.infrastructure

import com.google.gson.Gson
import com.windrr.jibrro.data.commute.Homebound
import com.windrr.jibrro.data.commute.RouteResponse
import com.windrr.jibrro.data.commute.homeboundLegs
import com.windrr.jibrro.data.commute.toRoute
import com.windrr.jibrro.data.model.RealtimeArrival
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which last trains may trigger an alert, depending on what is known about the way home. */
class LastTrainRowsTest {
    private val gson = Gson()

    // 삼동 → 모란: home is reached on 경강선 toward 판교. 여주행 trains lead away from home.
    private val legs = homeboundLegs(
        gson.fromJson(
            """{"result":{"searchType":0,"path":[
                {"info":{"totalTime":12},"subPath":[
                    {"trafficType":1,"sectionTime":5,"startName":"삼동","endName":"이매","wayCode":1,
                        "way":"이매","lane":[{"name":"경강선"}],
                        "passStopList":{"stations":[{"stationName":"삼동"},{"stationName":"이매"}]}},
                    {"trafficType":1,"sectionTime":4,"startName":"이매","endName":"모란","wayCode":2,
                        "lane":[{"name":"수인분당선"}]}
                ]}
            ]}}""",
            RouteResponse::class.java
        ).result?.path.orEmpty().mapNotNull { it.toRoute() },
        "삼동"
    )

    private fun lastTrain(direction: String, terminal: String, heading: String) = gson.fromJson(
        """{"statnNm":"삼동","subwayId":"1081","updnLine":"$direction","bstatnNm":"$terminal",
            "trainLineNm":"${terminal}행 - ${heading}방면","btrainSttus":"일반","lstcarAt":"1",
            "recptnDt":"2026-11-22 23:26:10","barvlDt":"120","arvlMsg2":"2번째 전","arvlCd":"99"}""",
        RealtimeArrival::class.java
    )

    private val towardHome = lastTrain("상행", "판교", "이매")
    private val awayFromHome = lastTrain("하행", "여주", "경기광주")
    private val both = listOf(awayFromHome, towardHome)

    @Test
    fun onlyTheLastTrainTowardHomeCountsWhenTheWayHomeIsKnown() {
        assertEquals(listOf(towardHome), lastTrainRows(both, Homebound.Rides(legs)))
    }

    @Test
    fun aLastTrainLeavingAwayFromHomeAloneDoesNotAlert() {
        assertEquals(emptyList<RealtimeArrival>(), lastTrainRows(listOf(awayFromHome), Homebound.Rides(legs)))
    }

    @Test
    fun noTrainFromThisStationLeadsHome() {
        assertEquals(emptyList<RealtimeArrival>(), lastTrainRows(both, Homebound.Rides(emptyList())))
    }

    @Test
    fun nearHomeNeverAlerts() {
        assertNull(lastTrainRows(both, Homebound.NearHome))
    }

    @Test
    fun everyDirectionCountsWithoutAHome() {
        assertEquals(both, lastTrainRows(both, Homebound.NoHome))
    }

    @Test
    fun everyDirectionCountsWhenTheWayHomeCannotBeChecked() {
        assertEquals(both, lastTrainRows(both, Homebound.Unavailable("offline")))
        assertEquals(both, lastTrainRows(both, null))
    }
}
