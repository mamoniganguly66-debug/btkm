package com.example.btkm

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf

@SuppressLint("MissingPermission")
class HidManager(private val context: Context) {

    val status = mutableStateOf("শুরু হচ্ছে…")
    val connected = mutableStateOf(false)
    val bonded = mutableStateListOf<BluetoothDevice>()

    /** Currently held mouse buttons (bit0 = left, bit1 = right, bit2 = middle) */
    var buttons = 0
        private set

    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    private var hid: BluetoothHidDevice? = null
    private var host: BluetoothDevice? = null
    private val executor = context.mainExecutor

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            status.value =
                if (registered) "প্রস্তুত — নিচ থেকে ডিভাইস বেছে Connect করো"
                else "HID register হয়নি"
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    host = device
                    connected.value = true
                    status.value = "Connected: ${device.name}"
                }
                BluetoothProfile.STATE_CONNECTING -> status.value = "Connecting…"
                else -> {
                    if (device == host) {
                        host = null
                        connected.value = false
                    }
                    status.value = "Disconnected"
                }
            }
        }
    }

    fun start() {
        val a = adapter ?: run { status.value = "এই ফোনে Bluetooth নেই"; return }
        if (!a.isEnabled) { status.value = "আগে Bluetooth চালু করো"; return }
        refreshBonded()
        a.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                val h = proxy as BluetoothHidDevice
                hid = h
                val sdp = BluetoothHidDeviceAppSdpSettings(
                    "Phone Keyboard Mouse",
                    "Keyboard and touchpad",
                    "DIY",
                    BluetoothHidDevice.SUBCLASS1_COMBO,
                    DESCRIPTOR
                )
                h.registerApp(sdp, null, null, executor, callback)
            }

            override fun onServiceDisconnected(profile: Int) {
                hid = null
            }
        }, BluetoothProfile.HID_DEVICE)
    }

    fun stop() {
        try {
            hid?.unregisterApp()
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid)
        } catch (_: Exception) {
        }
        hid = null
    }

    fun refreshBonded() {
        bonded.clear()
        adapter?.bondedDevices?.let { bonded.addAll(it) }
    }

    fun connect(device: BluetoothDevice) {
        hid?.connect(device)
    }

    fun disconnect() {
        host?.let { hid?.disconnect(it) }
    }

    // ---------- Keyboard ----------

    /** mods: Ctrl=0x01, Shift=0x02, Alt=0x04. key: HID usage code. */
    fun sendKey(mods: Int, key: Int) {
        val h = hid ?: return
        val d = host ?: return
        h.sendReport(d, 1, byteArrayOf(mods.toByte(), 0, key.toByte(), 0, 0, 0, 0, 0))
        h.sendReport(d, 1, ByteArray(8))
    }

    // ---------- Held keys (for games) ----------

    private val held = ArrayList<Int>()
    private var heldMods = 0

    private fun sendHeld() {
        val h = hid ?: return
        val d = host ?: return
        val r = ByteArray(8)
        r[0] = heldMods.toByte()
        held.take(6).forEachIndexed { i, k -> r[2 + i] = k.toByte() }
        h.sendReport(d, 1, r)
    }

    fun holdKey(usage: Int, down: Boolean) {
        if (down) {
            if (!held.contains(usage)) held.add(usage)
        } else {
            held.remove(usage)
        }
        sendHeld()
    }

    /** bit: Ctrl=0x01, Shift=0x02, Alt=0x04 */
    fun holdMod(bit: Int, down: Boolean) {
        heldMods = if (down) heldMods or bit else heldMods and bit.inv()
        sendHeld()
    }

    fun releaseAll() {
        held.clear()
        heldMods = 0
        sendHeld()
    }

    // ---------- Media / Volume ----------

    /** usage: Vol+ = 0xE9, Vol- = 0xEA, Mute = 0xE2, Play/Pause = 0xCD, Next = 0xB5, Prev = 0xB6 */
    fun sendConsumer(usage: Int) {
        val h = hid ?: return
        val d = host ?: return
        h.sendReport(d, 3, byteArrayOf((usage and 0xFF).toByte(), ((usage shr 8) and 0xFF).toByte()))
        h.sendReport(d, 3, byteArrayOf(0, 0))
    }

    // ---------- Mouse ----------

    fun sendMouse(btn: Int, dx: Int, dy: Int, wheel: Int) {
        val h = hid ?: return
        val d = host ?: return
        h.sendReport(
            d, 2,
            byteArrayOf(
                btn.toByte(),
                dx.coerceIn(-127, 127).toByte(),
                dy.coerceIn(-127, 127).toByte(),
                wheel.coerceIn(-127, 127).toByte()
            )
        )
    }

    fun move(dx: Int, dy: Int) {
        var x = dx
        var y = dy
        while (x != 0 || y != 0) {
            val sx = x.coerceIn(-127, 127)
            val sy = y.coerceIn(-127, 127)
            sendMouse(buttons, sx, sy, 0)
            x -= sx
            y -= sy
        }
    }

    fun scroll(w: Int) = sendMouse(buttons, 0, 0, w)

    fun setButton(mask: Int, down: Boolean) {
        buttons = if (down) buttons or mask else buttons and mask.inv()
        sendMouse(buttons, 0, 0, 0)
    }

    fun click(mask: Int) {
        sendMouse(buttons or mask, 0, 0, 0)
        sendMouse(buttons, 0, 0, 0)
    }

    companion object {
        private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

        // Report ID 1 = keyboard (8 bytes), Report ID 2 = relative mouse (4 bytes)
        val DESCRIPTOR: ByteArray = bytes(
            // Keyboard
            0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, 0x01,
            0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01,
            0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
            0x95, 0x01, 0x75, 0x08, 0x81, 0x01,
            0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65,
            0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00,
            0xC0,
            // Mouse
            0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, 0x02,
            0x09, 0x01, 0xA1, 0x00,
            0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01,
            0x95, 0x03, 0x75, 0x01, 0x81, 0x02,
            0x95, 0x01, 0x75, 0x05, 0x81, 0x01,
            0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38,
            0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06,
            0xC0, 0xC0,
            // Consumer control (volume / media), Report ID 3, 16-bit usage
            0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, 0x85, 0x03,
            0x15, 0x00, 0x26, 0xFF, 0x03, 0x19, 0x00, 0x2A, 0xFF, 0x03,
            0x75, 0x10, 0x95, 0x01, 0x81, 0x00,
            0xC0
        )
    }
}
