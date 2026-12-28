package vn.sanve.be.core

object AlertPolicy {
    fun shouldAlert(cheapest: Flight, threshold: Long, notifiedPrice: Long?): Boolean =
        cheapest.price < threshold && (notifiedPrice == null || cheapest.price < notifiedPrice)
}
