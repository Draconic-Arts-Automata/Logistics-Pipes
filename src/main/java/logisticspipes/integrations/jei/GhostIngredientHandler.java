package logisticspipes.integrations.jei;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.neoforge.NeoForgeTypes;

import logisticspipes.network.PacketHandler;
import logisticspipes.network.packets.SetGhostItemPacket;
import logisticspipes.proxy.MainProxy;
import logisticspipes.proxy.SimpleServiceLocator;
import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.gui.FluidSlot;
import network.rs485.logisticspipes.gui.widget.GhostSlot;
import network.rs485.logisticspipes.gui.widget.Unmodifiable;

/**
 * Enables dragging items from the JEI ingredient panel into LP ghost/filter slots.
 */
public class GhostIngredientHandler implements IGhostIngredientHandler<AbstractContainerScreen<?>> {

    @Override
    public <I> List<Target<I>> getTargetsTyped(AbstractContainerScreen<?> gui, ITypedIngredient<I> typedIngredient,
        boolean doStart) {

        List<Target<I>> targets = new ArrayList<>();
        typedIngredient.getItemStack().ifPresent(stack -> {
            targets.addAll(getItemTargets(gui, stack));
            if (FluidIdentifier.get(stack) != null) {
                targets.addAll(getFluidTargets(gui, FluidIdentifier.get(stack)));
            }
        });
        typedIngredient.getIngredient(NeoForgeTypes.FLUID_STACK).ifPresent(fluidStack -> {
            targets.addAll(getFluidTargets(gui, FluidIdentifier.get(fluidStack)));
        });
        ResourceLocation chemical = SimpleServiceLocator.chemicals.getChemicalOf(typedIngredient.getIngredient());
        if (chemical != null) {
            targets.addAll(getFluidTargets(gui, FluidIdentifier.getChemical(chemical)));
        }

        return targets;
    }

    @Override
    public void onComplete() {
        // nothing to clean up
    }

    private <I> List<Target<I>> getItemTargets(AbstractContainerScreen<?> gui, ItemStack ingredient) {
        List<Target<I>> targets = new ArrayList<>();
        for (Slot slot : gui.getMenu().slots) {
            if (!(slot instanceof GhostSlot ghostSlot)) {
                continue;
            }

            if (slot instanceof Unmodifiable) {
                continue;
            }

            targets.add(new Target<>() {

                @Override
                public Rect2i getArea() {
                    return new Rect2i(
                        gui.getGuiLeft() + ghostSlot.x,
                        gui.getGuiTop() + ghostSlot.y,
                        17,
                        17
                    );
                }

                @Override
                public void accept(I ignored) {
                    ItemStack copy = ingredient.copyWithCount(1);
                    ghostSlot.set(copy);
                    MainProxy.sendPacketToServer(
                        PacketHandler.getPacket(SetGhostItemPacket.class)
                            .putInt(slot.index)
                            .setStack(copy)
                    );
                }
            });
        }
        return targets;
    }

    private <I> List<Target<I>> getFluidTargets(AbstractContainerScreen<?> gui,
        @Nullable FluidIdentifier ident) {

        List<Target<I>> targets = new ArrayList<>();

        for (Slot slot : gui.getMenu().slots) {
            if (!(slot instanceof FluidSlot fluidSlot)) {
                continue;
            }

            targets.add(new Target<>() {

                @Override
                public Rect2i getArea() {
                    return new Rect2i(
                        gui.getGuiLeft() + fluidSlot.x,
                        gui.getGuiTop() + fluidSlot.y,
                        17,
                        17
                    );
                }

                @Override
                public void accept(I ignored) {
                    if (ident == null) {
                        return;
                    }

                    ItemStack stack = ident
                        .getItemIdentifier()
                        .makeNormalStack(1);

                    fluidSlot.set(stack);

                    MainProxy.sendPacketToServer(
                        PacketHandler.getPacket(SetGhostItemPacket.class)
                            .putInt(fluidSlot.index)
                            .setStack(stack)
                    );
                }
            });
        }

        return targets;
    }
}
