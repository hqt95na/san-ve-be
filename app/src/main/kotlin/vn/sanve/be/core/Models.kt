package vn.sanve.be.core

import java.time.LocalDate

data class UiNode(
    val label: String,
    val scrollable: Boolean,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

data class Flight(
    val date: LocalDate,
    val departure: String,
    val arrival: String,
    val airline: String,
    val price: Long,
)

data class DateTab(val day: Int, val month: Int, val status: String)

data class ResultsHeader(val route: String, val date: LocalDate, val passengers: Int)

/** [route] is written as in the header of Be's results. */
data class Trip(val route: String, val passengers: Int) {
    val origin: String get() = route.substringBefore(" - ")
    val destination: String get() = route.substringAfter(" - ")

    fun describe(): String = "${route.replace(" - ", " → ")}, $passengers hành khách"

    companion object {
        val DEFAULT = Trip("Hồ Chí Minh - Vinh", 2)
    }
}

enum class ScreenKind { HOME, FORM, RESULTS, OTHER }
