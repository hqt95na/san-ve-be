package vn.sanve.be

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import vn.sanve.be.core.BeScreen
import vn.sanve.be.core.Clickable
import vn.sanve.be.core.FixtureLoader

class ClickTargetTest {
    private val home = BeScreen(FixtureLoader.load("home.xml"))
    private val form = BeScreen(FixtureLoader.load("form.xml"))
    private val results = BeScreen(FixtureLoader.load("results_2801_top.xml"))
    private val screens = listOf(home, form, results)

    private fun assertOnlyOn(screen: BeScreen, target: Clickable, label: String) {
        assertEquals(label, screen.nodes[target.indexIn(screen)!!].label)
        (screens - screen).forEach { assertNull(target.indexIn(it)) }
    }

    @Test
    fun `travel tile is found on home, not the form header`() =
        assertOnlyOn(home, Clickable.TravelTile, "Vé đi lại")

    @Test
    fun `plane tab is matched despite its no-break space`() =
        assertOnlyOn(form, Clickable.PlaneTab, "Máy\u00a0bay")

    @Test
    fun `search button is found on the form`() =
        assertOnlyOn(form, Clickable.SearchButton, "Tìm vé máy bay")

    @Test
    fun `date is matched by day and month whatever its status`() {
        assertOnlyOn(results, Clickable.Date(28, 1), "T5, 28/01\n4.737k")
        assertOnlyOn(results, Clickable.Date(30, 1), "T7, 30/01\nXem")
    }

    @Test
    fun `date without a visible tab is not found`() =
        assertNull(Clickable.Date(1, 2).indexIn(results))
}
