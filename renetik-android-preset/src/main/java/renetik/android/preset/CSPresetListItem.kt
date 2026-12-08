package renetik.android.preset

import renetik.android.core.kotlin.toId
import renetik.android.core.lang.value.equalNot
import renetik.android.core.lang.value.isFalse
import renetik.android.event.change.CSHasChangeValue
import renetik.android.event.change.invoke
import renetik.android.event.change.stateDelegate
import renetik.android.event.lifecycle.CSModel
import renetik.android.event.lifecycle.parent
import renetik.android.event.paused
import renetik.android.event.registration.plus
import renetik.android.preset.property.CSPresetKeyData
import renetik.android.store.CSStore
import renetik.android.store.isNotEmpty
import renetik.android.store.property
import renetik.android.store.property.saveTo

/** The item a preset has selected. [CSPreset.load] and [CSPreset.loadImmediate] select another. */
class CSPresetListItem<
        PresetItem : CSPresetItem,
        PresetList : CSPresetItemList<PresetItem>,
        >(
    override val preset: CSPreset<PresetItem, PresetList>,
    private val notFoundPresetItem: (CSStore) -> PresetItem,
    private val defaultItemId: String? = null,
) : CSModel(preset), CSHasChangeValue<PresetItem>, CSPresetKeyData {
    private val parentStore: CSStore = preset.parentStore
    override val key = "${preset.id} current"
    private val notFoundItem by lazy { notFoundPresetItem(preset.store) }

    private val property = parentStore.property(
        key, preset::list, getDefault = {
            if (parentStore.has(key) && preset.store.isNotEmpty)
                notFoundItem
            else getDefaultItem()
        }
    )

    init {
        property.parent(this)
        this + property.store.eventLoaded {
            if (preset.isFollowStore.isFalse && property equalNot notFoundItem)
                it.eventChanged.paused { property.saveTo(it) }
            else property.update()
        }
        this + preset.list.eventRemove.listen(::onItemRemoved)
    }

    override val value: PresetItem get() = property.value
    override fun onChange(function: (PresetItem) -> Unit) = property.onChange(function)
    fun fireChange() = property.fireChange()

    /** Whether the stored id has no item in the list, so the preset holds only its own data. */
    val isNotFound: Boolean get() = value == notFoundItem

    /** Whether the preset links the item it starts with when its store holds no link. */
    val isDefaultItem: Boolean get() = value.id == getDefaultItem().id

    /** The id this preset links, which stays as loaded or linked while its item is not found. */
    val linkedId: String
        get() = if (isNotFound) parentStore.getString(key) ?: value.toId() else value.toId()

    override fun saveTo(store: CSStore) = store.set(key, linkedId)
    override fun clearKeyData() = property.clear()
    override fun clear() = property.clear()
    override fun onStoreLoaded() = Unit

    /** Takes the list's current instance of the selected item, which may hold newer saved data. */
    fun refreshItem() = property.refreshItem()

    internal fun load(item: PresetItem) {
        val isPresetReload = value != item
        linkWithoutLoad(item)
        if (isPresetReload) preset.reload(item)
    }

    internal fun load(id: String) {
        load(preset.list.find { it.id == id } ?: notFoundItem)
        if (isNotFound) parentStore.set(key, id)
    }

    /** Selects [item] without loading it into the preset. */
    internal fun linkWithoutLoad(item: PresetItem) = property.value(item)

    /** A removed selected item leaves the preset not found, with its data and linked id. */
    private fun onItemRemoved(item: PresetItem) {
        if (value == item) property.update()
    }

    val currentId: CSHasChangeValue<String> = stateDelegate(this, fromValue = { it.id })

    override fun isTrackedModifiedIn(store: CSStore) =
        if (store.has(key)) linkedId != store.getString(key)
        else currentId.value != getDefaultItem().id

    private fun getDefaultItem(): PresetItem =
        preset.list.items.find { it.id == defaultItemId }
            ?: preset.list.items[0]

    override fun toString() = "key:$key this:${super.toString()}"
}