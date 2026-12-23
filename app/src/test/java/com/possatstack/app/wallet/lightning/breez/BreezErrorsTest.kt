package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.SdkException
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BreezErrorsTest {
    private fun assertReason(
        expected: LightningUnavailableReason,
        exception: Exception,
    ) {
        assertEquals(expected, exception.unavailableReason())
        assertEquals(WalletError.LightningUnavailable(expected), exception.toLightningError())
    }

    @Test
    fun `api key problems are recognised in every form the sdk reports them`() {
        listOf(
            SdkException.Generic("Missing Breez API key"),
            SdkException.Generic("Could not base64 decode the Breez API key: InvalidByte"),
            SdkException.Generic("Invalid certificate for Breez API key: Error"),
            SdkException.InvalidInput("Invalid api key"),
            SdkException.NetworkException("(Breez: Some(\"x\")) Failed parse API key: bad"),
        ).forEach { assertReason(LightningUnavailableReason.INVALID_API_KEY, it) }
    }

    @Test
    fun `connectivity problems become no network`() {
        assertReason(LightningUnavailableReason.NO_NETWORK, SdkException.NetworkException("timeout"))
        assertReason(LightningUnavailableReason.NO_NETWORK, SdkException.ChainServiceException("503"))
    }

    @Test
    fun `connectivity problems wrapped by the spark layer become no network`() {
        listOf(
            "Service error: service provider error: authentication error: network error: Request error: " +
                "error sending request for url (https://example.com) : client error (Connect) : dns error",
            "Service error: transport error",
            "Operation timed out",
        ).forEach { assertReason(LightningUnavailableReason.NO_NETWORK, SdkException.SparkException(it)) }
    }

    @Test
    fun `other sdk problems become sdk error`() {
        assertReason(LightningUnavailableReason.SDK_ERROR, SdkException.StorageException("disk full"))
        assertReason(LightningUnavailableReason.SDK_ERROR, SdkException.SparkException("invalid leaf"))
    }

    @Test
    fun `wallet errors pass through and unknown errors keep their cause`() {
        val unknown = IllegalStateException("boom")
        assertEquals(WalletError.NoWallet, WalletError.NoWallet.toLightningError())
        assertEquals(WalletError.Unknown(unknown), unknown.toLightningError())
        assertEquals(
            WalletError.InsufficientFunds,
            SdkException.InsufficientFunds(null).toLightningError(),
        )
    }

    @Test
    fun `log text never carries the api key`() {
        val text = SdkException.NetworkException("Some(\"SECRET\") Failed parse API key").describeWithout("SECRET")
        assertFalse(text.contains("SECRET"))
        assertFalse(BreezSettings.of("mainnet", "SECRET", java.io.File("x")).toString().contains("SECRET"))
    }
}
