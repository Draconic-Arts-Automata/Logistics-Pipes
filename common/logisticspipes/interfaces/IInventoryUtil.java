package logisticspipes.interfaces;

import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;

import logisticspipes.inventory.IExternalCrafter;
import logisticspipes.utils.item.ItemIdentifier;
import net.minecraft.world.item.ItemStack;

public interface IInventoryUtil {

	int itemCount(ItemIdentifier item);

	Map<ItemIdentifier, Integer> getItemsAndCount();

	@Deprecated
    ItemStack getSingleItem(ItemIdentifier item);

	ItemStack getMultipleItems(ItemIdentifier item, int count);

	/**
	 * Checks to see if the item is inside the inventory. Used by the PolymorphicItemSink
	 * This includes slots that are limited to one item type but don't contain any items.
	 *
	 * @param item The item to check
	 * @return true if the item is inside the inventory
	 */
	boolean containsUndamagedItem(ItemIdentifier item);

	/**
	 * Inventory space count which terminates when space for max items are
	 * found.
	 *
	 * @return spaces found. If this is less than max, then there are only
	 * spaces for that amount.
	 * @param stack
	 */
	int roomForItem(ItemStack stack);

	Set<ItemIdentifier> getItems();

	//AbstractContainerMenu adapter
	int getContainerSize();

	ItemStack getItem(int slot);

	ItemStack removeItem(int slot, int amount);

	/**
	 * The autocrafting system behind this inventory, or null when there is none to ask.
	 */
	default @Nullable IExternalCrafter getExternalCrafter() {
		return null;
	}

	/**
	 * The store this inventory is one view of, when other inventories can be views of the same one -
	 * every ME Interface of one AE2 network shows the same network - or null when it stands alone.
	 * Compared with {@code equals}; see {@link logisticspipes.inventory.SharedStorage}.
	 */
	default @Nullable Object getSharedStorageKey() {
		return null;
	}
}
