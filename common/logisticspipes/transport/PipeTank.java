package logisticspipes.transport;

import javax.annotation.Nullable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.FluidIdentifierStack;

/**
 * A tank inside a fluid pipe. Each place in a pipe has one for a fluid and one for a chemical, so that
 * a fluid nobody wants does not hold up a chemical, or the other way round.
 */
public abstract class PipeTank {

	/**
	 * What is inside, as a copy, or null when it is empty.
	 */
	@Nullable
	public abstract FluidIdentifierStack getContent();

	public abstract int getCapacity();

	/**
	 * @return how much of {@code stack} goes in; {@code stack} is left as it is
	 */
	public abstract int fill(FluidIdentifierStack stack, boolean doFill);

	/**
	 * @return what came out, or null for nothing
	 */
	@Nullable
	public abstract FluidIdentifierStack drain(int amount, boolean doDrain);

	/**
	 * Whether this is the tank for {@code fluid} and not the one beside it.
	 */
	public abstract boolean isFor(FluidIdentifier fluid);

	public boolean isEmpty() {
		return getContent() == null;
	}

	public int getAmount(FluidIdentifier fluid) {
		FluidIdentifierStack content = getContent();
		return content != null && content.getFluid().equals(fluid) ? content.getAmount() : 0;
	}

	public int getFreeSpace(FluidIdentifier fluid) {
		if (!isFor(fluid)) {
			return 0;
		}
		FluidIdentifierStack content = getContent();
		if (content == null) {
			return getCapacity();
		}
		return content.getFluid().equals(fluid) ? getCapacity() - content.getAmount() : 0;
	}

	/**
	 * Takes everything out.
	 */
	@Nullable
	public FluidIdentifierStack empty() {
		return drain(Integer.MAX_VALUE, true);
	}

	static final class OfFluid extends PipeTank {

		private final FluidTank tank;

		OfFluid(FluidTank tank) {
			this.tank = tank;
		}

		@Nullable
		@Override
		public FluidIdentifierStack getContent() {
			return FluidIdentifierStack.getFromStack(tank.getFluid());
		}

		@Override
		public int getCapacity() {
			return tank.getCapacity();
		}

		@Override
		public int fill(FluidIdentifierStack stack, boolean doFill) {
			return isFor(stack.getFluid())
					? tank.fill(stack.makeFluidStack(), doFill ? FluidAction.EXECUTE : FluidAction.SIMULATE) : 0;
		}

		@Nullable
		@Override
		public FluidIdentifierStack drain(int amount, boolean doDrain) {
			return FluidIdentifierStack.getFromStack(
					tank.drain(amount, doDrain ? FluidAction.EXECUTE : FluidAction.SIMULATE));
		}

		@Override
		public boolean isFor(FluidIdentifier fluid) {
			return !fluid.isChemical();
		}
	}

	static final class OfChemical extends PipeTank {

		private final int capacity;
		@Nullable
		private FluidIdentifierStack content;

		OfChemical(int capacity) {
			this.capacity = capacity;
		}

		@Nullable
		@Override
		public FluidIdentifierStack getContent() {
			return content == null ? null : content.getFluid().makeFluidIdentifierStack(content.getAmount());
		}

		@Override
		public int getCapacity() {
			return capacity;
		}

		@Override
		public int fill(FluidIdentifierStack stack, boolean doFill) {
			int filled = Math.max(0, Math.min(stack.getAmount(), getFreeSpace(stack.getFluid())));
			if (doFill && filled > 0) {
				if (content == null) {
					content = stack.getFluid().makeFluidIdentifierStack(filled);
				} else {
					content.raiseAmount(filled);
				}
			}
			return filled;
		}

		@Nullable
		@Override
		public FluidIdentifierStack drain(int amount, boolean doDrain) {
			if (content == null || amount <= 0) {
				return null;
			}
			FluidIdentifierStack drained = content.getFluid().makeFluidIdentifierStack(Math.min(amount, content.getAmount()));
			if (doDrain) {
				content.lowerAmount(drained.getAmount());
				if (content.getAmount() <= 0) {
					content = null;
				}
			}
			return drained;
		}

		@Override
		public boolean isFor(FluidIdentifier fluid) {
			return fluid.isChemical();
		}

		void readFromNBT(CompoundTag nbt) {
			ResourceLocation id = ResourceLocation.tryParse(nbt.getString("id"));
			int amount = nbt.getInt("amount");
			content = id == null || amount <= 0 ? null
					: FluidIdentifier.getChemical(id).makeFluidIdentifierStack(amount);
		}

		void writeToNBT(CompoundTag nbt, String key) {
			if (content != null) {
				CompoundTag tag = new CompoundTag();
				tag.putString("id", content.getFluid().getFluidID());
				tag.putInt("amount", content.getAmount());
				nbt.put(key, tag);
			}
		}
	}
}
