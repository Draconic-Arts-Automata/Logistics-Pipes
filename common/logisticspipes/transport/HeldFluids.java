package logisticspipes.transport;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.utils.item.ItemIdentifierStack;
import network.rs485.logisticspipes.util.items.ItemStackLoader;

/**
 * Fluids a pipe keeps because they have nowhere to go: their target is full or gone, and no other pipe
 * wants them. One entry for each fluid, however often more of it is added, so this stays small.
 */
public class HeldFluids {

	private final Map<FluidIdentifier, Integer> fluids = new LinkedHashMap<>();

	public boolean isEmpty() {
		return fluids.isEmpty();
	}

	public int amount(FluidIdentifier fluid) {
		return fluids.getOrDefault(fluid, 0);
	}

	public void add(FluidIdentifierStack stack) {
		if (stack.getAmount() > 0) {
			fluids.merge(stack.getFluid(), stack.getAmount(),
					(held, more) -> (int) Math.min(Integer.MAX_VALUE, (long) held + more));
		}
	}

	public void remove(FluidIdentifier fluid, int amount) {
		int left = amount(fluid) - amount;
		if (left > 0) {
			fluids.put(fluid, left);
		} else {
			fluids.remove(fluid);
		}
	}

	/**
	 * What is held at the moment, as a copy.
	 */
	public List<FluidIdentifierStack> contents() {
		List<FluidIdentifierStack> contents = new ArrayList<>(fluids.size());
		fluids.forEach((fluid, amount) -> contents.add(fluid.makeFluidIdentifierStack(amount)));
		return contents;
	}

	public void clear() {
		fluids.clear();
	}

	void writeToNBT(CompoundTag nbt, String key, HolderLookup.Provider provider) {
		if (fluids.isEmpty()) {
			return;
		}
		ListTag list = new ListTag();
		for (FluidIdentifierStack stack : contents()) {
			list.add(ItemStackLoader.save(SimpleServiceLocator.logisticsFluidManager.getFluidContainer(stack, provider)
					.makeNormalStack(), provider, new CompoundTag()));
		}
		nbt.put(key, list);
	}

	void readFromNBT(CompoundTag nbt, String key, HolderLookup.Provider provider) {
		fluids.clear();
		ListTag list = nbt.getList(key, Tag.TAG_COMPOUND);
		for (int i = 0; i < list.size(); i++) {
			FluidIdentifierStack stack = SimpleServiceLocator.logisticsFluidManager.getFluidFromContainer(
					ItemIdentifierStack.getFromStack(ItemStackLoader.loadAndFixItemStackFromNBT(list.getCompound(i), provider)),
					provider);
			if (stack != null) {
				add(stack);
			}
		}
	}
}
