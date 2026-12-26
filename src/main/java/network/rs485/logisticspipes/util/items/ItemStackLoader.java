package network.rs485.logisticspipes.util.items;

import net.minecraft.world.item.Item;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;

public class ItemStackLoader {

	private static final String COUNT = "count";

	/**
	 * Reads a stack back, of whatever size. An item that no longer exists gives an empty one.
	 */
	public static ItemStack loadAndFixItemStackFromNBT(CompoundTag nbt, HolderLookup.Provider provider) {
		int count = nbt.getInt(COUNT);
		if (count <= Item.ABSOLUTE_MAX_STACK_SIZE) {
			return ItemStack.parse(provider, nbt).orElse(ItemStack.EMPTY);
		}
		CompoundTag single = nbt.copy();
		single.putInt(COUNT, 1);
		ItemStack stack = ItemStack.parse(provider, single).orElse(ItemStack.EMPTY);
		if (!stack.isEmpty()) {
			stack.setCount(count);
		}
		return stack;
	}

	/**
	 * Writes a stack into {@code nbt}. Unlike {@link ItemStack#save} this takes an empty stack, for which
	 * nothing is written, and one larger than Minecraft lets an inventory hold.
	 */
	public static CompoundTag save(ItemStack stack, HolderLookup.Provider provider, CompoundTag nbt) {
		if (stack.isEmpty()) {
			return nbt;
		}
		CompoundTag saved = (CompoundTag) stack.copyWithCount(1).save(provider, nbt);
		saved.putInt(COUNT, stack.getCount());
		return saved;
	}
}
