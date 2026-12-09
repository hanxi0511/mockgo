package com.mockgo.app

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import com.mockgo.app.core.data.GeocodingRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSearchAndGeocoderTest {

    @Test
    fun verifyRealPlaceSearchesInForegroundApp() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        // Launch launcher activity so MIUI/HyperOS keeps the test process in foreground (unfrozen)
        ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let { intent ->
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        }
        delay(800)

        val repo = GeocodingRepository(ctx)

        val intersectionResults = repo.search("锦业一路与丈八四路")
        Log.i(
            "MockGoDeviceTest",
            "search(锦业一路与丈八四路) count=${intersectionResults.size} first=${intersectionResults.firstOrNull()}"
        )
        assertTrue(
            "Expected synthesized intersection result first, got: ${intersectionResults.firstOrNull()}",
            intersectionResults.firstOrNull()?.name?.contains("锦业一路") == true
        )

        val companyResults = repo.search("陕西省移动公司")
        Log.i(
            "MockGoDeviceTest",
            "search(陕西省移动公司) count=${companyResults.size} results=${companyResults.take(3)}"
        )
        assertTrue(
            "Expected relaxed 陕西移动 results instead of bare provincial fallback, got: $companyResults",
            companyResults.any { it.name.contains("移动") && it.address != "陕西省" }
        )
    }
}
