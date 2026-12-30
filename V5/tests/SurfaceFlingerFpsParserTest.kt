package com.kamandar.app.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SurfaceFlingerFpsParserTest {
    @Test fun parsesOnlyMatchingGameLayer() {
        val dump = """
            layerName = SurfaceView[com.example.game/com.example.Main]@0(BLAST)#1
            totalFrames = 120
            averageFPS = 60.0
            layerName = StatusBar#2
            totalFrames = 300
        """.trimIndent()
        val parsed = SurfaceFlingerFpsParser.parse(dump, "com.example.game")
        assertEquals(1, parsed.size)
        assertEquals(120L, parsed.first().totalFrames)
        assertTrue(parsed.first().layerName.contains("com.example.game"))
    }

    @Test fun returnsEmptyWhenGameLayerIsMissing() {
        val dump = "layerName = StatusBar#2\ntotalFrames = 300"
        assertTrue(SurfaceFlingerFpsParser.parse(dump, "com.example.game").isEmpty())
    }
}
