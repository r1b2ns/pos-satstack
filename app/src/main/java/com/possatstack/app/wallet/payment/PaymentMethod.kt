package com.possatstack.app.wallet.payment

/** User-facing payment options the merchant can accept. */
sealed interface PaymentMethod {
    val id: String
    val displayName: String

    data object Lightning : PaymentMethod {
        override val id = "lightning"
        override val displayName = "Lightning"
    }
}
