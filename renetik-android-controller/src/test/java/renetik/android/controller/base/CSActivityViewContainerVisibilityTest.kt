package renetik.android.controller.base

import android.os.Bundle
import android.widget.FrameLayout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric.buildActivity
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import renetik.android.core.lang.CSLayoutRes.Companion.layout
import renetik.android.core.lang.value.isTrue
import renetik.android.core.lang.variable.assign
import renetik.android.event.change.action
import renetik.android.event.property.CSProperty.Companion.property
import renetik.android.testing.TestApplication
import renetik.android.ui.R.layout.cs_frame_match
import renetik.android.ui.protocol.add
import renetik.android.ui.protocol.onShowUntilHide
import renetik.android.ui.view.gone
import renetik.android.ui.view.show

/** A plain container has no CSView, yet hiding and showing it hides and shows the ones inside. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApplication::class)
class CSActivityViewContainerVisibilityTest {

    private class Activity : CSViewActivity<CSActivityView<FrameLayout>>() {
        override fun createView() =
            CSActivityView<FrameLayout>(this, layout(cs_frame_match))

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContentView()
        }
    }

    private val activityController = buildActivity(Activity::class.java).setup()
    private val parent = activityController.get().activityView
    private val container = FrameLayout(parent)
    private val isActive = property(false)
    private var shownActive = false

    init {
        parent.view.addView(FrameLayout(parent).apply { addView(container) })
    }

    private fun addContent(): CSActivityView<FrameLayout> {
        val content = CSActivityView(parent, FrameLayout(parent))
        val panel = CSActivityView(content, FrameLayout(parent))
        panel.onShowUntilHide { isActive.action { shownActive = it } }
        content.view.add(panel)
        container.add(content)
        return panel
    }

    private fun assertBound(panel: CSActivityView<FrameLayout>) {
        assertTrue(panel.isVisibility.isTrue)
        isActive assign true
        assertTrue(shownActive)
    }

    @Test
    fun contentAddedToHiddenContainerBindsOnceShown() {
        container.gone()
        val panel = addContent()
        assertFalse(panel.isVisibility.isTrue)

        container.show()
        assertBound(panel)
    }

    @Test
    fun contentResumedInHiddenContainerBindsOnceShown() {
        val panel = addContent()
        container.gone()
        activityController.pause().resume()

        container.show()
        assertBound(panel)
    }

    @Test
    fun contentOfHiddenContainerIsUnbound() {
        val panel = addContent()
        assertTrue(panel.isVisibility.isTrue)

        container.gone()
        assertFalse(panel.isVisibility.isTrue)
        isActive assign true
        assertFalse(shownActive)
    }

    @Test
    fun nestedPlainContainersShowTheirContent() {
        val outer = container.parent as FrameLayout
        outer.gone()
        val panel = addContent()

        outer.show()
        assertBound(panel)
    }
}
