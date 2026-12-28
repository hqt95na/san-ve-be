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

enum class ScreenKind { HOME, FORM, RESULTS, OTHER }
