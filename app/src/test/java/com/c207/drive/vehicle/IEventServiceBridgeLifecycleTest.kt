package com.c207.drive.vehicle

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import com.c207.drive.system.SysVarAdapter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IEventServiceBridgeLifecycleTest {
    private class LatchSysVarProvider(private val latch: CountDownLatch) : ContentProvider() {
        override fun onCreate(): Boolean = true
        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            latch.countDown()
            return MatrixCursor(arrayOf("keyname", "keyvalue")).apply {
                addRow(arrayOf(selectionArgs?.firstOrNull() ?: "k", "0"))
            }
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }

    @Test
    fun startStopStartDoesNotThrowAndExecutesWorkAfterRestart() {
        val latch = CountDownLatch(1)
        val provider = LatchSysVarProvider(latch)
        provider.attachInfo(RuntimeEnvironment.getApplication(), null)
        ShadowContentResolver.registerProviderInternal("com.szchoiceway.eventcenter.SysVarProvider", provider)

        val context = RuntimeEnvironment.getApplication()
        val bridge = IEventServiceBridge(context, SysVarAdapter())

        bridge.start()
        bridge.stop()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        bridge.start()
        bridge.setCanGatherStreamEnabled(true, busIndex = 1)
        bridge.setMonitoringEnabled(true)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(
            "worker should execute dispatched polling work after stop() -> start()",
            latch.await(3, TimeUnit.SECONDS)
        )
        bridge.stop()
    }
}
