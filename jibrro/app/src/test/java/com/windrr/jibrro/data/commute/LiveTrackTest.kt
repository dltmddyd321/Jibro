package com.windrr.jibrro.data.commute

import com.google.gson.Gson
import com.windrr.jibrro.data.model.RealtimeArrival
import com.windrr.jibrro.data.model.SubwayStation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTrackTest {
    private val gson = Gson()

    private fun row(
        trainNo: String,
        arvlCd: String,
        message: String = "",
        at: String = "",
        updn: String = "상행",
        station: String = "모란",
        subwayId: String = "1075"
    ) = gson.fromJson(
        """{"statnNm":"$station","subwayId":"$subwayId","updnLine":"$updn","btrainNo":"$trainNo",
            "bstatnNm":"청량리","arvlCd":"$arvlCd","arvlMsg2":"$message","arvlMsg3":"$at",
            "barvlDt":"0","lstcarAt":"0"}""",
        RealtimeArrival::class.java
    )

    private fun station(code: String, name: String, line: String = "수인분당선") =
        SubwayStation(line, name, "", "", "", code, "", "", 0.0, 0.0)

    // Simplified line: up trains reach 모란 from 태평 → 가천대 … (higher codes).
    private val line = listOf(
        station("K220", "수진"), station("K221", "신흥"), station("K222", "모란"),
        station("K223", "태평"), station("K224", "가천대"), station("K225", "복정"), station("K226", "수서")
    )

    @Test
    fun positionsFollowTheArrivalCodes() {
        assertEquals(0f, trackPosition(row("1", "1"))!!, 0f)
        assertEquals(1f, trackPosition(row("1", "5"))!!, 0f)
        assertEquals(3f, trackPosition(row("1", "99", "[3]번째 전역 (복정)"))!!, 0f)
        assertNull(trackPosition(row("1", "2")))
    }

    @Test
    fun onlyTrainsOfTheSameLineAndDirectionWithinFourStopsAreTracked() {
        val trains = trackTrains(
            listOf(
                row("A", "99", "[3]번째 전역 (복정)", "복정"),
                row("B", "5", at = "태평"),
                row("C", "99", "[2]번째 전역 (신흥)", "신흥", updn = "하행"),
                row("D", "99", "[6]번째 전역 (오리)", "오리"),
                row("E", "1", subwayId = "1008")
            ),
            "모란역", "1075", "상행"
        )
        assertEquals(listOf("B", "A"), trains.map { it.trainNo })
    }

    @Test
    fun stationNamesComeFromTheLineOrderConfirmedByATrain() {
        val trains = trackTrains(listOf(row("A", "99", "[3]번째 전역 (복정)", "복정")), "모란", "1075", "상행")
        assertEquals(
            listOf("모란", "태평", "가천대", "복정", "수서"),
            trackStations(line, "수인분당선", "모란", trains)
        )
    }

    @Test
    fun theOtherDirectionReadsTheLineTheOtherWay() {
        val trains = trackTrains(
            listOf(row("A", "5", at = "신흥", updn = "하행")), "모란", "1075", "하행"
        )
        assertEquals(listOf("모란", "신흥", "수진", null, null), trackStations(line, "수인분당선", "모란", trains))
    }

    @Test
    fun withoutAConfirmingTrainOnlyReportedStationsAreNamed() {
        val conflicting = trackTrains(listOf(row("A", "99", "[2]번째 전역 (수서)", "수서")), "모란", "1075", "상행")
        assertEquals(listOf("모란", null, "수서", null, null), trackStations(line, "수인분당선", "모란", conflicting))
        assertEquals(listOf("모란", null, null, null, null), trackStations(line, "수인분당선", "모란", emptyList()))
    }

    @Test
    fun upTrainsArriveOnTheRight() {
        assertTrue(boardingOnRight("상행"))
        assertTrue(boardingOnRight("내선"))
        assertFalse(boardingOnRight("하행"))
        assertFalse(boardingOnRight("외선"))
    }
}
