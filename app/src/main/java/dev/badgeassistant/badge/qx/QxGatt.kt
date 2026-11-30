package dev.badgeassistant.badge.qx

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import dev.badgeassistant.android.L
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * GATT client for the badge's QX service (C2E6FD00). One operation at a time; frames from the
 * badge arrive on [frames]. Frames that ask for an ack are acked automatically.
 */
@SuppressLint("MissingPermission") // callers check BLUETOOTH_CONNECT
class QxGatt(
    private val context: Context,
    private val device: BluetoothDevice,
    private val scope: CoroutineScope,
) {
    private val _frames = MutableSharedFlow<QxFrame>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val frames: SharedFlow<QxFrame> = _frames
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private val assembler = QxAssembler()
    private val opLock = Mutex()
    private var pending: CompletableDeferred<Int>? = null
    private var connectResult: CompletableDeferred<Boolean>? = null
    private var mtu = 23
    private var serial = 0

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            L.i("qx: connection state=$newState status=$status")
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                g.discoverServices()
            } else {
                _connected.value = false
                connectResult?.complete(false)
                pending?.complete(-1)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val ok = status == BluetoothGatt.GATT_SUCCESS && g.getService(Qx.SERVICE) != null
            L.i("qx: services discovered status=$status qxService=${g.getService(Qx.SERVICE) != null}")
            connectResult?.complete(ok)
        }

        override fun onConnectionUpdated(g: BluetoothGatt, interval: Int, latency: Int, timeout: Int, status: Int) {
            L.i("qx: link interval=${interval * 1.25} ms latency=$latency timeout=${timeout * 10} ms status=$status")
        }

        override fun onMtuChanged(g: BluetoothGatt, newMtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = newMtu
            pending?.complete(status)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            pending?.complete(status)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            pending?.complete(status)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            for (f in assembler.feed(value)) {
                L.i("qx rx ${f}")
                if (f.wantsAck && f.cmd != Qx.RESPONSE) scope.launch { sendAck(f) }
                _frames.tryEmit(f)
            }
        }
    }

    suspend fun connect(timeoutMs: Long = 15_000): Boolean {
        val result = CompletableDeferred<Boolean>().also { connectResult = it }
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        val ok = withTimeoutOrNull(timeoutMs) { result.await() } ?: false
        if (!ok) { close(); return false }
        val g = gatt ?: return false
        val service = g.getService(Qx.SERVICE)
        writeChar = service.getCharacteristic(Qx.WRITE)
        op { g.requestMtu(512) }
        L.i("qx: mtu=$mtu")
        // Connection parameters belong to the whole LE link, so this also speeds up RCSP transfers.
        L.i("qx: high priority=${g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)}")
        for (uuid in listOf(Qx.NOTIFY, Qx.CONTROL)) {
            val c = service.getCharacteristic(uuid) ?: continue
            g.setCharacteristicNotification(c, true)
            val d = c.getDescriptor(Qx.CCCD) ?: continue
            val value = if (c.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0)
                BluetoothGattDescriptor.ENABLE_INDICATION_VALUE else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            op { g.writeDescriptor(d, value) == BluetoothGatt.GATT_SUCCESS }
        }
        _connected.value = true
        return true
    }

    /** Run one GATT operation and wait for its callback. */
    private suspend fun op(start: () -> Boolean): Int = opLock.withLock {
        val d = CompletableDeferred<Int>().also { pending = it }
        if (!start()) return@withLock -2
        withTimeoutOrNull(3_000) { d.await() } ?: -3
    }

    private suspend fun writeRaw(bytes: ByteArray) {
        val g = gatt ?: return
        val c = writeChar ?: return
        val chunk = (mtu - 3).coerceAtLeast(20)
        var i = 0
        while (i < bytes.size) {
            val part = bytes.copyOfRange(i, minOf(bytes.size, i + chunk))
            op { g.writeCharacteristic(c, part, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == BluetoothGatt.GATT_SUCCESS }
            i += chunk
        }
    }

    private suspend fun sendAck(f: QxFrame) {
        L.i("qx tx ack for %02X".format(f.cmd))
        writeRaw(QxCodec.ack(f.cmd, nextSerial()))
    }

    @Synchronized private fun nextSerial(): Int = serial.also { serial = (serial + 1) and 0x0F }

    suspend fun send(cmd: Int, payload: ByteArray, ackWanted: Boolean = true) {
        val bytes = QxCodec.encode(cmd, payload, nextSerial(), ackWanted)
        L.i("qx tx ${bytes.toHex()}")
        writeRaw(bytes)
    }

    /** Send and wait for the first badge frame matching [reply]. */
    suspend fun request(cmd: Int, payload: ByteArray, timeoutMs: Long = 3_000, reply: (QxFrame) -> Boolean): QxFrame? {
        val waiter = CompletableDeferred<QxFrame?>()
        return coroutineScope {
            val job = launch(start = CoroutineStart.UNDISPATCHED) {
                waiter.complete(frames.first(reply))
            }
            // Give up at once if the link drops, instead of waiting out the timeout.
            val lost = launch(start = CoroutineStart.UNDISPATCHED) {
                connected.first { !it }
                waiter.complete(null)
            }
            send(cmd, payload)
            val r = withTimeoutOrNull(timeoutMs) { waiter.await() }
            job.cancel()
            lost.cancel()
            r
        }
    }

    /** Send and wait for the badge's 0xFF {cmd, status} ack; returns the status or null. */
    suspend fun sendAndAck(cmd: Int, payload: ByteArray, timeoutMs: Long = 3_000): Int? =
        request(cmd, payload, timeoutMs) { QxParse.ack(it)?.first == cmd }?.let { QxParse.ack(it)?.second }

    fun close() {
        _connected.value = false
        gatt?.disconnect()
        gatt?.close()
        gatt = null
        assembler.reset()
    }
}
