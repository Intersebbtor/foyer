package app.foyer.tv.system

import app.foyer.tv.core.UpdateOffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UpdateOfferTest {
    private val offer = UpdateOffer("1.2.0")

    @Test fun laterHoldsUntilNextUse() {
        val later = offer.later()
        assertFalse(later.ask)
        assertTrue(later.nextUse().ask)
    }

    @Test fun cancellingAndroidsDialogCountsAsLater() {
        val c = offer.started().cancelled()
        assertFalse(c.ask)
        assertFalse(c.running)
    }

    @Test fun requiredUpdateCannotBePostponed() {
        val r = offer.copy(required = true)
        assertEquals(r, r.later())
        assertTrue(r.started().cancelled().ask)
    }

    @Test fun failedRequiredUpdateLetsTheUserGoOn() {
        val f = offer.copy(required = true).started().failed("no space")
        assertTrue(f.ask && f.canPostpone)
        assertFalse(f.later().ask)
    }
}
