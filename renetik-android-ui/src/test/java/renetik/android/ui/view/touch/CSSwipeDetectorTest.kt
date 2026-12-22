package renetik.android.ui.view.touch

import android.view.MotionEvent
import android.view.MotionEvent.ACTION_CANCEL
import android.view.MotionEvent.ACTION_DOWN
import android.view.MotionEvent.ACTION_MOVE
import android.view.MotionEvent.ACTION_POINTER_DOWN
import android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT
import android.view.MotionEvent.ACTION_POINTER_UP
import android.view.MotionEvent.ACTION_UP
import android.view.MotionEvent.PointerCoords
import android.view.MotionEvent.PointerProperties
import android.view.View
import android.view.View.MeasureSpec.EXACTLY
import android.view.View.MeasureSpec.makeMeasureSpec
import android.view.ViewConfiguration
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import renetik.android.testing.TestApplication
import renetik.android.testing.context
import renetik.android.ui.view.touch.CSSwipeDetector.CSSwipeType
import renetik.android.ui.view.touch.CSSwipeDetector.CSSwipeType.BottomToTop
import renetik.android.ui.view.touch.CSSwipeDetector.CSSwipeType.LeftToRight

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApplication::class)
class CSSwipeDetectorTest {

    private val view = View(context)
    private val swipes = mutableListOf<CSSwipeType>()
    private val detector = CSSwipeDetector(view, distance = 30, action = { swipes += it })

    private fun touch(action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(0, 0, action, x, y, 0)
        detector.onTouch(view, event)
        event.recycle()
    }

    @Test
    fun firesOncePerGesture() {
        touch(ACTION_DOWN, 0f, 0f)
        listOf(20f, 40f, 60f, 0f, -60f).forEach { touch(ACTION_MOVE, it, 0f) }
        touch(ACTION_UP, -60f, 0f)
        assertEquals(listOf(LeftToRight), swipes)

        touch(ACTION_DOWN, 0f, 100f)
        touch(ACTION_MOVE, 0f, 50f)
        assertEquals(listOf(LeftToRight, BottomToTop), swipes)
    }

    @Test
    fun ignoresAMoveWithinTheDistance() {
        touch(ACTION_DOWN, 0f, 0f)
        touch(ACTION_MOVE, 30f, 30f)
        touch(ACTION_UP, 30f, 30f)
        assertEquals(emptyList<CSSwipeType>(), swipes)
    }

    @Test
    fun theViewIsPressedOnlyWhileTheFingerMoves() {
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        listOf(ACTION_UP, ACTION_CANCEL).forEach { end ->
            touch(ACTION_DOWN, 0f, 0f)
            touch(ACTION_MOVE, touchSlop, 0f)
            assertEquals(false, view.isPressed)

            touch(ACTION_MOVE, 0f, touchSlop + 1)
            assertEquals(true, view.isPressed)

            touch(end, 0f, touchSlop + 1)
            assertEquals(false, view.isPressed)
        }
        assertEquals(false, view.isClickable)
    }

    @Test
    fun theViewIsNoLongerPressedOnceItIsSwiped() {
        touch(ACTION_DOWN, 0f, 0f)
        touch(ACTION_MOVE, 25f, 0f)
        assertEquals(true, view.isPressed)

        listOf(100f, 200f).forEach {
            touch(ACTION_MOVE, it, 0f)
            assertEquals(false, view.isPressed)
        }
    }

    /** Touches [view] through [parent], which gives it the events in its own coordinates. */
    private fun touch(parent: FrameLayout, action: Int, vararg pointers: Pair<Int, Float>) {
        val properties = pointers.map { (pointerId, _) -> PointerProperties().apply { id = pointerId } }
        val positions = pointers.map { (_, position) -> PointerCoords().apply { x = position; y = 10f } }
        val event = MotionEvent.obtain(0, 0, action, pointers.size, properties.toTypedArray(),
            positions.toTypedArray(), 0, 0, 1f, 1f, 0, 0, 0, 0)
        parent.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun parentWithView() = FrameLayout(context).apply {
        addView(view, FrameLayout.LayoutParams(1000, 40))
        measure(makeMeasureSpec(2000, EXACTLY), makeMeasureSpec(400, EXACTLY))
        layout(0, 0, 2000, 400)
    }

    private fun pointerAction(action: Int, index: Int) = action or (index shl ACTION_POINTER_INDEX_SHIFT)

    @Test
    fun twoFingersThatTapAreNoSwipe() {
        val parent = parentWithView()
        touch(parent, ACTION_DOWN, 0 to 100f)
        touch(parent, pointerAction(ACTION_POINTER_DOWN, 1), 0 to 100f, 1 to 600f)
        touch(parent, pointerAction(ACTION_POINTER_UP, 0), 0 to 100f, 1 to 600f)
        touch(parent, ACTION_MOVE, 1 to 601f)
        touch(parent, ACTION_UP, 1 to 601f)
        assertEquals(emptyList<CSSwipeType>(), swipes)
    }

    @Test
    fun theFirstFingerSwipesWhileAnotherOneRests() {
        val parent = parentWithView()
        touch(parent, ACTION_DOWN, 1 to 600f)
        touch(parent, pointerAction(ACTION_POINTER_DOWN, 0), 0 to 100f, 1 to 600f)
        touch(parent, ACTION_MOVE, 0 to 100f, 1 to 640f)
        assertEquals(listOf(LeftToRight), swipes)
    }

    @Test
    fun aStillFingerOnAViewThatMovesIsNoSwipe() {
        val parent = parentWithView()
        view.layout(500, 0, 1500, 40)
        touch(parent, ACTION_DOWN, 0 to 700f)
        view.layout(200, 0, 1200, 40)
        touch(parent, ACTION_MOVE, 0 to 701f)
        touch(parent, ACTION_UP, 0 to 701f)
        assertEquals(emptyList<CSSwipeType>(), swipes)
    }
}
