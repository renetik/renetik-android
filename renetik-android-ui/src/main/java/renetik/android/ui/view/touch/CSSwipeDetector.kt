package renetik.android.ui.view.touch

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.MotionEvent.ACTION_CANCEL
import android.view.MotionEvent.ACTION_DOWN
import android.view.MotionEvent.ACTION_MOVE
import android.view.MotionEvent.ACTION_POINTER_UP
import android.view.MotionEvent.ACTION_UP
import android.view.View
import android.view.ViewConfiguration
import renetik.android.core.kotlin.primitives.dp
import renetik.android.core.logging.CSLog.logDebug
import renetik.android.ui.view.touch.CSSwipeDetector.CSSwipeType.BottomToTop
import renetik.android.ui.view.touch.CSSwipeDetector.CSSwipeType.LeftToRight
import renetik.android.ui.view.touch.CSSwipeDetector.CSSwipeType.RightToLeft
import renetik.android.ui.view.touch.CSSwipeDetector.CSSwipeType.TopToBottom
import kotlin.math.abs

/**
 * Fires [action] once per gesture, as soon as the finger that started it moves farther than
 * [distance] on the screen. Other fingers on the view and a view that moves under a still finger
 * are no swipe. The view is pressed from the moment the finger starts to move until it swipes or
 * lifts, so a tap does not make it look like a button.
 */
class CSSwipeDetector(
    view: View,
    private val distance: Int = 30.dp,
    private val action: (CSSwipeType) -> Unit,
) : View.OnTouchListener {

    private var downX = 0F
    private var downY = 0F
    private var pointerId = 0
    private var isFinished = false
    private val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop

    init {
        view.setOnTouchListener(this)
    }

    enum class CSSwipeType {
        BottomToTop, LeftToRight, RightToLeft, TopToBottom
    }

    private fun onSwipe(view: View, type: CSSwipeType) {
        finish(view)
        action(type)
        logDebug { "$type" }
    }

    private fun finish(view: View) {
        isFinished = true
        view.isPressed = false
    }

    /** Screen position of the pointer at [index], as getRawX(index) needs Android 10. */
    private fun MotionEvent.screenX(index: Int) = getX(index) + rawX - x
    private fun MotionEvent.screenY(index: Int) = getY(index) + rawY - y

    private fun onMove(view: View, event: MotionEvent) {
        val pointer = event.findPointerIndex(pointerId)
        if (isFinished || pointer < 0) return
        val deltaX = event.screenX(pointer) - downX
        val deltaY = event.screenY(pointer) - downY
        when {
            deltaX > distance -> onSwipe(view, LeftToRight)
            deltaX < -distance -> onSwipe(view, RightToLeft)
            deltaY > distance -> onSwipe(view, TopToBottom)
            deltaY < -distance -> onSwipe(view, BottomToTop)
            maxOf(abs(deltaX), abs(deltaY)) > touchSlop -> view.isPressed = true
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            ACTION_DOWN -> {
                pointerId = event.getPointerId(0)
                downX = event.screenX(0)
                downY = event.screenY(0)
                isFinished = false
            }

            ACTION_MOVE -> onMove(view, event)

            ACTION_POINTER_UP ->
                if (event.getPointerId(event.actionIndex) == pointerId) finish(view)

            ACTION_UP, ACTION_CANCEL -> finish(view)
        }
        return true
    }
}
