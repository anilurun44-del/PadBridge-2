package com.example.padbridge

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import java.util.concurrent.Executors
import kotlin.math.abs

/** Telefonu Bluetooth HID gamepad olarak tanıtır. Rapor: 16 buton, hat, LX LY RX RY, LT RT */
@SuppressLint("MissingPermission")
class HidGamepad(private val ctx: Context, private val log: (String) -> Unit) {

    // ===== AYARLAR =====
    private val EDGE_GAP = 5L      // tuş/D-pad/tetik/çubuk bırakma: paketler arası en az ms
    private val STICK_GAP = 20L    // çubuk hareketi: paketler arası en az ms (düşük = hızlı ama lag riski)
    private val STICK_STEP = 3     // bundan küçük çubuk değişimi gönderilmez (0-127 ölçeği)
    private val KEEPALIVE = 100L   // boşta bu aralıkla durumu tekrar gönder
    // ===================

    private val adapter: BluetoothAdapter =
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    @Volatile private var hid: BluetoothHidDevice? = null
    @Volatile private var host: BluetoothDevice? = null

    private val lock = Any()
    private val r = ByteArray(9)      // güncel durum
    private val last = ByteArray(9)   // en son gönderilen
    private var sent = false
    private var btn = 0

    private val thread = HandlerThread("hid-send", Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    private var pendingAt = Long.MAX_VALUE
    @Volatile private var lastSentAt = 0L

    private val flush = Runnable {
        val snap = ByteArray(9)
        var skip = false
        synchronized(lock) {
            pendingAt = Long.MAX_VALUE
            System.arraycopy(r, 0, snap, 0, 9)
            skip = sent && snap.contentEquals(last)
        }
        if (skip) return@Runnable
        val h = hid
        val d = host
        if (h == null || d == null) return@Runnable
        val ok = h.sendReport(d, 1, snap)
        lastSentAt = SystemClock.uptimeMillis()
        synchronized(lock) {
            if (ok) { System.arraycopy(snap, 0, last, 0, 9); sent = true } else sent = false
        }
    }

    private fun schedule(edge: Boolean) {
        val now = SystemClock.uptimeMillis()
        val due = maxOf(now, lastSentAt + (if (edge) EDGE_GAP else STICK_GAP))
        synchronized(lock) {
            if (pendingAt <= due) return
            pendingAt = due
            handler.removeCallbacks(flush)
            handler.postAtTime(flush, due)
        }
    }

    private val beat = object : Runnable {
        override fun run() {
            if (host == null) return
            if (SystemClock.uptimeMillis() - lastSentAt >= KEEPALIVE) {
                synchronized(lock) { sent = false }
                schedule(false)
            }
            handler.postDelayed(this, KEEPALIVE)
        }
    }

    private val descriptor = intArrayOf(
        0x05, 0x01, 0x09, 0x05, 0xA1, 0x01, 0x85, 0x01,
        // 16 buton
        0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x10, 0x81, 0x02,
        // hat (D-pad)
        0x05, 0x01, 0x09, 0x39, 0x15, 0x01, 0x25, 0x08, 0x35, 0x00, 0x46, 0x3B, 0x01, 0x65, 0x14,
        0x75, 0x04, 0x95, 0x01, 0x81, 0x42, 0x45, 0x00, 0x65, 0x00,
        0x75, 0x04, 0x95, 0x01, 0x81, 0x03,
        // X Y Z Rz (sol/sağ çubuk)
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x32, 0x09, 0x35,
        0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x04, 0x81, 0x02,
        // Brake / Accelerator (LT / RT)
        0x05, 0x02, 0x09, 0xC5, 0x09, 0xC4, 0x15, 0x00, 0x26, 0xFF, 0x00, 0x75, 0x08, 0x95, 0x02, 0x81, 0x02,
        0xC0
    ).map { it.toByte() }.toByteArray()

    private val cb = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(d: BluetoothDevice?, registered: Boolean) {
            log(if (registered) "Hazır: karşı telefondan eşleştir veya Bağlan'a bas" else "Kayıt yok")
        }
        override fun onConnectionStateChanged(d: BluetoothDevice, state: Int) {
            if (state == BluetoothProfile.STATE_CONNECTED) {
                host = d
                synchronized(lock) { sent = false }
                log("Bağlı: ${d.name ?: d.address}")
                schedule(true)
                handler.removeCallbacks(beat)
                handler.postDelayed(beat, KEEPALIVE)
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                host = null
                handler.removeCallbacks(beat)
                log("Bağlantı yok")
            }
        }
    }

    private val listener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            val h = proxy as BluetoothHidDevice
            hid = h
            val sdp = BluetoothHidDeviceAppSdpSettings(
                "Xbox Wireless Controller", "Gamepad", "Microsoft",
                BluetoothHidDevice.SUBCLASS2_GAMEPAD, descriptor
            )
            h.registerApp(sdp, null, null, Executors.newSingleThreadExecutor(), cb)
        }
        override fun onServiceDisconnected(profile: Int) { hid = null }
    }

    fun start() { adapter.getProfileProxy(ctx, listener, BluetoothProfile.HID_DEVICE) }
    fun stop() {
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
        hid?.let { it.unregisterApp(); adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, it) }
    }
    fun bonded(): List<BluetoothDevice> = adapter.bondedDevices.toList()
    fun connect(d: BluetoothDevice) { hid?.connect(d) }
    fun renameXbox() { adapter.name = "Xbox Wireless Controller" }

    private fun ax(v: Float): Int = (v.coerceIn(-1f, 1f) * 127f).toInt()

    // Küçük titremeleri yok say; merkez ve uç değerleri hep geçir
    private fun keep(old: Int, new: Int): Int =
        if (new == old) old
        else if (new == 0 || abs(new) >= 125 || abs(new - old) >= STICK_STEP) new
        else old

    fun button(bit: Int, down: Boolean) {
        synchronized(lock) {
            val nb = if (down) btn or (1 shl bit) else btn and (1 shl bit).inv()
            if (nb == btn) return
            btn = nb
            r[0] = btn.toByte(); r[1] = (btn shr 8).toByte()
        }
        schedule(true)
    }

    fun dpad(hx: Int, hy: Int) {
        val v = when {
            hx == 0 && hy == -1 -> 1; hx == 1 && hy == -1 -> 2; hx == 1 && hy == 0 -> 3
            hx == 1 && hy == 1 -> 4; hx == 0 && hy == 1 -> 5; hx == -1 && hy == 1 -> 6
            hx == -1 && hy == 0 -> 7; hx == -1 && hy == -1 -> 8; else -> 0
        }
        synchronized(lock) {
            if (r[2] == v.toByte()) return
            r[2] = v.toByte()
        }
        schedule(true)
    }

    fun stick(left: Boolean, x: Float, y: Float) {
        val o = if (left) 3 else 5
        val nx = ax(x)
        val ny = ax(y)
        var edge = false
        synchronized(lock) {
            val ox = r[o].toInt()
            val oy = r[o + 1].toInt()
            val bx = keep(ox, nx)
            val by = keep(oy, ny)
            if (bx == ox && by == oy) return
            r[o] = bx.toByte(); r[o + 1] = by.toByte()
            edge = (bx == 0 && by == 0) || (ox == 0 && oy == 0)
        }
        schedule(edge)
    }

    fun trig(i: Int, v: Int) {
        synchronized(lock) {
            if (r[7 + i] == v.toByte()) return
            r[7 + i] = v.toByte()
        }
        schedule(true)
    }
}
