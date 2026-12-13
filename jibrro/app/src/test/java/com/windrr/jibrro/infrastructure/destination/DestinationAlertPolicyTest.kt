package com.windrr.jibrro.infrastructure.destination

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DestinationAlertPolicyTest {
    private fun stations(away: Int, meters: Double = 1_500.0) = ApproachFix(meters, away)
    private fun meters(distance: Double) = ApproachFix(distance, null)

    @Test
    fun escalatesThroughEveryStageByStationCount() {
        val policy = DestinationAlertPolicy()
        assertNull(policy.update(stations(5, 6_000.0)))
        assertEquals(AlertStage.HEADS_UP, policy.update(stations(3, 4_000.0)))
        assertEquals(AlertStage.PREPARE, policy.update(stations(2, 2_500.0)))
        assertEquals(AlertStage.NEXT_STOP, policy.update(stations(1, 1_200.0)))
        assertEquals(AlertStage.ARRIVED, policy.update(stations(0, 120.0)))
    }

    @Test
    fun firesEachStageOnlyOnceDespiteJitter() {
        val policy = DestinationAlertPolicy()
        assertEquals(AlertStage.PREPARE, policy.update(stations(2)))
        assertNull(policy.update(stations(3)))
        assertNull(policy.update(stations(2)))
        assertEquals(AlertStage.NEXT_STOP, policy.update(stations(1)))
        assertNull(policy.update(stations(2)))
        assertNull(policy.update(stations(1)))
    }

    @Test
    fun rearmsAfterClearlyMovingAway() {
        val policy = DestinationAlertPolicy()
        assertEquals(AlertStage.NEXT_STOP, policy.update(stations(1)))
        assertNull(policy.update(stations(3)))          // two stages back: re-armed
        assertEquals(AlertStage.PREPARE, policy.update(stations(2)))
        assertNull(policy.update(meters(3_000.0)))      // out of range resets everything
        assertEquals(AlertStage.HEADS_UP, policy.update(meters(1_900.0)))
    }

    @Test
    fun skippedStagesJumpStraightToTheMostUrgent() {
        val policy = DestinationAlertPolicy()
        assertNull(policy.update(meters(5_000.0)))
        assertEquals(AlertStage.NEXT_STOP, policy.update(meters(450.0)))
    }

    @Test
    fun fallsBackToDistanceWithoutStationData() {
        val policy = DestinationAlertPolicy()
        assertEquals(AlertStage.HEADS_UP, policy.update(meters(2_000.0)))
        assertEquals(AlertStage.PREPARE, policy.update(meters(999.0)))
        assertEquals(AlertStage.NEXT_STOP, policy.update(meters(480.0)))
        assertEquals(AlertStage.ARRIVED, policy.update(meters(200.0)))
    }

    @Test
    fun nearestStationIsDestinationButStillFarMeansNextStop() {
        assertEquals(AlertStage.NEXT_STOP, DestinationAlertPolicy().stageFor(stations(0, 700.0)))
    }

    @Test
    fun settingADestinationWhileStandingThereIsNotAnArrival() {
        val policy = DestinationAlertPolicy()
        assertNull(policy.update(meters(100.0)))
        assertNull(policy.update(meters(80.0)))
    }

    @Test
    fun ignoresInvalidDistances() {
        assertNull(DestinationAlertPolicy().update(meters(Double.NaN)))
        assertNull(DestinationAlertPolicy().update(meters(-1.0)))
    }

    @Test
    fun announcementsSoundLikeSubwayAnnouncements() {
        assertEquals("다음 역은 모란역, 내리실 역입니다.", announcement(AlertStage.NEXT_STOP, "모란", 1))
        assertEquals("모란역까지 두 정거장 남았습니다.", announcement(AlertStage.PREPARE, "모란", 2))
        assertEquals("모란역에 도착했습니다. 문이 닫히기 전에 지금 바로 내리세요.", announcement(AlertStage.ARRIVED, "모란역", 0))
        assertNull(announcement(AlertStage.HEADS_UP, "모란", 3))
    }

    @Test
    fun progressCountsStationsThenFallsBackToDistance() {
        assertEquals(TripProgress(3, 5, "2정거장"), tripProgress(stations(2), startStations = 5, startMeters = 6_000.0))
        assertEquals(TripProgress(5, 5, "곧 도착"), tripProgress(stations(0), startStations = 5, startMeters = 6_000.0))
        assertEquals(TripProgress(75, 100, "1.0km"), tripProgress(meters(1_000.0), startStations = null, startMeters = 4_000.0))
    }

    @Test
    fun notificationTextNamesStationsOrDistance() {
        assertEquals("다음 역에서 내리세요" to "다음 역은 모란역이에요.", alertText(AlertStage.NEXT_STOP, "모란", stations(1)))
        assertEquals("곧 내릴 준비를 하세요" to "모란역까지 2정거장 전이에요.", alertText(AlertStage.PREPARE, "모란", stations(2)))
        assertEquals("목적지에 가까워지고 있어요" to "모란역까지 1.9km이에요.", alertText(AlertStage.HEADS_UP, "모란", meters(1_900.0)))
        assertEquals("모란역 도착! 지금 내리세요" to "문이 닫히기 전에 서둘러 내리세요.", alertText(AlertStage.ARRIVED, "모란", stations(0, 80.0)))
    }

    // --- Hardening: cases where the loud alarm used to never ring ---

    @Test
    fun arrivalRingsWhenTheNextStopAlarmWasSkipped() {
        // Underground, fixes jump from three stations out straight to the platform.
        val policy = DestinationAlertPolicy()
        assertEquals(AlertStage.HEADS_UP, policy.update(stations(3, 4_000.0)))
        assertEquals(AlertStage.ARRIVED, policy.update(stations(0, 120.0)))
        assertTrue(policy.ringOnArrival)
    }

    @Test
    fun arrivalRingsWhenTheNextStopAlarmTimedOutUnanswered() {
        val policy = DestinationAlertPolicy()
        assertEquals(AlertStage.NEXT_STOP, policy.update(stations(1)))
        assertTrue(policy.ringOnArrival)
    }

    @Test
    fun arrivalStaysQuietOnlyAfterTheRiderSilencedTheNextStopAlarm() {
        val policy = DestinationAlertPolicy()
        policy.update(stations(1))
        policy.nextStopAcknowledged = true
        assertFalse(policy.ringOnArrival)
        policy.alarmOnArrival = true // "wake me again on arrival"
        assertTrue(policy.ringOnArrival)
    }

    @Test
    fun aWrongStationCountNeverHidesWhatTheDistanceSays() {
        // 공항철도 마곡나루 is coded A042, so numbering counts 39 stations from 홍대입구 (A03).
        val policy = DestinationAlertPolicy()
        assertEquals(AlertStage.HEADS_UP, policy.update(ApproachFix(1_800.0, 39)))
        assertEquals(AlertStage.NEXT_STOP, policy.update(ApproachFix(450.0, 39)))
    }

    @Test
    fun theMoreUrgentOfStationsAndDistanceWins() {
        assertEquals(AlertStage.NEXT_STOP, DestinationAlertPolicy().stageFor(ApproachFix(1_500.0, 1)))
        assertEquals(AlertStage.NEXT_STOP, DestinationAlertPolicy().stageFor(ApproachFix(450.0, 3)))
    }

    @Test
    fun aRoughFixAtTheDestinationWakesButDoesNotEndTheTrip() {
        assertEquals(AlertStage.NEXT_STOP, DestinationAlertPolicy().stageFor(ApproachFix(100.0, 0, accuracyMeters = 1_200.0)))
        assertEquals(AlertStage.ARRIVED, DestinationAlertPolicy().stageFor(ApproachFix(100.0, 0, accuracyMeters = 25.0)))
    }

    @Test
    fun backupAlarmRingsAboutOneStationEarlyWhenLocationGoesQuiet() {
        val lastFix = stations(3, 3_500.0)
        assertEquals(240_000L, DestinationAlertPolicy.backupDelayMillis(lastFix))
        val policy = DestinationAlertPolicy()
        policy.update(lastFix)
        assertFalse(policy.backupDue(lastFix, silentMillis = 200_000L))
        assertTrue(policy.backupDue(lastFix, silentMillis = 240_000L))
    }

    @Test
    fun backupAlarmUsesDistanceWhenTheStationCountIsUntrustworthyAndNeverRingsOnShortGaps() {
        assertEquals(240_000L, DestinationAlertPolicy.backupDelayMillis(ApproachFix(2_600.0, 39)))
        assertEquals(90_000L, DestinationAlertPolicy.backupDelayMillis(stations(1, 900.0)))
    }

    @Test
    fun noBackupOnceTheNextStopAlarmHasRung() {
        val policy = DestinationAlertPolicy()
        policy.update(stations(1))
        assertFalse(policy.backupDue(stations(1), silentMillis = 10 * 60_000L))
    }

    @Test
    fun afterABackupAlarmTheRealNextStopFixStaysQuietButArrivalStillRings() {
        val policy = DestinationAlertPolicy()
        policy.update(stations(3, 3_500.0))
        policy.markBackupRung()
        assertNull(policy.update(stations(1)))
        assertEquals(AlertStage.ARRIVED, policy.update(stations(0, 100.0)))
        assertTrue(policy.ringOnArrival)
    }
}
