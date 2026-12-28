package vn.sanve.be

import vn.sanve.be.core.BeScreen
import vn.sanve.be.core.Clickable
import vn.sanve.be.core.ScreenKind

private val DATE_TAB = Regex("""(?:T[2-7]|CN), (\d{2})/(\d{2})\n.+""")

/** Index in [BeScreen.nodes] of the node to click, or null when the target is not on this screen. */
fun Clickable.indexIn(screen: BeScreen): Int? {
    val (kind, matches) = when (this) {
        Clickable.TravelTile -> ScreenKind.HOME to labelled("Vé đi lại")
        Clickable.PlaneTab -> ScreenKind.FORM to labelled("Máy bay")
        Clickable.SearchButton -> ScreenKind.FORM to labelled("Tìm vé máy bay")
        is Clickable.Date -> ScreenKind.RESULTS to { label: String ->
            DATE_TAB.matchEntire(label)?.destructured
                ?.let { (day, month) -> day.toInt() == this.day && month.toInt() == this.month } ?: false
        }
    }
    if (screen.kind != kind) return null
    return screen.nodes.indexOfFirst { matches(it.label.replace('\u00a0', ' ').trim()) }.takeIf { it >= 0 }
}

private fun labelled(expected: String) = { label: String -> label == expected }
