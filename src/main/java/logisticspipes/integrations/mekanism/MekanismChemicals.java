package logisticspipes.integrations.mekanism;

import java.util.Collection;
import java.util.stream.IntStream;
import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.ItemCapability;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

import mekanism.api.MekanismAPI;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import mekanism.api.radiation.IRadiationManager;

import logisticspipes.interfaces.IChemicalSupport;
import logisticspipes.interfaces.ITankUtil;
import logisticspipes.transport.PipeFluidTransportLogistics;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.world.level.block.entity.LPBlockEntityTypes;

/**
 * Mekanism's chemicals for the fluid pipes, through its public API.
 */
public class MekanismChemicals implements IChemicalSupport {

    // The API has the type of these capabilities but not the capabilities themselves. One created with
    // the same name and type is the very same capability.
    private static final ResourceLocation HANDLER =
        ResourceLocation.fromNamespaceAndPath(MekanismAPI.MEKANISM_MODID, "chemical_handler");
    private static final BlockCapability<IChemicalHandler, Direction> BLOCK =
        BlockCapability.createSided(HANDLER, IChemicalHandler.class);
    private static final ItemCapability<IChemicalHandler, Void> ITEM =
        ItemCapability.createVoid(HANDLER, IChemicalHandler.class);

    public static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(BLOCK, LPBlockEntityTypes.PIPE.get(), (tile, side) ->
            side != null && tile.pipe != null && tile.pipe.transport instanceof PipeFluidTransportLogistics transport
                ? new PipeChemicalHandler(transport, side) : null);
    }

    /**
     * An empty stack for a chemical that is not in the game any more.
     */
    public static ChemicalStack toStack(FluidIdentifierStack stack) {
        Chemical chemical = MekanismChemicals.find(stack.getFluid().chemical);
        return chemical == null || stack.getAmount() <= 0 ? ChemicalStack.EMPTY
            : new ChemicalStack(chemical, stack.getAmount());
    }

    @Nullable
    static FluidIdentifierStack fromStack(ChemicalStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        return FluidIdentifier.getChemical(stack.getTypeRegistryName())
            .makeFluidIdentifierStack((int) Math.min(Integer.MAX_VALUE, stack.getAmount()));
    }

    @Nullable
    private static Chemical find(@Nullable ResourceLocation id) {
        return MekanismAPI.CHEMICAL_REGISTRY.getOptional(id).orElse(null);
    }

    @Nullable
    @Override
    public ITankUtil getTankUtil(Level level, BlockPos pos, @Nullable Direction side) {
        IChemicalHandler handler = level.getCapability(BLOCK, pos, side);
        return handler == null || handler.getChemicalTanks() == 0 ? null : new ChemicalTankUtil(handler);
    }

    @Nullable
    @Override
    public ResourceLocation getChemicalInItem(ItemStack stack) {
        IChemicalHandler handler = stack.getCapability(ITEM);
        return handler == null ? null : IntStream.range(0, handler.getChemicalTanks())
            .mapToObj(handler::getChemicalInTank)
            .filter(content -> !content.isEmpty())
            .map(ChemicalStack::getTypeRegistryName)
            .findFirst().orElse(null);
    }

    @Nullable
    @Override
    public ResourceLocation getChemicalOf(Object ingredient) {
        return ingredient instanceof ChemicalStack stack && !stack.isEmpty() ? stack.getTypeRegistryName() : null;
    }

    @Override
    public Collection<ResourceLocation> getAllChemicals() {
        return MekanismAPI.CHEMICAL_REGISTRY.keySet().stream()
            .filter(id -> !id.equals(MekanismAPI.EMPTY_CHEMICAL_NAME))
            .toList();
    }

    @Override
    public Component getName(ResourceLocation chemical) {
        Chemical found = MekanismChemicals.find(chemical);
        return found == null ? IChemicalSupport.super.getName(chemical) : found.getTextComponent();
    }

    @Override
    public int getColor(ResourceLocation chemical) {
        Chemical found = MekanismChemicals.find(chemical);
        return found == null ? IChemicalSupport.super.getColor(chemical)
            : 0xFF000000 | found.getColorRepresentation();
    }

    @Override
    public boolean isRadioactive(ResourceLocation chemical) {
        Chemical found = MekanismChemicals.find(chemical);
        return found != null && found.isRadioactive();
    }

    @Override
    public void releaseRadiation(Level level, BlockPos pos, FluidIdentifierStack chemical) {
        IRadiationManager.INSTANCE.dumpRadiation(level, pos, MekanismChemicals.toStack(chemical));
    }
}
