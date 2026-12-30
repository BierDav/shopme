package at.quickme.shopme

import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionAppUnknownException
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.AppFunctionNotSupportedException
import androidx.appfunctions.AppFunctionSerializable
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint
import kotlin.coroutines.cancellation.CancellationException

/** A group header or grocery in display order. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class ShoppingRow(
    /** Opaque row ID for edits. Refresh IDs by reading the list after an app restart. */
    val id: String,
    /** Display text, including any quantity. */
    val name: String,
    /** True for a group heading. Items belong to the closest preceding group. */
    val isGroup: Boolean,
    /** Selected on this device. A group is checked only when selected as a whole. */
    val checked: Boolean,
)

/** Only the list is exposed. Device management and QR invitations stay in Shopme. */
@RequiresApi(36)
@AppFunctionServiceEntryPoint(serviceName = "ShopmeAppFunctionService", appFunctionXmlFileName = "shopme_app_functions")
abstract class ShopmeAppFunctions : AppFunctionService() {
    /** Read the current shopping list, including group headings and checked items, in order. */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getShoppingList(): List<ShoppingRow> = access {
        entries.map { ShoppingRow(it.id.toString(), it.text.text.toString(), it is Group, it.checked) }
    }

    /**
     * Append a new group, optionally with groceries. Use this to start an empty shopping list.
     * @param name Name of the new group, such as a shop or aisle.
     * @param items One string per grocery, including its quantity if given.
     * @return The new group ID.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun createGroup(name: String, items: List<String> = emptyList()): String =
        access { ListEdits(this).createGroup(name, items).id.toString() }

    /**
     * Append groceries to an existing group, preserving the given order.
     * @param groupId Destination group ID.
     * @param items One string per grocery, including its quantity if given.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun addItems(groupId: String, items: List<String>) = access { ListEdits(this).addItems(groupId, items) }

    /**
     * Change an item's text or quantity, or rename a group.
     * @param id Item or group ID.
     * @param name Complete replacement text, including any quantity to keep.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun renameEntry(id: String, name: String) = access { ListEdits(this).rename(id, name) }

    /**
     * Check or uncheck groceries on this device without deleting them. Checks last until the app process restarts.
     * @param ids Item or group IDs. A group includes all its items.
     * @param checked True to check off, false to uncheck.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun setChecked(ids: List<String>, checked: Boolean) = access { ListEdits(this).setChecked(ids, checked) }

    /**
     * Reorder groceries or move them between groups.
     * @param ids Item IDs in the desired order. Pass all items in a group to sort it.
     * @param groupId Destination group ID.
     * @param beforeItemId Place before this stationary item in the destination. Omit to append.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun moveItems(ids: List<String>, groupId: String, beforeItemId: String? = null) =
        access { ListEdits(this).moveItems(ids, groupId, beforeItemId) }

    /**
     * Move a group together with its groceries.
     * @param id Group ID to move.
     * @param beforeGroupId Place before this group. Omit to move to the end.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun moveGroup(id: String, beforeGroupId: String? = null) =
        access { ListEdits(this).moveGroup(id, beforeGroupId) }

    /**
     * Permanently remove specific entries across synced devices. Confirm group or list removal first.
     * @param ids All IDs to delete. Include each child item ID when deleting a group.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun deleteEntries(ids: List<String>) = access { ListEdits(this).delete(ids) }

    private suspend fun <T> access(block: ShoppingListState.() -> T): T = try {
        AppSession.withShoppingList(shopmeDirectory, block)
    } catch (error: CancellationException) {
        throw error
    } catch (error: IllegalArgumentException) {
        throw AppFunctionInvalidArgumentException(error.message)
    } catch (_: IllegalStateException) {
        throw AppFunctionNotSupportedException("Open Shopme and finish setting up or moving entries first.")
    } catch (_: Exception) {
        throw AppFunctionAppUnknownException("Could not access the shopping list. Check Shopme before retrying.")
    }
}
