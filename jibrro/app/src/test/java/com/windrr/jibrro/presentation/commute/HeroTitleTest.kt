package com.windrr.jibrro.presentation.commute

import org.junit.Assert.assertEquals
import org.junit.Test

class HeroTitleTest {
    @Test
    fun aSetDestinationIsShownEvenNearHome() {
        assertEquals(HeroTitle("DESTINATION", "모란역"), heroTitle("모란", nearHome = true))
        assertEquals(HeroTitle("DESTINATION", "서울역"), heroTitle("서울역", nearHome = false))
    }

    @Test
    fun nearHomeWithoutDestinationIsHome() {
        assertEquals(HeroTitle("AT HOME", "우리집"), heroTitle(null, nearHome = true))
    }

    @Test
    fun otherwiseHeadingHome() {
        assertEquals(HeroTitle("HOME BOUND", "집으로"), heroTitle(null, nearHome = false))
        assertEquals(HeroTitle("HOME BOUND", "집으로"), heroTitle("", nearHome = false))
    }
}
