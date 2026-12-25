package tw.v2t.app

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.abs
import kotlin.math.max

/**
 * 在 App 裡看截圖和影片畫面（以前是交給別的 App 開）。
 * 兩指縮放、拖曳、點兩下放大／還原；不只一張時左右滑換張；點一下藏起／顯示上面的按鈕。
 */
class ImageActivity : AppCompatActivity() {
    companion object {
        private const val PATHS = "paths"
        private const val INDEX = "index"

        fun open(c: Context, paths: List<String>, index: Int) {
            c.startActivity(Intent(c, ImageActivity::class.java)
                .putStringArrayListExtra(PATHS, ArrayList(paths)).putExtra(INDEX, index))
        }
    }

    private lateinit var paths: List<String>
    private var index = 0
    private lateinit var img: ZoomImageView
    private lateinit var bar: LinearLayout
    private lateinit var count: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        paths = intent.getStringArrayListExtra(PATHS).orEmpty()
        if (paths.isEmpty()) { finish(); return }
        index = (savedInstanceState?.getInt(INDEX) ?: intent.getIntExtra(INDEX, 0)).coerceIn(0, paths.size - 1)
        val dp = resources.displayMetrics.density

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        img = ZoomImageView(this).apply {
            contentDescription = getString(R.string.image)
            onTap = { bar.animate().alpha(if (bar.alpha > 0.5f) 0f else 1f).setDuration(150).start() }
            onSwipe = { step -> show(index + step, step) }
        }
        root.addView(img, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // 上面：關閉、第幾張（半透明黑底，淺色圖片上也看得到）
        bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0x66000000)
        }
        bar.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_clear); imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            val p = (12 * dp).toInt(); setPadding(p, p, p, p)
            contentDescription = getString(R.string.close)
            background = getDrawable(android.R.drawable.list_selector_background)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams((48 * dp).toInt(), (48 * dp).toInt()))
        count = TextView(this).apply { setTextColor(Color.WHITE); textSize = 16f; setPadding((8 * dp).toInt(), 0, 0, 0) }
        bar.addView(count)
        root.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            bar.setPadding(b.left + (4 * dp).toInt(), b.top, b.right, (4 * dp).toInt())
            insets
        }
        setContentView(root)
        show(index, 0)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt(INDEX, index)
    }

    /** 換到第 i 張。from：從哪一邊滑進來（1 = 右邊、-1 = 左邊、0 = 不動畫） */
    private fun show(i: Int, from: Int) {
        if (i !in paths.indices) return
        index = i
        img.setImageBitmap(load(paths[i]))
        count.text = if (paths.size > 1) "${i + 1} / ${paths.size}" else ""
        if (from != 0) {
            img.translationX = from * img.width * 0.25f; img.alpha = 0f
            img.animate().translationX(0f).alpha(1f).setDuration(180).start()
        }
    }

    /** 讀圖：太大的縮小到螢幕兩倍左右（放大看細節也夠清楚，又不會太吃記憶體） */
    private fun load(p: String): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(p, o)
        val dm = resources.displayMetrics
        // 長截圖放寬一點，不然縮到字看不清楚
        val long = o.outHeight > o.outWidth * 5 / 2
        val limit = if (long) 8192 else minOf(4096, 2 * max(dm.widthPixels, dm.heightPixels))
        var sc = 1
        while (max(o.outWidth, o.outHeight) / sc > limit || o.outWidth.toLong() * o.outHeight / (sc * sc) > 20_000_000) sc *= 2
        BitmapFactory.decodeFile(p, BitmapFactory.Options().apply { inSampleSize = sc })?.let { Images.upright(it, Images.rotation(java.io.File(p))) }
    }.getOrNull()
}

/** 可以縮放、拖曳的圖片。沒放大時左右快滑會呼叫 onSwipe（1 = 下一張、-1 = 上一張） */
class ZoomImageView(c: Context) : AppCompatImageView(c) {
    var onSwipe: ((Int) -> Unit)? = null
    var onTap: (() -> Unit)? = null

    private val m = Matrix()
    /** 相對於「整張放進畫面」的放大倍數 */
    private var scale = 1f
    private val maxScale = 6f
    private val zoomed get() = scale > 1.01f

    init { scaleType = ScaleType.MATRIX }

    override fun setImageBitmap(bm: Bitmap?) {
        super.setImageBitmap(bm)
        fit()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        fit()
    }

    /** 整張放進畫面、置中 */
    private fun fit() {
        val d = drawable ?: return
        if (width == 0 || height == 0 || d.intrinsicWidth <= 0) return
        val dw = d.intrinsicWidth.toFloat(); val dh = d.intrinsicHeight.toFloat()
        val base = minOf(width / dw, height / dh)
        scale = 1f
        m.setScale(base, base)
        m.postTranslate((width - dw * base) / 2, (height - dh * base) / 2)
        imageMatrix = m
    }

    /** 比畫面小的方向置中；比畫面大的方向不要拉出空白 */
    private fun clamp() {
        val d = drawable ?: return
        val r = RectF(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        m.mapRect(r)
        val dx = when {
            r.width() <= width -> (width - r.width()) / 2 - r.left
            r.left > 0 -> -r.left
            r.right < width -> width - r.right
            else -> 0f
        }
        val dy = when {
            r.height() <= height -> (height - r.height()) / 2 - r.top
            r.top > 0 -> -r.top
            r.bottom < height -> height - r.bottom
            else -> 0f
        }
        m.postTranslate(dx, dy)
        imageMatrix = m
    }

    private fun zoomTo(target: Float, x: Float, y: Float) {
        val ns = target.coerceIn(1f, maxScale)
        val k = ns / scale
        scale = ns
        m.postScale(k, k, x, y)
        clamp()
    }

    private fun animateZoom(target: Float, x: Float, y: Float) {
        val from = scale
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 200
            addUpdateListener { zoomTo(from + (target - from) * it.animatedFraction, x, y) }
            start()
        }
    }

    private val scaler = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            zoomTo(scale * d.scaleFactor, d.focusX, d.focusY)
            return true
        }
    })

    private val gestures = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (!zoomed || scaler.isInProgress) return false
            m.postTranslate(-dx, -dy)
            clamp()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            animateZoom(if (zoomed) 1f else 2.5f, e.x, e.y)
            return true
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            onTap?.invoke()
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (zoomed || e1 == null || e2.pointerCount > 1) return false
            val dx = e2.x - e1.x
            if (abs(dx) > width / 6f && abs(dx) > abs(e2.y - e1.y) * 1.5f) {
                onSwipe?.invoke(if (dx < 0) 1 else -1)
                return true
            }
            return false
        }
    })

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        gestures.onTouchEvent(e)
        return true
    }
}
