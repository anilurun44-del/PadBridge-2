package com.example.padbridge

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*

class MainActivity : Activity() {
    private lateinit var pad: HidGamepad
    private lateinit var pv: ControllerView
    private lateinit var status: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        status = TextView(this).apply { setTextColor(0xFFAAAAAA.toInt()); textSize = 11f; gravity = Gravity.CENTER }
        pad = HidGamepad(this) { s -> runOnUiThread { status.text = s } }
        pv = ControllerView(this, pad)

        val bar = LinearLayout(this)
        fun add(t: String, f: () -> Unit): Button {
            val bt = Button(this)
            bt.text = t; bt.textSize = 11f; bt.isAllCaps = false; bt.minHeight = 0; bt.minimumHeight = 0
            bt.setOnClickListener { f() }
            bar.addView(bt)
            return bt
        }
        add("Bağlan") { pick() }
        val edit = add("Düzenle") {}
        val extra = listOf(add("−") { pv.scaleSel(-.1f) }, add("+") { pv.scaleSel(.1f) }, add("Sıfırla") { pv.reset() })
        extra.forEach { it.visibility = View.GONE }
        edit.setOnClickListener {
            pv.edit = !pv.edit
            edit.text = if (pv.edit) "Bitti" else "Düzenle"
            extra.forEach { it.visibility = if (pv.edit) View.VISIBLE else View.GONE }
        }

        val top = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(bar); addView(status) }
        val root = FrameLayout(this)
        root.addView(pv)
        root.addView(top, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        setContentView(root)

        if (Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE), 1)
        } else pad.start()
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, g: IntArray) {
        if (g.isNotEmpty() && g.all { it == PackageManager.PERMISSION_GRANTED }) pad.start()
        else status.text = "Bluetooth izni gerekli"
    }

    private fun pick() {
        val d = pad.bonded()
        AlertDialog.Builder(this).setTitle("Eşleşmiş cihaza bağlan")
            .setItems(d.map { it.name ?: it.address }.toTypedArray()) { _, i -> pad.connect(d[i]) }
            .setPositiveButton("Görünür yap") { _, _ ->
                startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300))
            }
            .setNeutralButton("Adı: Xbox yap") { _, _ -> pad.renameXbox() }
            .show()
    }

    override fun onDestroy() { pad.stop(); super.onDestroy() }
}
