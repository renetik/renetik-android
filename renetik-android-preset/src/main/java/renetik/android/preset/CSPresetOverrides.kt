package renetik.android.preset

import renetik.android.preset.property.CSPresetKeyData
import renetik.android.preset.property.CSPresetPropertyBase
import renetik.android.preset.property.isModifiedIn
import renetik.android.store.CSStore
import renetik.android.store.type.CSJsonObjectStore.Companion.CSJsonObjectStore

/**
 * Lets a parent store only what a preset changes from its item, so the rest follows the item. On
 * load the stored data lies over the item's data, unless the parent's item stores this preset
 * whole. [changes] holds what differs from the item, with null for a key the preset removed from
 * the item's data.
 */
class CSPresetOverrides(private val preset: CSPreset<*, *>) {
    var isEnabled = false
    var isStoredWholeBy: (CSPresetItem) -> Boolean = { false }
    var parent: CSPreset<*, *>? = null
    private var loadingKeys = emptySet<String>()
    private var storedKeys = emptySet<String>()
    private var loadedData = emptyMap<String, Any?>()

    private val itemData: Map<String, Any?>
        get() = if (preset.listItem.isNotFound) emptyMap() else preset.listItem.value.store.data

    private val isLoadedOverItem: Boolean
        get() = isEnabled && parent?.listItem?.value?.let(isStoredWholeBy) != true

    private val parentItemStored: Map<String, Any?>
        get() = parent?.listItem?.value?.store?.getMap(preset.store.key).orEmpty()

    fun fullData(stored: Map<String, Any?>): Map<String, Any?> =
        if (isLoadedOverItem) itemData + stored else stored

    /**
     * Takes up the data a preset created after its parent's load found there. Data as the parent's
     * item stores it still has to load over the item. Anything else is the state of an earlier
     * run, whose keys neither item holds count as loaded, apart from [keysComparedToItem].
     */
    fun onCreatedWithData() {
        val stored = parentItemStored
        if (preset.store.data == stored) preset.reloadStored(stored)
        else {
            storedKeys = stored.keys
            loadedData = preset.store.data + fullData(stored)
        }
    }

    fun onLoadStored(stored: Map<String, Any?>) {
        loadingKeys = stored.keys
    }

    fun onLoaded() {
        if (!isEnabled) return
        storedKeys = loadingKeys
        loadingKeys = emptySet()
        loadedData = preset.store.data.toMap()
    }

    /**
     * Keys that are changes whenever they differ from the item. Loading itself writes defaults,
     * unmodified inner presets and properties followed only when stored, so those are changes only
     * when the parent stored them, or they changed since that load.
     */
    private val keysComparedToItem: List<String>
        get() {
            val itemStore = CSJsonObjectStore(itemData)
            return preset.properties.filter { it.isChangedFrom(itemStore) }.map { it.key } +
                    preset.presets.filter { it.isChangedFrom(itemStore) }.map { it.store.key }
        }

    private fun CSPresetKeyData.isChangedFrom(itemStore: CSStore): Boolean =
        if (this is CSPresetPropertyBase<*>) !isFollowingOnlyStored && isModifiedIn(itemStore)
        else isTrackedModifiedIn(itemStore)

    /** A changed link brings its data, as the data the item stores belongs to the item's link. */
    private fun CSPreset<*, *>.isChangedFrom(itemStore: CSStore): Boolean =
        listItem.isChangedFrom(itemStore) || isModifiedInParent(itemStore)

    val changes: Map<String, Any?>
        get() {
            val data = preset.store.data
            val itemData = itemData
            val comparedKeys = storedKeys + keysComparedToItem
            val changed = data.filter { (key, value) ->
                (key in comparedKeys || value != loadedData[key]) && value != itemData[key]
            }
            return changed + (itemData.keys - data.keys).associateWith { null }
        }
}
