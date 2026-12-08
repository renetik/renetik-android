package renetik.android.preset

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import renetik.android.core.base.CSTestApplication
import renetik.android.core.lang.variable.setFalse
import renetik.android.core.lang.variable.setTrue
import renetik.android.event.lifecycle.CSModel
import renetik.android.json.CSJson
import renetik.android.preset.CSPreset.Companion.CSPreset
import renetik.android.preset.model.ClearPresetItemId
import renetik.android.preset.model.NotFoundPresetItem
import renetik.android.preset.model.TestCSPresetItemList
import renetik.android.preset.model.userCategory
import renetik.android.preset.property.CSPresetProperty
import renetik.android.store.type.CSJsonObjectStore

/** An inner preset whose parent stores only what it changes, so the rest follows its item. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = CSTestApplication::class)
class CSPresetOverridesTest {
    private val parent = CSModel()
    private val sessions = TestCSPresetItemList(ClearPresetItemId)
    private val singles = TestCSPresetItemList("single")
    private val session = sessions.createItem("session", userCategory)
    private val single get() = singles.items.first()
    private lateinit var preset: CSPreset<CSPresetItem, TestCSPresetItemList>
    private lateinit var track: CSPreset<CSPresetItem, TestCSPresetItemList>
    private lateinit var volume: CSPresetProperty<Int>
    private lateinit var pan: CSPresetProperty<Int>

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        CSJson.forceString = true
        single.store.reload(mapOf("volume" to "1", "pan" to "2"))
        preset = CSPreset(
            parent, CSJsonObjectStore(), "preset", sessions,
            notFoundItem = { NotFoundPresetItem() }
        ).init()
        track = trackPreset("track")
        volume = track.property(parent, "volume", 5).trackModified()
        pan = track.property(parent, "pan", 6)
    }

    @After
    fun tearDown() {
        parent.onDestruct()
        CSJson.forceString = false
        Dispatchers.resetMain()
    }

    private fun trackPreset(key: String): CSPreset<CSPresetItem, TestCSPresetItemList> =
        CSPreset(parent, preset, key, singles, notFoundItem = { NotFoundPresetItem() })
            .apply { overrides.isEnabled = true }.init()

    private fun innerPreset(
        outer: CSPreset<*, *>, key: String, list: TestCSPresetItemList = singles
    ): CSPreset<CSPresetItem, TestCSPresetItemList> =
        CSPreset(parent, outer, key, list, notFoundItem = { NotFoundPresetItem() }).init()

    private fun loadSessionStoringLateTrack(stored: Map<String, Any?>) {
        session.store.reload(
            mapOf("late preset current" to single.id, "late preset store" to stored))
        preset.loadImmediate(session)
        preset.reloadImmediate()
    }

    private fun loadSession(stored: Map<String, Any?>, linkedId: String = single.id) {
        session.store.reload(mapOf(track.listItem.key to linkedId, track.store.key to stored))
        preset.loadImmediate(session)
        preset.reloadImmediate()
    }

    @Test
    fun aStoredKeyLiesOverItsItemAndLeavesTheParentUnmodified() {
        loadSession(mapOf("pan" to "9"))

        assertEquals(1, volume.value)
        assertEquals(9, pan.value)
        assertFalse(preset.isModified)
        assertEquals(mapOf("pan" to "9"), track.overrides.changes)
    }

    @Test
    fun aKeyThatIsNotStoredFollowsItsItem() {
        loadSession(mapOf("pan" to "9"))

        single.store.set("volume", "3")
        preset.reloadImmediate()

        assertEquals(3, volume.value)
        assertEquals(9, pan.value)
    }

    @Test
    fun aPresetLoadedFromItsLinkHasNoChanges() {
        loadSession(emptyMap())

        assertEquals(emptyMap<String, Any?>(), track.overrides.changes)
    }

    @Test
    fun aValueChangedAfterLoadJoinsTheStoredKeys() {
        loadSession(mapOf("pan" to "9"))

        volume.value = 7

        assertEquals(mapOf("pan" to "9", "volume" to "7"), track.overrides.changes)
    }

    @Test
    fun aValueChangedBackToItsItemIsNoChange() {
        loadSession(mapOf("pan" to "9"))

        pan.value = 2

        assertEquals(emptyMap<String, Any?>(), track.overrides.changes)
    }

    @Test
    fun aKeyRemovedFromItsItemStaysRemovedAfterReload() {
        loadSession(emptyMap())

        pan.clear()
        val changes = track.overrides.changes
        assertEquals(mapOf("pan" to null), changes)
        loadSession(changes)

        assertEquals(6, pan.value)
    }

    @Test
    fun aPresetCreatedAfterItsParentLoadedLiesItsStoredKeysOverItsItem() {
        loadSessionStoringLateTrack(mapOf("pan" to "9"))

        val late = trackPreset("late")

        assertEquals(1, late.property(parent, "volume", 5).value)
        assertEquals(9, late.property(parent, "pan", 6).value)
        assertEquals(mapOf("pan" to "9"), late.overrides.changes)
    }

    @Test
    fun aPresetRestoredFromAnEarlierRunStoresOnlyItsChanges() {
        loadSessionStoringLateTrack(mapOf("pan" to "9"))
        preset.store.set("late preset store",
            mapOf("volume" to "1", "pan" to "9", "written by load" to "8"))

        val late = trackPreset("late")
        val volume = late.property(parent, "volume", 5)

        assertEquals(mapOf("pan" to "9"), late.overrides.changes)
        volume.value = 7
        assertEquals(mapOf("pan" to "9", "volume" to "7"), late.overrides.changes)
    }

    @Test
    fun aValueSetInAnEarlierRunIsAChange() {
        loadSessionStoringLateTrack(mapOf("pan" to "9"))
        preset.store.set("late preset store",
            mapOf("volume" to "1", "pan" to "9", "note" to "G", "session value" to "on"))

        val late = trackPreset("late")
        late.property(parent, "note", "none")
        late.property(parent, "session value", "off").followPresetOnlyIfStored()

        assertEquals(mapOf("pan" to "9", "note" to "G"), late.overrides.changes)
    }

    @Test
    fun anInnerPresetModifiedInAnEarlierRunIsAChange() {
        loadSessionStoringLateTrack(mapOf("pan" to "9"))
        preset.store.set("late preset store", mapOf("volume" to "1", "pan" to "9",
            "modified preset store" to mapOf("volume" to "8"),
            "loaded preset store" to mapOf("volume" to "1")))

        val late = trackPreset("late")
        for (key in listOf("modified", "loaded"))
            innerPreset(late, key).property(parent, "volume", 5).trackModified()

        assertEquals(setOf("pan", "modified preset store"), late.overrides.changes.keys)
    }

    @Test
    fun aValueKeptWhileItsItemLoadsIsAChange() {
        pan.value = 9
        pan.isFollowPreset.setFalse()

        track.reloadImmediate()

        assertEquals(mapOf("pan" to "9"), track.overrides.changes)
    }

    @Test
    fun aDefaultKeptWhileItsItemStoresNoneIsNoChange() {
        val kept = track.property(parent, "kept", 3)
        kept.isFollowPreset.setFalse()

        track.reloadImmediate()

        assertEquals("3", track.store.data["kept"])
        assertEquals(emptyMap<String, Any?>(), track.overrides.changes)
    }

    @Test
    fun anInnerPresetKeptWhileItsItemLoadsStoresItsLinkWithItsData() {
        val racks = TestCSPresetItemList("rack")
        val keptRack = racks.createItem("kept", userCategory)
        keptRack.store.reload(mapOf("gain" to "2"))
        single.store.reload(mapOf("volume" to "1", "pan" to "2",
            "fx preset current" to "rack", "fx preset store" to mapOf("gain" to "1")))
        val fx = innerPreset(track, "fx", racks)
        val gain = fx.property(parent, "gain", 0)
        fx.loadImmediate(keptRack)
        fx.isFollowStore.setFalse()
        track.reloadImmediate()
        fx.isFollowStore.setTrue()

        loadSession(track.overrides.changes)

        assertEquals(keptRack.id, fx.listItem.value.id)
        assertEquals(2, gain.value)
    }

    @Test
    fun anInnerPresetAsItsItemStoresItIsNoChange() {
        single.store.reload(mapOf("volume" to "1", "pan" to "2",
            "fx preset store" to mapOf("volume" to "8")))
        val fx = innerPreset(track, "fx")
        fx.property(parent, "volume", 5).trackModified()
        innerPreset(fx, "written by load")

        loadSession(emptyMap())

        assertEquals(emptyMap<String, Any?>(), track.overrides.changes)
    }

    @Test
    fun anInnerPresetNotFoundSinceAnEarlierRunStoresItsLinkWithItsData() {
        loadSessionStoringLateTrack(mapOf("pan" to "9"))
        val fxChanges = mapOf("fx preset current" to "deleted",
            "fx preset store" to mapOf("volume" to "8"))
        preset.store.set("late preset store", mapOf("volume" to "1", "pan" to "9") + fxChanges)

        val late = trackPreset("late")
        innerPreset(late, "fx").property(parent, "volume", 5)

        assertEquals(mapOf("pan" to "9") + fxChanges, late.overrides.changes)
    }

    @Test
    fun linkingTheItemAPresetWasSavedIntoLoadsNothingAndLeavesNoChange() {
        loadSession(mapOf("pan" to "9"))
        track.property(parent, "isMute", false)
        val saved = singles.createItem("saved", userCategory)
        saved.store.reload(mapOf("volume" to "1", "pan" to "9", "isMute" to "false"))
        var loads = 0
        track.eventLoadData.listen { loads++ }

        track.linkSaved(saved)

        assertEquals(0, loads)
        assertEquals(saved.id, preset.store.getString(track.listItem.key))
        assertEquals(9, pan.value)
        assertEquals(emptyMap<String, Any?>(), track.overrides.changes)
    }

    @Test
    fun reloadingThePresetFromItsItemDropsWhatItsParentStored() {
        loadSession(mapOf("pan" to "9"))

        track.reloadImmediate()

        assertEquals(2, pan.value)
        assertEquals(emptyMap<String, Any?>(), track.overrides.changes)
    }

    @Test
    fun aPresetWithoutItsItemLoadsOnlyWhatItsParentStored() {
        loadSession(mapOf("pan" to "9"), linkedId = "missing")

        assertEquals(5, volume.value)
        assertEquals(9, pan.value)
    }

    @Test
    fun aPresetItsParentItemStoresWholeLoadsOnlyThatData() {
        track.overrides.isStoredWholeBy = { it == session }

        loadSession(mapOf("pan" to "9"))

        assertEquals(5, volume.value)
        assertEquals(9, pan.value)
        assertFalse(preset.isModified)
    }

    @Test
    fun aPresetWithoutOverridesLoadsOnlyWhatItsParentStored() {
        track.overrides.isEnabled = false

        loadSession(mapOf("pan" to "9"))

        assertEquals(5, volume.value)
    }
}
