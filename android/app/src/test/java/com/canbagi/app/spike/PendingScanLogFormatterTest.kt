package com.canbagi.app.spike

import org.junit.Assert.assertEquals
import org.junit.Test

class PendingScanLogFormatterTest {

    @Test
    fun formatHit_producesDeterministicSummaryWithAndWithoutNulls() {
        assertEquals(
            "hit=#3 cbType=1 results=2 seq=14 rssi=-68",
            PendingScanLogFormatter.formatHit(3, 1, 2, 14, -68)
        )
        assertEquals(
            "hit=#1 cbType=1 results=0 seq=NA rssi=NA",
            PendingScanLogFormatter.formatHit(1, 1, 0, null, null)
        )
    }
}
