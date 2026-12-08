package com.example.padbridge

import android.content.Context
import android.graphics.*
import android.view.*
import kotlin.math.*

class Ctl(val id: String, val kind: Int, var x: Float, var y: Float, var s: Float, val label: String, val bit: Int = -1) {
    var down = false; var kx = 0f; var ky = 0f
}

class ControllerView(c: Context, private val pad: HidGamepad) : View(c) {
    companion object { const val BTN = 0; const val STICK = 1; const val DPAD = 2; const val SHOULDER = 3 }

    private val prefs = c.getSharedPreferences("layout", Context.MODE_PRIVATE)
    private fun defaults() = mutableListOf(
        Ctl("LS", STICK, .15f, .40f, 1.3f, "L"),
        Ctl("DP", DPAD, .30f, .74f, 1.3f, ""),
        Ctl("RS", STICK, .70f, .74f, 1.3f, "R"),
        Ctl("Y", BTN, .85f, .22f, 1f, "Y", 4),
        Ctl("A", BTN, .85f, .58f, 1f, "A", 0),
        Ctl("X", BTN, .76f, .40f, 1f, "X", 3),
        Ctl("B", BTN, .94f, .40f, 1f, "B", 1),
        Ctl("LB", SHOULDER, .10f, .08f, 1f, "LB", 6),
        Ctl("LT", SHOULDER, .25f, .08f, 1f, "LT", 8),
        Ctl("RB", SHOULDER, .90f, .08f, 1f, "RB", 7),
        Ctl("RT", SHOULDER, .75f, .08f, 1f, "RT", 9),
        Ctl("BK", SHOULDER, .40f, .42f, .7f, "BACK", 10),
        Ctl("XB", SHOULDER, .50f, .42f, .7f, "XBOX", 12),
        Ctl("ST", SHOULDER, .60f, .42f, .7f, "START", 11),
        Ctl("L3", BTN, .40f, .84f, .55f, "L3", 13),
        Ctl("R3", BTN, .60f, .84f, .55f, "R3", 14)
    )
    private var ctls = defaults()
    private val owner = HashMap<Int, Ctl>()
    private var sel: Ctl? = null
    private var gx = 0f
    private var gy = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    var edit = false
        set(v) { field = v; releaseAll(); if (!v) save(); invalidate() }

    init { load() }

    private fun save() {
        prefs.edit().putString("v1", ctls.joinToString(";") { "${it.id},${it.x},${it.y},${it.s}" }).apply()
    }
    private fun load() {
        val str = prefs.getString("v1", null) ?: return
        try {
            for (e in str.split(";")) {
                val f = e.split(",")
                ctls.find { it.id == f[0] }?.let { it.x = f[1].toFloat(); it.y = f[2].toFloat(); it.s = f[3].toFloat() }
            }
        } catch (_: Exception) {}
    }
    fun reset() { releaseAll(); ctls = defaults(); sel = null; save(); invalidate() }
    fun scaleSel(d: Float) { sel?.let { it.s = (it.s + d).coerceIn(.4f, 2.5f) }; invalidate() }

    private fun rad(c: Ctl) = min(width, height) * .09f * c.s

    private fun hit(px: Float, py: Float): Ctl? = ctls.lastOrNull {
        val dx = px - it.x * width
        val dy = py - it.y * height
        val r = rad(it)
        when (it.kind) {
            SHOULDER -> abs(dx) <= r * 1.4f && abs(dy) <= r
            DPAD -> hypot(dx, dy) <= r * 1.5f
            else -> hypot(dx, dy) <= r * 1.2f
        }
    }

    private fun label(cv: Canvas, c: Ctl, cx: Float, cy: Float, size: Float) {
        p.color = Color.WHITE; p.textSize = size; p.textAlign = Paint.Align.CENTER
        cv.drawText(c.label, cx, cy + size * .35f, p)
    }

