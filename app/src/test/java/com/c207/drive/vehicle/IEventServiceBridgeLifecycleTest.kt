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
    private open class LatchSysVarProvider(private val latch: CountDownLatch) : ContentProvider() {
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

    @Test fun productionActivityOwnsCanAndObservesAccWhileStopped() {
        val context = RuntimeEnvironment.getApplication()
        val shadow = Shadows.shadowOf(context)
        val main = Shadows.shadowOf(Looper.getMainLooper())
        val capture = java.util.concurrent.atomic.AtomicInteger(0)
        val factoryObserved = CountDownLatch(1)
        val provider = object : LatchSysVarProvider(CountDownLatch(0)) {
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                selectionArgs: Array<out String>?, sortOrder: String?): Cursor =
                MatrixCursor(arrayOf("keyvalue")).apply {
                    val value = capture.get()
                    addRow(arrayOf(value.toString()))
                    if (value == 2 && selectionArgs?.firstOrNull() == "KSW_COLLECT_CAN_DATA_SWITCH_INDEX") {
                        factoryObserved.countDown()
                    }
                }
        }
        provider.attachInfo(context, null)
        ShadowContentResolver.registerProviderInternal("com.szchoiceway.eventcenter.SysVarProvider", provider)
        shadow.setComponentNameAndServiceForBindServiceForIntent(
            android.content.Intent("com.szchoiceway.eventcenter.EventService").setPackage("com.szchoiceway.eventcenter"),
            android.content.ComponentName("com.szchoiceway.eventcenter", "EventService"), android.os.Binder()
        )
        val activity = org.robolectric.Robolectric.buildActivity(com.c207.drive.MainActivity::class.java).setup()
        fun requests() = shadow.broadcastIntents.filter { it.action == "ZXW_ACTION_SEND_MCU_DATA" }
            .mapNotNull { it.getByteArrayExtra("data")?.last()?.toInt() }
        fun awaitRequests(expected: List<Int>) {
            repeat(100) {
                main.idle()
                if (requests() == expected) return
                Thread.sleep(10L)
            }
            org.junit.Assert.assertEquals(expected, requests())
        }
        fun acc(sleep: Boolean) {
            context.sendBroadcast(android.content.Intent(BroadcastSanitizer.ACTION_ACC_SLEEP)
                .putExtra(BroadcastSanitizer.EXTRA_ACC_STATUS, if (sleep) 0 else 1))
            main.idle()
            org.junit.Assert.assertEquals(sleep, activity.get().isAccSleeping)
        }
        try {
            awaitRequests(listOf(1))
            activity.pause().stop()
            acc(true)
            acc(true)
            awaitRequests(listOf(1, 0))
            capture.set(2)
            acc(false)
            assertTrue(factoryObserved.await(3, TimeUnit.SECONDS))
            acc(true)
            org.junit.Assert.assertEquals(listOf(1, 0), requests())
            capture.set(0)
            acc(false)
            awaitRequests(listOf(1, 0, 1))
        } finally {
            activity.destroy()
        }
    }
}
