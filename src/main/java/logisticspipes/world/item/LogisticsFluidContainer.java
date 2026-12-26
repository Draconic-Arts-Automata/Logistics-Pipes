package logisticspipes.world.item;

import logisticspipes.proxy.LPRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.InteractionResult;
import logisticspipes.pipes.PipeFluidUtil;
import logisticspipes.interfaces.ITankUtil;
import java.util.List;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import logisticspipes.interfaces.IItemAdvancedExistance;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.FluidIdentifierStack;
import logisticspipes.utils.item.ItemIdentifierStack;

public class LogisticsFluidContainer extends LogisticsItem implements IItemAdvancedExistance {

    static int capacity = 8000;

    public LogisticsFluidContainer(Properties properties) {
        super(properties.stacksTo(1));
    }

    @Override
    public boolean canExistInNormalInventory(ItemStack stack) {
        return false;
    }

    /**
     * A filled one drops from a broken pipe. An empty one is of no use to anybody.
     */
    @Override
    public boolean canExistInWorld(ItemStack stack) {
        return FluidIdentifier.get(stack) != null;
    }

    /**
     * Empties the container into the tank it is used on, as far as there is room. It is used up when it
     * is empty.
     */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        ITankUtil tank = PipeFluidUtil.INSTANCE.getTankUtilForTE(level.getBlockEntity(context.getClickedPos()),
            context.getClickedFace());
        FluidIdentifierStack content = SimpleServiceLocator.logisticsFluidManager.getFluidFromContainer(
            ItemIdentifierStack.getFromStack(context.getItemInHand()), level.registryAccess());
        if (tank == null || content == null) {
            return super.useOn(context);
        }
        if (!level.isClientSide) {
            int filled = tank.fill(content, true);
            if (filled > 0) {
                content.lowerAmount(filled);
                if (content.getAmount() > 0) {
                    context.getItemInHand().applyComponents(SimpleServiceLocator.logisticsFluidManager
                        .getFluidContainer(content, level.registryAccess()).makeNormalStack().getComponentsPatch());
                } else {
                    context.getItemInHand().shrink(1);
                }
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /**
     * Named after the fluid it holds, or the container's own name when it holds none.
     */
    @Override
    public Component getName(ItemStack stack) {
        FluidIdentifier fluid = FluidIdentifier.get(stack);
        return fluid == null ? super.getName(stack) : fluid.makeFluidStack(1).getHoverName();
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents,
        TooltipFlag tooltipFlag) {
        super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
        if (Screen.hasShiftDown()) {
            FluidIdentifierStack fluidStack = SimpleServiceLocator.logisticsFluidManager.getFluidFromContainer(
                ItemIdentifierStack.getFromStack(stack), LPRegistries.access());
            if (fluidStack != null) {
                tooltipComponents.add(
                    Component.literal("Type:  " + fluidStack.makeFluidStack().getHoverName().getString()));
                tooltipComponents.add(Component.literal("Value: " + fluidStack.getAmount() + "mB"));
            }
        }
    }

    // fillItemCategory removed in 1.20.1 — creative tab content registered via BuildCreativeModeTabContentsEvent
}