    override fun onDraw(cv: Canvas) {
        cv.drawColor(0xFF0F1318.toInt())
        for (c in ctls) {
            val cx = c.x * width
            val cy = c.y * height
            val r = rad(c)
            p.style = Paint.Style.FILL
            p.color = if (c.down && c.kind != STICK && c.kind != DPAD) 0xFF3DDC84.toInt() else 0xFF2B3440.toInt()
            when (c.kind) {
                STICK -> {
                    cv.drawCircle(cx, cy, r, p)
                    p.color = if (c.down) 0xFF3DDC84.toInt() else 0xFF55616F.toInt()
                    cv.drawCircle(cx + c.kx * r * .5f, cy + c.ky * r * .5f, r * .5f, p)
                }
                DPAD -> {
                    cv.drawRoundRect(cx - r * .38f, cy - r, cx + r * .38f, cy + r, 14f, 14f, p)
                    cv.drawRoundRect(cx - r, cy - r * .38f, cx + r, cy + r * .38f, 14f, 14f, p)
                    if (c.down && (c.kx != 0f || c.ky != 0f)) {
                        p.color = 0xFF3DDC84.toInt()
                        cv.drawCircle(cx + c.kx * r * .65f, cy + c.ky * r * .65f, r * .22f, p)
                    }
                }
                BTN -> { cv.drawCircle(cx, cy, r, p); label(cv, c, cx, cy, r * .9f) }
                else -> {
                    cv.drawRoundRect(cx - r * 1.3f, cy - r * .6f, cx + r * 1.3f, cy + r * .6f, r * .4f, r * .4f, p)
                    label(cv, c, cx, cy, r * .7f)
                }
            }
            if (edit && c === sel) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = 0xFFFFC107.toInt()
                cv.drawCircle(cx, cy, r * 1.4f, p)
            }
        }
    }

    private fun press(c: Ctl) {
        c.down = true
        if (c.bit >= 0) pad.button(c.bit, true)
        if (c.id == "LT") pad.trig(0, 255)
        if (c.id == "RT") pad.trig(1, 255)
    }
    private fun update(c: Ctl, px: Float, py: Float) {
        if (c.kind != STICK && c.kind != DPAD) return
        var dx = (px - c.x * width) / rad(c)
        var dy = (py - c.y * height) / rad(c)
        if (c.kind == STICK) {
            val l = hypot(dx, dy)
            if (l > 1f) { dx /= l; dy /= l }
            c.kx = dx; c.ky = dy
            pad.stick(c.id == "LS", dx, dy)
        } else {
            c.kx = if (dx > .35f) 1f else if (dx < -.35f) -1f else 0f
            c.ky = if (dy > .35f) 1f else if (dy < -.35f) -1f else 0f
            pad.dpad(c.kx.toInt(), c.ky.toInt())
        }
    }
    private fun releaseCtl(c: Ctl) {
        c.down = false; c.kx = 0f; c.ky = 0f
        if (c.bit >= 0) pad.button(c.bit, false)
        if (c.id == "LT") pad.trig(0, 0)
        if (c.id == "RT") pad.trig(1, 0)
        if (c.kind == STICK) pad.stick(c.id == "LS", 0f, 0f)
        if (c.kind == DPAD) pad.dpad(0, 0)
    }
    private fun releaseAll() { for (c in ctls) if (c.down) releaseCtl(c); owner.clear() }

        override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) requestUnbufferedDispatch(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                val c = hit(e.getX(i), e.getY(i))
                if (c != null) {
                    owner[e.getPointerId(i)] = c
                    if (edit) { sel = c; gx = e.getX(i) - c.x * width; gy = e.getY(i) - c.y * height }
                    else { press(c); update(c, e.getX(i), e.getY(i)); performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
                }
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) {
                val c = owner[e.getPointerId(i)] ?: continue
                if (edit) {
                    c.x = ((e.getX(i) - gx) / width).coerceIn(.03f, .97f)
                    c.y = ((e.getY(i) - gy) / height).coerceIn(.05f, .95f)
                } else update(c, e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                owner.remove(e.getPointerId(e.actionIndex))?.let { if (!edit) releaseCtl(it) }
            MotionEvent.ACTION_CANCEL -> releaseAll()
        }
        invalidate()
        return true
    }
}
