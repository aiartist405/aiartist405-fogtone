package com.fogtone.launcher

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Side-by-side full-screen pages you swipe between (News | Home | My apps).
 * Touches that aren't a horizontal swipe are handed to [extraTouch], so the home
 * screen keeps its long-press, swipe-up and swipe-down gestures.
 */
class PagerLayout @JvmOverloads constructor(
    ctx: Context,
    attrs: AttributeSet? = null
) : ViewGroup(ctx, attrs) {

    var current = 1
        private set
    var onPageChanged: ((Int) -> Unit)? = null
    var onScrollPos: ((Float) -> Unit)? = null
    var extraTouch: ((MotionEvent) -> Unit)? = null

    private val scroller = OverScroller(ctx, DecelerateInterpolator(2f))
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var velocity: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var dragPos = 0f
    private var dragging = false

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val cw = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
        val ch = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(cw, ch)
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        for (i in 0 until childCount) getChildAt(i).layout(i * w, 0, (i + 1) * w, h)
        if (changed && !dragging && scroller.isFinished) scrollTo(current * w, 0)
    }

    private val maxScroll: Int get() = maxOf(0, childCount - 1) * width

    private fun track(ev: MotionEvent) {
        val vt = velocity ?: VelocityTracker.obtain().also { velocity = it }
        vt.addMovement(ev)
    }

    /** Return true when a touch starting at this screen point belongs to the page (e.g. a web page), not to paging. */
    var ownsTouch: ((rawX: Float, rawY: Float, dx: Float) -> Boolean)? = null
    private var touchOwned = false
    private var downRawX = 0f
    private var downRawY = 0f

    /** While true (e.g. dragging a widget screen up), sideways swipes are ignored. */
    var blockHorizontal = false

    /** Lets another view (the widget screens) drive a sideways swipe. */
    fun dragBy(dx: Float) {
        if (!dragging) {
            dragging = true
            dragPos = scrollX.toFloat()
            if (!scroller.isFinished) scroller.abortAnimation()
        }
        dragPos = (dragPos + dx).coerceIn(0f, maxScroll.toFloat())
        scrollTo(dragPos.roundToInt(), 0)
    }

    fun release(vx: Float) {
        if (!dragging) return
        settle(vx)
        dragging = false
    }

    private fun isHorizontal(ev: MotionEvent): Boolean {
        if (blockHorizontal || touchOwned) return false
        val dx = abs(ev.x - downX)
        val horizontal = dx > slop && dx > abs(ev.y - downY) * 1.3f
        if (horizontal && ownsTouch?.invoke(downRawX, downRawY, ev.x - downX) == true) {
            touchOwned = true // this swipe belongs to the page (e.g. a photo carousel)
            return false
        }
        return horizontal
    }

    private fun startDrag(ev: MotionEvent) {
        dragging = true
        lastX = ev.x
        dragPos = scrollX.toFloat()
        if (!scroller.isFinished) scroller.abortAnimation()
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    private fun cancelExtra(ev: MotionEvent) {
        val c = MotionEvent.obtain(ev)
        c.action = MotionEvent.ACTION_CANCEL
        extraTouch?.invoke(c)
        c.recycle()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                velocity?.clear()
                track(ev)
                downX = ev.x
                downY = ev.y
                lastX = ev.x
                dragging = false
                touchOwned = false
                downRawX = ev.rawX
                downRawY = ev.rawY
                if (!scroller.isFinished) {
                    startDrag(ev)
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                track(ev)
                if (!dragging && isHorizontal(ev)) {
                    startDrag(ev)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return dragging
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                velocity?.clear()
                track(ev)
                downX = ev.x
                downY = ev.y
                lastX = ev.x
                if (!scroller.isFinished) startDrag(ev) else extraTouch?.invoke(ev)
            }
            MotionEvent.ACTION_MOVE -> {
                track(ev)
                if (!dragging) {
                    if (isHorizontal(ev)) {
                        startDrag(ev)
                        cancelExtra(ev)
                    } else {
                        extraTouch?.invoke(ev)
                        return true
                    }
                }
                val dx = lastX - ev.x
                lastX = ev.x
                dragPos = (dragPos + dx).coerceIn(0f, maxScroll.toFloat())
                scrollTo(dragPos.roundToInt(), 0)
            }
            MotionEvent.ACTION_UP -> {
                track(ev)
                if (dragging) {
                    val vt = velocity
                    var vx = 0f
                    if (vt != null) {
                        vt.computeCurrentVelocity(1000)
                        vx = vt.xVelocity
                    }
                    settle(vx)
                    dragging = false
                } else {
                    extraTouch?.invoke(ev)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    settle(0f)
                    dragging = false
                } else {
                    extraTouch?.invoke(ev)
                }
            }
        }
        return true
    }

    private fun settle(vx: Float) {
        val w = width
        if (w == 0) return
        val cur = scrollX.toFloat() / w
        val target = when {
            vx < -800f -> floor(cur).toInt() + 1
            vx > 800f -> ceil(cur).toInt() - 1
            else -> cur.roundToInt()
        }.coerceIn(0, maxOf(0, childCount - 1))
        animateTo(target)
    }

    private fun animateTo(page: Int) {
        val dx = page * width - scrollX
        scroller.startScroll(scrollX, 0, dx, 0, 320)
        postInvalidateOnAnimation()
        if (page != current) {
            current = page
            onPageChanged?.invoke(page)
        }
    }

    fun setPage(page: Int, animate: Boolean) {
        val p = page.coerceIn(0, maxOf(0, childCount - 1))
        if (!animate || width == 0) {
            scroller.abortAnimation()
            val changed = p != current
            current = p
            scrollTo(p * width, 0)
            if (changed) onPageChanged?.invoke(p)
        } else {
            animateTo(p)
        }
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.currX, scroller.currY)
            postInvalidateOnAnimation()
        }
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (width > 0) onScrollPos?.invoke(l.toFloat() / width)
    }
}
