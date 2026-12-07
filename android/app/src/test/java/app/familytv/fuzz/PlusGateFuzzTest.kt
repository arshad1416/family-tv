package app.familytv.fuzz

import app.familytv.portal.DeviceConfig
import app.familytv.portal.HeartbeatResponse
import app.familytv.rdplus.PlusGate
import com.google.gson.Gson
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Plus switch comes on only for a paired TV the portal answered with a real JSON `true`; every other value reads as off. */
class PlusGateFuzzTest {
    private val gson = Gson()

    @After fun reset() = PlusGate.off()

    private val notTrue = listOf(
        "false", "null", "\"true\"", "\"TRUE\"", "\"True\"", "\"yes\"", "\"1\"", "\"on\"", "\"\"", "1", "0", "-1", "1.0", "2", "[]", "[true]", "{}", "{\"a\":true}",
        "\"\\u0074rue\"", "\" true\"", "\"true \"",
    )

    private fun enabled(paired: String, plus: String?): Boolean {
        val json = """{"paired":$paired${if (plus != null) ""","plus":$plus""" else ""}}"""
        val config = runCatching { gson.fromJson(json, DeviceConfig::class.java) }.getOrNull()
        val beat = runCatching { gson.fromJson("""{"paired":$paired,"commands":[]${if (plus != null) ""","plus":$plus""" else ""}}""", HeartbeatResponse::class.java) }.getOrNull()
        PlusGate.off()
        config?.let { PlusGate.apply(it.paired, it.plus) }
        val fromConfig = PlusGate.enabled
        PlusGate.off()
        beat?.let { PlusGate.apply(it.paired, it.plus) }
        assertEquals("config and heartbeat disagree for paired=$paired plus=$plus", fromConfig, PlusGate.enabled)
        return fromConfig
    }

    @Test fun aPairedTvWithARealTrueTurnsItOn() = assertTrue(enabled("true", "true"))

    @Test fun everyOtherValueOfPlusStaysOff() {
        notTrue.forEach { assertFalse("plus=$it", enabled("true", it)) }
        assertFalse("plus missing", enabled("true", null))
    }

    @Test fun everyOtherValueOfPairedStaysOff() {
        notTrue.forEach { assertFalse("paired=$it", enabled(it, "true")) }
        assertFalse(enabled("false", "true"))
    }

    @Test fun brokenJsonOrAWrongShapeNeverTurnsItOn() {
        listOf("", "{", "[]", "null", "\"plus\":true", "{\"paired\":true,\"plus\":", "{\"paired\":true,\"plus\":tru}", "{\"paired\":true,\"plus\":truee}").forEach { json ->
            PlusGate.off()
            runCatching { gson.fromJson(json, DeviceConfig::class.java) }.getOrNull()?.let { PlusGate.apply(it.paired, it.plus) }
            assertFalse("'$json'", PlusGate.enabled)
        }
    }

    @Test fun anAnswerThatSaysNotPairedOrNothingTurnsItOffAgain() {
        PlusGate.apply(paired = true, plus = true)
        assertTrue(PlusGate.enabled)
        PlusGate.apply(paired = true, plus = null)
        assertFalse(PlusGate.enabled)
        PlusGate.apply(paired = true, plus = true)
        PlusGate.apply(paired = false, plus = true)
        assertFalse(PlusGate.enabled)
        PlusGate.apply(paired = true, plus = true)
        PlusGate.off()
        assertFalse(PlusGate.enabled)
    }
}
