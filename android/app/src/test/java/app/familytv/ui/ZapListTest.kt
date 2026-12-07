package app.familytv.ui

import app.familytv.data.ChannelEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZapListTest {
    private fun ch(source: String, stream: String, category: String = "c") = ChannelEntity(source, stream, "Channel $stream", 1, null, category, null, null, 0, 0)

    @Test
    fun thePlayerTakesTheListItsChannelWasPickedFromOnce() {
        val list = listOf(ch("a", "1", "news"), ch("b", "1", "sport"), ch("a", "2", "films"))
        ZapList.offer(list[1], list)
        assertEquals(list, ZapList.take("b", "1"))
        assertNull(ZapList.take("b", "1"))
    }

    @Test
    fun aPlayerOpenedOnAnotherChannelGetsNothingAndTheOfferIsDropped() {
        val list = listOf(ch("a", "1"), ch("a", "2"))
        ZapList.offer(list[0], list)
        assertNull(ZapList.take("a", "9"))
        assertNull(ZapList.take("a", "1"))
        ZapList.offer(list[0], list)
        assertNull(ZapList.take("a", null))
    }

    @Test
    fun aListOfOneOrWithoutThePickedChannelIsNotKept() {
        val one = ch("a", "1")
        ZapList.offer(one, listOf(one))
        assertNull(ZapList.take("a", "1"))
        ZapList.offer(one, listOf(ch("a", "2"), ch("a", "3")))
        assertNull(ZapList.take("a", "1"))
    }

    @Test
    fun aChannelListedTwiceIsKeptOnce() {
        val a = ch("a", "1")
        val b = ch("a", "2")
        ZapList.offer(a, listOf(a, b, a))
        assertEquals(listOf(a, b), ZapList.take("a", "1"))
    }
}
