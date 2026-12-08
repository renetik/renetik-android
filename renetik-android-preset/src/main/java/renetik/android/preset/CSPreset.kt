package renetik.android.preset

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import renetik.android.core.kotlin.unexpected
import renetik.android.core.lang.value.isTrue
import renetik.android.core.lang.variable.setFalse
import renetik.android.core.lang.variable.setTrue
import renetik.android.event.CSEvent.Companion.event
import renetik.android.event.CSSuspendEvent.Companion.suspendEvent
import renetik.android.event.change.CSHasChange
import renetik.android.event.change.delegate
import renetik.android.event.change.invoke
import renetik.android.event.invoke
import renetik.android.event.lifecycle.CSHasDestruct
import renetik.android.event.lifecycle.CSModel
import renetik.android.event.property.CSProperty.Companion.property
import renetik.android.event.registration.plus
import renetik.android.preset.property.CSPresetKeyData
import renetik.android.store.CSStore
import renetik.android.store.type.CSJsonObjectStore.Companion.CSJsonObjectStore

class CSPreset<PresetListItem : CSPresetItem,
        PresetList : CSPresetItemList<PresetListItem>>(
    parent: CSHasDestruct, val parentStore: CSStore,
    key: String, val list: PresetList,
    notFoundItem: (CSStore) -> PresetListItem, defaultItemId: String? = null,
) : CSModel(parent), CSHasChange<Unit> {

    companion object {
        fun <PresetItem : CSPresetItem,
                PresetList : CSPresetItemList<PresetItem>> CSPreset(
            parent: CSHasDestruct, parentPreset: CSPreset<*, *>,
            key: String, list: PresetList,
            notFoundItem: (CSStore) -> PresetItem, defaultItemId: String? = null,
        ): CSPreset<PresetItem, PresetList> = CSPreset(
            parent, parentPreset.store, key, list, notFoundItem, defaultItemId
        ).also { preset ->
            parentPreset.add(preset)
        }

        const val PresetTitleKey = "preset title"
    }

    val id = "$key preset"
    val isFollowStore = property(true)
    val onReload = suspendEvent<PresetListItem>()
    val isReloadInternal = property(false)
    val eventLoad = event<PresetListItem>()
    val eventLoadData = event<PresetListItem>()

    /** Fires once [reload] loaded data, with the data the store then holds. */
    val eventDataLoaded = event<Map<String, Any?>>()
    val eventSave = suspendEvent<PresetListItem>()
    val eventChange = event<PresetListItem>()
    val eventDelete = suspendEvent<PresetListItem>()
    val properties = mutableListOf<CSPresetKeyData>()
    val presets = mutableListOf<CSPreset<*, *>>()

    val store = CSPresetStore(this)
    val listItem = CSPresetListItem(this, notFoundItem, defaultItemId)
    val overrides = CSPresetOverrides(this)
    val title = property(this, PresetTitleKey, getDefault = { listItem.value.title.value })
        .trackModified()
    val itemTitle = listItem.delegate(this, fromValueChild = { it.title })

    fun clear() {
        store.clear()
        store.clearKeyData()
        listItem.clearKeyData()
        properties.toList().forEach { it.clear() }
    }

    /**
     * Whether this preset differs from its item. Without a found item it has none to differ from.
     */
    val isModified: Boolean
        get() = !listItem.isNotFound && isModifiedIn(listItem.value.store)

    private fun isModifiedIn(store: CSStore): Boolean =
        properties.any { it.isTrackedModifiedIn(store) } ||
                presets.any { it.isModifiedInParent(store) }

    /** Whether this inner preset differs from what [parentItemStore] loads into it. */
    fun isModifiedInParent(parentItemStore: CSStore): Boolean =
        parentItemStore.getMap(store.key)?.let { data ->
            isModifiedIn(CSJsonObjectStore(overrides.fullData(data)))
        } ?: isModifiedIn(listItem.value.store)

    fun <T : CSPresetKeyData> add(property: T): T {
        if (property in properties) unexpected()
        properties += property
        property.eventDestruct { properties -= property }
        return property
    }

    private fun add(preset: CSPreset<*, *>) {
        if (preset in presets) unexpected()
        preset.overrides.parent = this
        preset + isReloadInternal.onChange { preset.isReloadInternal.value = it }
        add(preset.listItem)
        presets += preset
        preset.eventDestruct { presets -= preset }
    }

    /**
     * [load], [reload] and [save] of a preset, the presets inside it and those it is in run one at
     * a time, each waiting for the one before. What they run must not call them again.
     */
    private val mutex: Mutex by lazy { overrides.parent?.mutex ?: Mutex() }

    /**
     * Selects and loads [item] once a running load or save is done. For everything the user
     * triggers. Does nothing when [item] is already selected; [reload] loads it again.
     */
    suspend fun load(item: PresetListItem) = mutex.withLock { loadImmediate(item) }

    /** [load] by id. Without an item of [itemId] in the list, the preset only keeps the id. */
    suspend fun load(itemId: String) = mutex.withLock { loadImmediate(itemId) }

    /**
     * [load] without waiting. Only for a load that is part of another load or a bigger change,
     * where waiting could never end.
     */
    fun loadImmediate(item: PresetListItem) = listItem.load(item)

    fun loadImmediate(itemId: String) = listItem.load(itemId)

    suspend fun reload() = mutex.withLock {
        listItem.refreshItem()
        val item = listItem.value
        onReload.fire(item)
        reload(listItem.value)
    }

    /** Loads the selected item again without waiting, for the same cases as [loadImmediate]. */
    fun reloadImmediate() = reload(listItem.value)

    internal fun reload(item: PresetListItem) {
        val isAlreadyReloading = isReloadInternal.isTrue
        if (!isAlreadyReloading) isReloadInternal.setTrue()
        eventLoad(item)
        reload(item.store.data)
        eventChange(item)
        if (!isAlreadyReloading) isReloadInternal.setFalse()
    }

    fun reload(data: Map<String, Any?>) {
        eventLoadData(listItem.value)
        store.reload(data)
        properties.toList().forEach { if (!it.isDestructed) it.onStoreLoaded() }
        presets.toList().forEach { if (!it.isDestructed) it.store.onStoreLoaded() }
        // Saved last, as loading writes values the data does not store.
        store.save()
        overrides.onLoaded()
        eventDataLoaded(store.data)
    }

    fun reloadStored(stored: Map<String, Any?>) {
        overrides.onLoadStored(stored)
        reload(overrides.fullData(stored))
    }

    suspend fun saveAsCurrent() = save(listItem.value)

    /**
     * Runs [onSaveToItem] and [onSaved], then fires [eventSave]. A failing step reaches the caller
     * and [eventSave] does not fire. [edit] changes the data the step saves into the item.
     */
    suspend fun save(
        item: PresetListItem, onSaved: () -> Unit = {}, edit: (CSStore) -> Unit = {}
    ) = mutex.withLock {
        onSaveToItem(item, edit)
        onSaved()
        eventSave.fire(item)
    }

    /**
     * Selects [item], which holds what this preset was just saved as, without loading it. Takes up
     * the keys only [item] stores, as a load does, so none of them counts as removed from it.
     */
    fun linkSaved(item: PresetListItem) {
        listItem.linkWithoutLoad(item)
        val itemOnlyData = item.store.data - store.data.keys
        if (itemOnlyData.isNotEmpty()) store.load(itemOnlyData)
    }

    suspend fun delete(item: PresetListItem) {
        list.remove(item)
        eventDelete.fire(item)
    }

    override fun toString() = "$id ${super.toString()}"

    fun onBeforeChange(function: () -> Unit) = eventLoad.listen { function() }

    override fun onChange(function: (Unit) -> Unit) =
        eventChange.listen { function(Unit) }

    @Suppress("UNUSED_ANONYMOUS_PARAMETER")
    var onSaveToParentPresetItemStore: (String, CSStore) -> Unit =
        { _, itemStore -> this.store.saveTo(itemStore) }

    var onSaveToItem: suspend (item: PresetListItem, edit: (CSStore) -> Unit) -> Unit =
        { _, _ -> }
}
