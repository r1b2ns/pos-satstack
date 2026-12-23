package com.possatstack.app.wallet.dollar

@JvmInline
value class DollarAmount(val micros: Long) : Comparable<DollarAmount> {
    val cents: Long
        get() = micros / MICROS_PER_CENT

    override fun compareTo(other: DollarAmount): Int = micros.compareTo(other.micros)

    operator fun minus(other: DollarAmount): DollarAmount = DollarAmount(micros - other.micros)

    operator fun plus(other: DollarAmount): DollarAmount = DollarAmount(micros + other.micros)

    companion object {
        const val MICROS_PER_CENT = 10_000L
        val ZERO = DollarAmount(0)

        fun ofCents(cents: Long): DollarAmount = DollarAmount(Math.multiplyExact(cents, MICROS_PER_CENT))
    }
}
