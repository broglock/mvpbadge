package dev.badgeassistant.badge.jl

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.Context
import com.jieli.bluetooth_connect.bean.BluetoothOption
import com.jieli.bluetooth_connect.constant.BluetoothConstant
import com.jieli.bluetooth_connect.impl.BluetoothCore
import com.jieli.bluetooth_connect.impl.BluetoothManager
import com.jieli.bluetooth_connect.interfaces.callback.BluetoothEventCallback
import com.jieli.jl_filebrowse.FileBrowseManager
import com.jieli.jl_filebrowse.util.DeviceChoseUtil
import com.jieli.jl_rcsp.constant.StateCode
import com.jieli.jl_rcsp.impl.RcspAuth
import com.jieli.jl_rcsp.impl.RecordOpImpl
import com.jieli.jl_rcsp.impl.WatchOpImpl
import com.jieli.jl_rcsp.interfaces.watch.OnWatchCallback
import com.jieli.jl_rcsp.model.RecordState
import com.jieli.jl_rcsp.task.TaskListener
import com.jieli.jl_rcsp.task.TransferTask
import dev.badgeassistant.android.L
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * The badge's JieLi RCSP side (service AE00), driven through JieLi's public SDK
 * (app/libs, Apache-2.0): BLE connection, device auth, RCSP init, file push and mic recording.
 */
@SuppressLint("MissingPermission")
class JlLink(context: Context, private val scope: CoroutineScope) {
    private val bt: BluetoothManager
    private var target: BluetoothDevice? = null
    private var authed = false
    private var connectWaiter: CompletableDeferred<Boolean>? = null
    private var mtuWaiter: CompletableDeferred<Unit>? = null

    private val _ready = MutableStateFlow(false)
    /** True once auth passed and RCSP init finished. */
    val ready: StateFlow<Boolean> = _ready

    val op: WatchOpImpl
    val record: RecordOpImpl
    private val auth: RcspAuth

    init {
        if (!BluetoothCore.isInit()) {
            val option = BluetoothOption.createDefaultOption()
                .setPriority(BluetoothConstant.PROTOCOL_TYPE_BLE)
                .setScanFilterData("")
                .setMtu(509)
                .setNeedChangeBleMtu(false)
                .setBleScanStrategy(BluetoothConstant.NONE_FILTER)
                .setUseMultiDevice(false)
                .setReconnect(false)
                .setUseDeviceAuth(true)
            BluetoothCore.init(context.applicationContext, option)
        }
        bt = BluetoothManager.getInstance()
        op = object : WatchOpImpl(FUNC_WATCH) {
            override fun getConnectedDevice(): BluetoothDevice? = if (authed) target else null
            override fun sendDataToDevice(device: BluetoothDevice, data: ByteArray): Boolean = bt.sendDataToDevice(device, data)
        }
        record = RecordOpImpl(op)
        auth = RcspAuth({ device, data -> bt.sendDataToDevice(device, data) }, object : RcspAuth.OnRcspAuthListener {
            override fun onInitResult(ok: Boolean) { L.i("jl: auth lib init=$ok") }
            override fun onAuthSuccess(device: BluetoothDevice) {
                L.i("jl: auth ok")
                authed = true
                afterAuth(device)
            }
            override fun onAuthFailed(device: BluetoothDevice, code: Int, message: String?) {
                L.w("jl: auth failed code=$code $message")
                authed = false
                connectWaiter?.complete(false)
                bt.disconnectBtDevice(device)
            }
        })
        op.registerOnWatchCallback(object : OnWatchCallback() {
            override fun onRcspInit(device: BluetoothDevice?, isInit: Boolean) {
                L.i("jl: rcsp init=$isInit")
                _ready.value = isInit
                connectWaiter?.complete(isInit)
            }
        })
        bt.registerBluetoothCallback(object : BluetoothEventCallback() {
            override fun onConnection(device: BluetoothDevice, status: Int) {
                L.i("jl: connection status=$status")
                when (status) {
                    BluetoothConstant.CONNECT_STATE_CONNECTED -> if (!authed) {
                        auth.stopAuth(device, false)
                        if (!auth.startAuth(device)) connectWaiter?.complete(false)
                    }
                    BluetoothConstant.CONNECT_STATE_DISCONNECT -> {
                        authed = false
                        _ready.value = false
                        op.notifyBtDeviceConnection(device, StateCode.CONNECTION_DISCONNECT)
                        connectWaiter?.complete(false)
                    }
                }
            }

            override fun onBleDataBlockChanged(device: BluetoothDevice, block: Int, status: Int) {
                L.i("jl: ble data block=$block status=$status")
                mtuWaiter?.complete(Unit)
            }

            override fun onBleDataNotification(device: BluetoothDevice, service: UUID, characteristic: UUID, data: ByteArray) {
                val option = bt.bluetoothOption
                if (service != option.bleServiceUUID || characteristic != option.bleNotificationUUID) return
                if (!authed) auth.handleAuthData(device, data) else op.notifyReceiveDeviceData(device, data)
            }
        })
    }

    private fun afterAuth(device: BluetoothDevice) {
        val waiter = CompletableDeferred<Unit>().also { mtuWaiter = it }
        val asked = bt.requestBleMtu(device, 509)
        L.i("jl: requestBleMtu=$asked")
        scope.launch(Dispatchers.Main) {
            if (asked) withTimeoutOrNull(5_000) { waiter.await() }
            op.notifyBtDeviceConnection(device, StateCode.CONNECTION_OK)
        }
    }

    /** Connect over BLE, pass JieLi auth and wait for RCSP init. */
    suspend fun connect(device: BluetoothDevice, timeoutMs: Long = 20_000): Boolean {
        target = device
        authed = false
        val w = CompletableDeferred<Boolean>().also { connectWaiter = it }
        if (!bt.connectBtDevice(device, BluetoothConstant.PROTOCOL_TYPE_BLE)) {
            L.w("jl: connectBtDevice refused")
            return false
        }
        return withTimeoutOrNull(timeoutMs) { w.await() } ?: false
    }

    fun disconnect() {
        target?.let { bt.disconnectBtDevice(it) }
    }

    /**
     * Push a local file to the badge with RCSP large-file transfer. The badge stores it under
     * the local file's name (it asks for it with LARGE_FILE_TRANSFER_GET_NAME).
     */
    suspend fun pushFile(path: String, timeoutMs: Long = 30_000): Boolean {
        val online = FileBrowseManager.getInstance().onlineDev
        val storage = online.firstOrNull { it.name.contains("SD Card 1") } ?: DeviceChoseUtil.getTargetDev()
        if (storage == null) {
            L.w("jl: no target storage (online=${online.map { it.name }})")
            return false
        }
        val done = CompletableDeferred<Boolean>()
        val param = TransferTask.Param().apply { devHandler = storage.devHandler }
        val task = TransferTask(op, path, param)
        task.setListener(object : TaskListener {
            override fun onBegin() {}
            override fun onProgress(progress: Int) {}
            override fun onFinish() { done.complete(true) }
            override fun onError(code: Int, message: String?) {
                L.w("jl: transfer error $code $message")
                done.complete(false)
            }
            override fun onCancel(code: Int) { done.complete(false) }
        })
        task.start()
        return withTimeoutOrNull(timeoutMs) { done.await() } ?: false.also { task.cancel(0) }
    }

    fun addRecordListener(listener: (RecordState) -> Unit) {
        record.addOnRecordStateCallback { _, state -> listener(state) }
    }
}
