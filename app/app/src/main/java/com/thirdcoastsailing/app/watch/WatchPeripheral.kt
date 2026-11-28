package com.thirdcoastsailing.app.watch

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.thirdcoastsailing.app.BuildConfig
import java.util.UUID

/*
 * Garmin watch link: the phone as a Bluetooth Low Energy peripheral (PROTOCOL.md section 8). It advertises the TCS
 * beacon and runs a small GATT server: the watch writes chunks to RX, the phone notifies chunks on TX. Unencrypted;
 * trust comes from the "Allow this watch?" pairing (WatchSession), not from Bluetooth bonding.
 *
 * Bluetooth calls back on its own threads; everything is handed to the main thread, where WatchLink and the sessions
 * live. One paired watch (plus one spare connection for a watch being refused), each with its own reassembler,
 * counter and notification queue.
 *
 * Android tells every GATT server about every Bluetooth LE connection the phone has (e.g. Gadgetbridge's link to a
 * watch, a fitness sensor). Those are tracked but never counted, refused or disconnected: only a device that turns on
 * TCS notifications counts as a watch, and the limit (MAX_WATCHES) applies then.
 *
 * Debug builds log what happens under the tag TcsWatch (adb logcat -s TcsWatch); release builds log nothing new.
 */
@SuppressLint("MissingPermission")     // WatchLink only starts this with the Nearby devices permission granted
class WatchPeripheral(
    private val context: Context,
    /** A watch connected and turned notifications on: make its session. */
    private val onReady: (address: String) -> Unit,
    /** One complete message from a watch. */
    private val onMessage: (address: String, msg: Any?) -> Unit,
    /** A watch disconnected. */
    private val onGone: (address: String) -> Unit,
) {
    companion object {
        val SERVICE: UUID = UUID.fromString("7c3e0001-5b1a-4c8e-9f2d-3a6b8e1c4d70")
        val RX: UUID = UUID.fromString("7c3e0002-5b1a-4c8e-9f2d-3a6b8e1c4d70")
        val TX: UUID = UUID.fromString("7c3e0003-5b1a-4c8e-9f2d-3a6b8e1c4d70")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val TAG = "TcsWatch"
        /** A notification not confirmed within this time: send the next one anyway. */
        private const val SENT_TIMEOUT_MS = 1500L
        /** TCS watches at once: the paired one plus a spare, so a stranger picking this boat can't block it. */
        private const val MAX_WATCHES = 2
        /** Debug builds only. */
        private fun dbg(m: String) { if (BuildConfig.DEBUG) Log.d(TAG, m) }
        /** The end of a Bluetooth address, enough to tell devices apart in the log. */
        private fun tail(a: String) = "…" + a.takeLast(5)
    }

    private val main = Handler(Looper.getMainLooper())
    private val manager = context.getSystemService(BluetoothManager::class.java)
    private var server: BluetoothGattServer? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var tx: BluetoothGattCharacteristic? = null
    private var advertData: ByteArray? = null
    private var advertising = false

    /** Per watch: chunk reassembly, outgoing queue, counter. Touched on the main thread only. */
    private class Link(val device: BluetoothDevice) {
        val rx = WatchWire.Reassembler()
        val queue = ArrayDeque<ByteArray>()
        var counter = 0
        var notifying = false          // CCCD written 01 00
        var inFlight = false
        var sentAt = 0L
    }
    private val links = HashMap<String, Link>()

    /** Number of TCS watches connected now (other apps' Bluetooth connections don't count). */
    val connected: Int get() = links.values.count { it.notifying }
    /** True once the GATT server and advertising are up. */
    val running: Boolean get() = server != null

    /** Open the GATT server; advertising starts once the service is added. False if Bluetooth is off or refused. */
    fun start(boatId: Int, boatName: String): Boolean {
        if (server != null) return true
        val adapter = manager?.adapter ?: run { dbg("no Bluetooth adapter"); return false }
        if (!adapter.isEnabled) { dbg("Bluetooth is off"); return false }
        advertData = WatchWire.advert(boatId, boatName)
        val s = runCatching { manager.openGattServer(context, callback) }.getOrNull() ?: run { dbg("GATT server could not open"); return false }
        server = s
        dbg("GATT server open as ${WatchWire.label(boatId, boatName)}")
        val service = BluetoothGattService(SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        service.addCharacteristic(BluetoothGattCharacteristic(RX,
            BluetoothGattCharacteristic.PROPERTY_WRITE, BluetoothGattCharacteristic.PERMISSION_WRITE))
        val t = BluetoothGattCharacteristic(TX, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0)
        t.addDescriptor(BluetoothGattDescriptor(CCCD,
            BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE))
        service.addCharacteristic(t)
        tx = t
        if (!runCatching { s.addService(service) }.getOrDefault(false)) { dbg("TCS service could not be added"); stop(); return false }
        return true
    }

    /** Stop advertising, drop every watch and close the server. Other apps' connections are left alone. */
    fun stop() {
        dbg("stopping: ${connected} watch(es) connected")
        stopAdvertising()
        val s = server
        server = null
        for (l in links.values) if (l.notifying) runCatching { s?.cancelConnection(l.device) }
        val gone = links.keys.toList()
        links.clear()
        runCatching { s?.close() }
        gone.forEach(onGone)
    }

    /** The boat name changed: advertise the new beacon. */
    fun updateBeacon(boatId: Int, boatName: String) {
        advertData = WatchWire.advert(boatId, boatName)
        if (advertising) { stopAdvertising(); startAdvertising() }
    }

    private fun startAdvertising() {
        if (advertising || server == null) return
        val adv = manager?.adapter?.bluetoothLeAdvertiser ?: run { Log.w(TAG, "no BLE advertiser"); return }
        advertiser = adv
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true).setTimeout(0).build()
        val data = AdvertiseData.Builder().setIncludeDeviceName(false).setIncludeTxPowerLevel(false)
            .addManufacturerData(WatchWire.COMPANY, advertData ?: return).build()
        advertising = runCatching { adv.startAdvertising(settings, data, advertCallback) }.isSuccess
        dbg(if (advertising) "advertising requested: beacon ${WatchWire.hex(advertData ?: ByteArray(0))}" else "advertising could not be requested")
    }

    private fun stopAdvertising() {
        if (!advertising) return
        advertising = false
        runCatching { advertiser?.stopAdvertising(advertCallback) }
    }

    private val advertCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings) { dbg("advertising started") }
        override fun onStartFailure(errorCode: Int) { Log.w(TAG, "advertising failed: $errorCode"); main.post { advertising = false } }
    }

    /** Queue one encoded message for a watch (chunked here). */
    fun send(address: String, msg: ByteArray) {
        val l = links[address] ?: return
        if (!l.notifying) return
        WatchWire.frame(msg, l.counter).forEach { l.queue.addLast(it) }
        l.counter = (l.counter + 1) and 0x3F
        pump(l)
    }

    /**
     * The connected watch's Bluetooth name, if Android knows it. Often null here: the phone didn't scan for the watch
     * and isn't bonded with it on this link, and the watch may connect from a private address.
     */
    fun deviceName(address: String): String? =
        links[address]?.let { runCatching { it.device.name }.getOrNull() }?.trim()?.takeIf { it.isNotEmpty() }

    /** Disconnect one watch (e.g. after 2 minutes of silence). */
    fun drop(address: String) { links[address]?.let { dbg("dropping ${tail(address)}"); runCatching { server?.cancelConnection(it.device) } } }

    /** Send the next chunk once the previous notification is confirmed (or timed out). */
    private fun pump(l: Link) {
        val s = server ?: return
        val t = tx ?: return
        val now = System.currentTimeMillis()
        if (l.inFlight && now - l.sentAt < SENT_TIMEOUT_MS) return
        val chunk = l.queue.removeFirstOrNull() ?: run { l.inFlight = false; return }
        l.inFlight = true; l.sentAt = now
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= 33) s.notifyCharacteristicChanged(l.device, t, false, chunk) == android.bluetooth.BluetoothStatusCodes.SUCCESS
            else @Suppress("DEPRECATION") run { t.value = chunk; s.notifyCharacteristicChanged(l.device, t, false) }
        }.getOrDefault(false)
        if (!ok) {
            dbg("notify to ${tail(l.device.address)} refused, retrying (${l.queue.size + 1} chunks waiting)")
            l.inFlight = false; l.queue.addFirst(chunk); main.postDelayed({ links[l.device.address]?.let { pump(it) } }, 100)
        }
        else main.postDelayed({ links[l.device.address]?.let { if (it.inFlight && System.currentTimeMillis() - it.sentAt >= SENT_TIMEOUT_MS) {
            dbg("notify to ${tail(it.device.address)} not confirmed in $SENT_TIMEOUT_MS ms, sending on")
            it.inFlight = false; pump(it) } } }, SENT_TIMEOUT_MS)
    }

    private val callback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            main.post { if (status == BluetoothGatt.GATT_SUCCESS) { dbg("TCS service added"); startAdvertising() } else Log.w(TAG, "service not added: $status") }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            val a = device.address
            main.post {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    // any Bluetooth LE connection on the phone lands here (other apps' too): track it, count it only
                    // once it turns on TCS notifications (onDescriptorWriteRequest)
                    if (a !in links) links[a] = Link(device)
                    dbg("connected ${tail(a)} (status $status, ${links.size} link(s), ${connected} TCS watch(es))")
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    val l = links.remove(a)
                    dbg("disconnected ${tail(a)} (status $status${if (l?.notifying == true) ", was a TCS watch" else ""})")
                    if (l != null) onGone(a)
                }
            }
        }

        override fun onCharacteristicWriteRequest(device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
                                                  preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?) {
            if (responseNeeded) runCatching { server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null) }
            if (characteristic.uuid != RX || value == null) return
            val chunk = value.copyOf()
            main.post {
                val l = links[device.address] ?: run { dbg("chunk from ${tail(device.address)} with no connection: ignored"); return@post }
                if (!l.notifying) dbg("chunk from ${tail(device.address)} before it turned notifications on")
                val m = l.rx.push(chunk) ?: return@post
                onMessage(device.address, m)
            }
        }

        override fun onDescriptorWriteRequest(device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
                                              preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?) {
            if (responseNeeded) runCatching { server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null) }
            if (descriptor.uuid != CCCD) return
            val on = value != null && value.isNotEmpty() && (value[0].toInt() and 0x01) != 0
            main.post {
                val a = device.address
                val l = links[a] ?: links.getOrPut(a) { Link(device) }.also { dbg("notifications from ${tail(a)} before its connection event") }
                val was = l.notifying
                if (on && !was && connected >= MAX_WATCHES) {
                    // already the paired watch and a spare: this one gets nothing and is hung up on (our side only)
                    dbg("refused ${tail(a)}: already $MAX_WATCHES TCS watches")
                    runCatching { server?.cancelConnection(device) }
                    return@post
                }
                l.notifying = on
                dbg("notifications ${if (on) "on" else "off"} from ${tail(a)} (${connected} TCS watch(es))")
                if (on && !was) onReady(a)
            }
        }

        override fun onDescriptorReadRequest(device: BluetoothDevice, requestId: Int, offset: Int, descriptor: BluetoothGattDescriptor) {
            val on = links[device.address]?.notifying == true
            runCatching {
                server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0,
                    if (on) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE)
            }
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            main.post { links[device.address]?.let { it.inFlight = false; pump(it) } }
        }
    }
}
