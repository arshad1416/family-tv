package app.familytv.rdplus

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PlusGateTest {
    @Before @After fun reset() = PlusGate.off()

    @Test fun startsOff() = assertFalse(PlusGate.enabled)

    @Test fun onlyAPairedTvWithPlusTurnsItOn() {
        PlusGate.apply(paired = true, plus = true)
        assertTrue(PlusGate.enabled)
    }

    @Test fun anythingElseKeepsItOffOrTurnsItOff() {
        for ((paired, plus) in listOf(true to false, true to null, false to true, false to false, false to null)) {
            PlusGate.apply(paired = true, plus = true)
            PlusGate.apply(paired, plus)
            assertFalse("paired=$paired plus=$plus", PlusGate.enabled)
        }
    }

    @Test fun offIsImmediate() {
        PlusGate.apply(paired = true, plus = true)
        PlusGate.off()
        assertFalse(PlusGate.enabled)
    }
}
