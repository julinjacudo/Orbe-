package app.orbe

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/** Estado atual do gamepad; qualquer mudança é enviada por Bluetooth. */
object Pad {
    var btn = 0
    var hat = 0
    // 0=LX 1=LY 2=RX 3=RY 4=LT 5=RT
    val ax = intArrayOf(128, 128, 128, 128, 0, 0)

    fun setBtn(i: Int, on: Boolean) { btn = if (on) btn or (1 shl i) else btn and (1 shl i).inv(); send() }
    fun sendHat(v: Int) { hat = v; send() }
    fun setAx(i: Int, v: Int) { ax[i] = v; send() }
    fun setAxes(i: Int, x: Int, y: Int) { ax[i] = x; ax[i + 1] = y; send() }
    fun reset() {
        btn = 0; hat = 0
        for (i in 0..3) ax[i] = 128
        ax[4] = 0; ax[5] = 0
        send()
    }

    fun report(): ByteArray {
        val r = ByteArray(9)
        r[0] = btn.toByte(); r[1] = (btn shr 8).toByte(); r[2] = hat.toByte()
        for (i in 0..5) r[3 + i] = ax[i].toByte()
        return r
    }

    fun send() = GamepadHid.send(report())
}

@SuppressLint("MissingPermission")
object GamepadHid {
    private var hid: BluetoothHidDevice? = null
    var host: BluetoothDevice? = null
    var registered = false
    var listener: (() -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    // Descritor HID: 16 botões, hat, 2 analógicos (X,Y,Z,Rz) e 2 gatilhos (Rx,Ry) — 9 bytes
    private val DESC = intArrayOf(
        0x05, 0x01, 0x09, 0x05, 0xA1, 0x01, 0x85, 0x01,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x10, 0x81, 0x02,
        0x05, 0x01, 0x09, 0x39, 0x15, 0x01, 0x25, 0x08, 0x35, 0x00, 0x46, 0x3B, 0x01, 0x65, 0x14,
        0x75, 0x04, 0x95, 0x01, 0x81, 0x42,
        0x35, 0x00, 0x45, 0x00, 0x65, 0x00,
        0x75, 0x04, 0x95, 0x01, 0x81, 0x03,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x32, 0x09, 0x35,
        0x15, 0x00, 0x26, 0xFF, 0x00, 0x75, 0x08, 0x95, 0x04, 0x81, 0x02,
        0x09, 0x33, 0x09, 0x34, 0x95, 0x02, 0x81, 0x02,
        0xC0
    ).map { it.toByte() }.toByteArray()

    private fun notifyUi() { main.post { listener?.invoke() } }

    private val cb = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            this@GamepadHid.registered = registered
            notifyUi()
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            if (state == BluetoothProfile.STATE_CONNECTED) host = device
            else if (host == device) host = null
            notifyUi()
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            hid?.replyReport(device, type, id, Pad.report())
        }
    }

    fun start(ctx: Context) {
        if (hid != null) return
        try {
            val ad = ctx.getSystemService(BluetoothManager::class.java).adapter ?: return
            ad.getProfileProxy(ctx.applicationContext, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    val h = proxy as BluetoothHidDevice
                    hid = h
                    val sdp = BluetoothHidDeviceAppSdpSettings("Orbe Gamepad", "Gamepad virtual", "Orbe", 0x08.toByte(), DESC)
                    h.registerApp(sdp, null, null, executor, cb)
                }

                override fun onServiceDisconnected(profile: Int) {
                    hid = null; registered = false; host = null; notifyUi()
                }
            }, BluetoothProfile.HID_DEVICE)
        } catch (e: Exception) { }
    }

    fun connect(d: BluetoothDevice) { try { hid?.connect(d) } catch (e: Exception) { } }

    fun send(data: ByteArray) {
        val h = host ?: return
        try { hid?.sendReport(h, 1, data) } catch (e: Exception) { }
    }
}
