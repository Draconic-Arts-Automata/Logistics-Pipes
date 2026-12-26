package logisticspipes.integrations.ae2;

import javax.annotation.Nullable;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;

import logisticspipes.utils.FluidIdentifier;
import logisticspipes.utils.item.ItemIdentifier;

/**
 * The names of things in Logistics Pipes and in Applied Energistics 2. Where Logistics Pipes names an item, a
 * fluid container stands for the fluid or chemical in it.
 */
final class AEKeys {

    private AEKeys() {
    }

    /**
     * Null for a chemical that AE2 does not know, because Applied Mekanistics is not there.
     */
    @Nullable
    static AEKey of(FluidIdentifier fluid) {
        return fluid.isChemical() ? AEChemicals.toKey(fluid) : AEFluidKey.of(fluid.makeFluidStack(1));
    }

    @Nullable
    static AEKey of(ItemIdentifier item) {
        FluidIdentifier fluid = item.isFluidContainer() ? FluidIdentifier.get(item) : null;
        return fluid != null ? of(fluid) : AEItemKey.of(item.makeNormalStack(1));
    }

    /**
     * The fluid or chemical, or null when {@code key} is neither.
     */
    @Nullable
    static FluidIdentifier fluidOf(AEKey key) {
        return key instanceof AEFluidKey fluid ? FluidIdentifier.get(fluid.toStack(1)) : AEChemicals.toFluid(key);
    }

    /**
     * Null for a kind of thing that only AE2 or another mod knows.
     */
    @Nullable
    static ItemIdentifier itemOf(AEKey key) {
        if (key instanceof AEItemKey item) {
            return ItemIdentifier.get(item.getReadOnlyStack());
        }
        FluidIdentifier fluid = fluidOf(key);
        return fluid == null ? null : fluid.getItemIdentifier();
    }

    /**
     * What AE2 may craft or have crafted under this name. Radioactive chemicals are left out: a crafting CPU
     * would hold them without any shielding.
     */
    @Nullable
    static AEKey craftable(ItemIdentifier item) {
        AEKey key = of(item);
        return key == null || isRadioactive(key) ? null : key;
    }

    static boolean isRadioactive(AEKey key) {
        FluidIdentifier fluid = fluidOf(key);
        return fluid != null && fluid.isRadioactive();
    }
}
