package com.windrr.jibrro.infrastructure.destination

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.windrr.jibrro.data.model.SubwayStation
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class StationProgressTest {
    private val stations: List<SubwayStation> by lazy {
        val root = Gson().fromJson(File("src/main/assets/stationList.json").readText(), JsonObject::class.java)
        val list = root.entrySet().first { it.value.isJsonArray }.value
        Gson().fromJson(list, Array<SubwayStation>::class.java).toList()
    }

    private fun station(line: String, name: String) = stations.first { it.line == line && it.name == name }

    @Test
    fun parsesPlainPrefixedAndBranchCodes() {
        assertEquals(StationCode("", 827, 0), StationCode.parse("827"))
        assertEquals(StationCode("K", 225, 0), StationCode.parse("K225"))
        assertEquals(StationCode("", 211, 2), StationCode.parse("211-2"))
        assertNull(StationCode.parse("역"))
    }

    @Test
    fun countsStationsOnStraightLines() {
        assertEquals(3, stationsBetween("8호선", "824", "827"))
        assertEquals(0, stationsBetween("8호선", "827", "827"))
        assertEquals(2, stationsBetween("수인분당선", "K227", "K225"))
    }

    @Test
    fun takesTheShortWayAroundLine2AndCountsBranches() {
        assertEquals(2, stationsBetween("2호선", "201", "242"))     // 시청 ↔ 아현 the short way around the loop
        assertEquals(3, stationsBetween("2호선", "211-3", "211"))   // branch back to its junction
        assertEquals(4, stationsBetween("2호선", "211-1", "214"))   // branch, junction, then main line
    }

    @Test
    fun refusesToCompareDifferentlyNumberedSections() {
        assertNull(stationsBetween("1호선", "P142", "150"))
    }

    @Test
    fun locatesRiderThreeStationsBeforeMoranOnLine8() {
        val start = station("8호선", "단대오거리")
        val position = locateOnLine(start.lat, start.lng, "모란", stations)
        assertNotNull(position)
        assertEquals("8호선", position!!.line)
        assertEquals("단대오거리", position.nearestStation)
        assertEquals(3, position.stationsAway)
    }

    @Test
    fun picksTheLineTheRiderIsActuallyOnAtTransferDestinations() {
        val start = station("수인분당선", "이매")
        val position = locateOnLine(start.lat, start.lng, "모란", stations)!!
        assertEquals("수인분당선", position.line)
        assertEquals(2, position.stationsAway)
    }

    @Test
    fun givesUpWhenNoStationIsNearby() {
        assertNull(locateOnLine(37.0, 126.0, "모란", stations))
    }
}
