package com.possatstack.app

import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BrandTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun launcherShowsTheProductName() {
        assertEquals("Marchavo", context.applicationInfo.loadLabel(context.packageManager).toString())
    }

    @Test
    fun launcherIconAdaptsToEveryShapeAndToThemedIcons() {
        val icon = context.applicationInfo.loadIcon(context.packageManager)

        assertTrue(icon is AdaptiveIconDrawable)
        val adaptive = icon as AdaptiveIconDrawable
        assertNotNull(adaptive.background)
        assertNotNull(adaptive.foreground)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) assertNotNull(adaptive.monochrome)
    }

    @Test
    fun applicationIdKeepsTheWalletOfInstalledApps() {
        assertTrue(context.packageName.startsWith("com.possatstack.app"))
    }
}
