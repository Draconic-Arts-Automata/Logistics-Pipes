package logisticspipes.world.item;

import java.util.List;

import net.minecraft.client.Minecraft;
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

    @Override
    public boolean canExistInWorld(ItemStack stack) {
        return false;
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
                ItemIdentifierStack.getFromStack(stack), Minecraft.getInstance().level.registryAccess());
            if (fluidStack != null) {
                tooltipComponents.add(
                    Component.literal("Type:  " + fluidStack.makeFluidStack().getHoverName().getString()));
                tooltipComponents.add(Component.literal("Value: " + fluidStack.getAmount() + "mB"));
            }
        }
    }

    // fillItemCategory removed in 1.20.1 — creative tab content registered via BuildCreativeModeTabContentsEvent
}
