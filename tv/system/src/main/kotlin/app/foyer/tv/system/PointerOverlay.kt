package app.foyer.tv.system

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/** Mouse pointer drawn in a TYPE_ACCESSIBILITY_OVERLAY window. Main thread only. */
internal class PointerOverlay(private val context: Context) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val sizePx = (context.resources.displayMetrics.density * 36).toInt()
    private val view = PointerView(context)
    private val params = WindowManager.LayoutParams(
        sizePx, sizePx,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }

    private var attached = false
    private var x = 0f
    private var y = 0f
    private val hide = Runnable { setVisible(false) }

    private val screenW get() = wm.currentWindowMetrics.bounds.width()
    private val screenH get() = wm.currentWindowMetrics.bounds.height()

    /** Pointer hot spot in screen pixels. */
    val position: Pair<Float, Float> get() = x to y

    fun move(dx: Float, dy: Float) {
        if (x == 0f && y == 0f) { x = screenW / 2f; y = screenH / 2f }
        x = (x + dx).coerceIn(0f, (screenW - 1).toFloat())
        y = (y + dy).coerceIn(0f, (screenH - 1).toFloat())
        show()
    }

    /** Makes the pointer visible and restarts the idle timer. */
    fun show() {
        if (x == 0f && y == 0f) { x = screenW / 2f; y = screenH / 2f }
        update()
        if (!attached) {
            runCatching { wm.addView(view, params) }.onSuccess { attached = true }
        } else {
            wm.updateViewLayout(view, params)
        }
        view.visibility = View.VISIBLE
        handler.removeCallbacks(hide)
        handler.postDelayed(hide, IDLE_HIDE_MS)
    }

    private fun update() {
        params.x = (x - sizePx / 2f).toInt()
        params.y = (y - sizePx / 2f).toInt()
    }

    private fun setVisible(v: Boolean) { view.visibility = if (v) View.VISIBLE else View.INVISIBLE }

    fun destroy() {
        handler.removeCallbacks(hide)
        if (attached) runCatching { wm.removeView(view) }
        attached = false
    }

    private class PointerView(context: Context) : View(context) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF2A65A.toInt(); style = Paint.Style.STROKE
            strokeWidth = context.resources.displayMetrics.density * 3
        }
        override fun onDraw(canvas: Canvas) {
            val c = width / 2f
            canvas.drawCircle(c, c, width * 0.22f, fill)
            canvas.drawCircle(c, c, width * 0.36f, ring)
        }
    }

    private companion object { const val IDLE_HIDE_MS = 5000L }
}
