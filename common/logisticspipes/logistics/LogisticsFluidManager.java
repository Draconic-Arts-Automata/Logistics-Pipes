package logisticspipes.logistics;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import javax.annotation.Nullable;

import logisticspipes.interfaces.routing.ICraftFluids;
import logisticspipes.interfaces.routing.IFilter;
import logisticspipes.particle.Particles;
import logisticspipes.request.resources.FluidResource;
import logisticspipes.world.item.LPItems;
import logisticspipes.interfaces.routing.IFluidSink;
import logisticspipes.interfaces.routing.IProvideFluids;
import logisticspipes.world.item.LogisticsFluidContainer;
import logisticspipes.pipes.basic.CoreRoutedPipe;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.routing.ExitRoute;
import logisticspipes.routing.IRouter;
import logisticspipes.routing.PipeRoutingConnectionType;
import logisticspipes.routing.ServerRouter;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.utils.FluidSinkReply;
import logisticspipes.utils.item.ItemIdentifierStack;
import logisticspipes.utils.tuples.Pair;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.fluids.FluidStack;

public class LogisticsFluidManager implements ILogisticsFluidManager {

	private static final String CHEMICAL_KEY = "chemicalStack";

	@Override
	public @Nullable Pair<Integer, FluidSinkReply> getBestReply(FluidIdentifierStack stack, IRouter sourceRouter, List<Integer> jamList) {
		Optional<Pair<Integer, FluidSinkReply>> bestReply = sourceRouter.getIRoutersByCost().stream()
				.filter(it -> it.containsFlag(PipeRoutingConnectionType.canRouteTo) &&
						it.destination.getId() != sourceRouter.getId() &&
						!jamList.contains(it.destination.getSimpleID()) &&
						it.destination.getPipe() instanceof IFluidSink &&
						it.destination.getPipe().isEnabled() &&
						!it.destination.getPipe().isOnSameContainer(sourceRouter.getPipe()))
				.sorted()
				.map(it -> new Pair<>(it.destination.getSimpleID(),
						((IFluidSink) it.destination.getPipe()).sinkAmount(stack)))
				.filter(pair -> pair.getValue2() != null && pair.getValue2().sinkAmount != 0L)
				.reduce((left, right) ->
						left.getValue2().fixedPriority.compareTo(right.getValue2().fixedPriority) < 0 ? right : left);
		bestReply.ifPresent(pair -> {
			ServerRouter serverRouter = SimpleServiceLocator.routerManager.getServerRouter(pair.getValue1());
			if (serverRouter == null) return;
			CoreRoutedPipe pipe = serverRouter.getPipe();
			if (pipe != null) pipe.spawnParticle(Particles.BLUE_SPARKLE, 10);
		});
		return bestReply.orElse(null);
	}

	@Override
	public ItemIdentifierStack getFluidContainer(FluidIdentifierStack stack, HolderLookup.Provider provider) {
		ItemStack item = new ItemStack(LPItems.FLUID_CONTAINER.get(), 1);
		ResourceLocation chemical = stack.getFluid().chemical;
		if (chemical != null) {
			if (stack.getAmount() > 0) {
				CompoundTag content = new CompoundTag();
				content.putString("id", chemical.toString());
				content.putInt("amount", stack.getAmount());
				CompoundTag nbt = new CompoundTag();
				nbt.put(CHEMICAL_KEY, content);
				item.set(DataComponents.CUSTOM_DATA, CustomData.of(nbt));
			}
			return ItemIdentifierStack.getFromStack(item);
		}
        FluidStack fluidStack = stack.makeFluidStack();
        if (!fluidStack.isEmpty()) {
            CompoundTag nbt = new CompoundTag();
            nbt.put("fluidStack", fluidStack.save(provider, new CompoundTag()));
            item.set(
                DataComponents.CUSTOM_DATA,
                CustomData.of(nbt)
            );
        }
		return ItemIdentifierStack.getFromStack(item);
	}

	@Override
    @Nullable
	public FluidIdentifierStack getFluidFromContainer(ItemIdentifierStack stack, HolderLookup.Provider provider) {
		ItemStack itemStack = stack.makeNormalStack();
		if (itemStack.getItem() instanceof LogisticsFluidContainer) {
			CompoundTag tag = itemStack
					.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
					.copyTag();
			if (!tag.isEmpty() && tag.contains("fluidStack")) {
				return FluidIdentifierStack.getFromStack(
						FluidStack.parse(provider, Objects.requireNonNull(tag.get("fluidStack"))).orElse(FluidStack.EMPTY)
				);
			}
			CompoundTag content = tag.getCompound(CHEMICAL_KEY);
			ResourceLocation chemical = ResourceLocation.tryParse(content.getString("id"));
			if (chemical != null && content.getInt("amount") > 0) {
				return FluidIdentifier.getChemical(chemical).makeFluidIdentifierStack(content.getInt("amount"));
			}
		}
		return null;
	}

	@Override
	public TreeSet<FluidIdentifierStack> getAvailableFluid(List<ExitRoute> validDestinations) {
		Map<FluidIdentifier, Integer> allAvailableItems = new HashMap<>();
		for (ExitRoute r : validDestinations) {
			if (r == null) {
				continue;
			}
			if (!r.containsFlag(PipeRoutingConnectionType.canRequestFrom)) {
				continue;
			}
			if (!(r.destination.getPipe() instanceof IProvideFluids)) {
				continue;
			}

			IProvideFluids provider = (IProvideFluids) r.destination.getPipe();
			Map<FluidIdentifier, Integer> allItems = provider.getAvailableFluids();

			for (Entry<FluidIdentifier, Integer> liquid : allItems.entrySet()) {
				Integer amount = allAvailableItems.get(liquid.getKey());
				if (amount == null) {
					allAvailableItems.put(liquid.getKey(), liquid.getValue());
				} else {
					long addition = ((long) amount) + liquid.getValue();
					if (addition > Integer.MAX_VALUE) {
						addition = Integer.MAX_VALUE;
					}
					allAvailableItems.put(liquid.getKey(), (int) addition);
				}
			}
		}
		return allAvailableItems.entrySet().stream()
				.map(item -> new FluidIdentifierStack(item.getKey(), item.getValue()))
				.collect(Collectors.toCollection(TreeSet::new));
	}

	@Override
	public Set<FluidIdentifier> getCraftableFluids(List<ExitRoute> validDestinations) {
		Set<FluidIdentifier> craftable = new HashSet<>();
		for (ExitRoute r : validDestinations) {
			if (r == null || !r.containsFlag(PipeRoutingConnectionType.canRequestFrom)
					|| !(r.destination.getPipe() instanceof ICraftFluids crafter)
					|| r.filters.stream().anyMatch(IFilter::blockCrafting)) {
				continue;
			}
			for (FluidIdentifier fluid : crafter.getCraftedFluids()) {
				if (r.filters.stream().noneMatch(filter ->
						filter.isBlocked() == filter.isFilteredItem(new FluidResource(fluid, 1, null)))) {
					craftable.add(fluid);
				}
			}
		}
		return craftable;
	}
}
