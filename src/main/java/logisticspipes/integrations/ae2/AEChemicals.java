package logisticspipes.integrations.ae2;

import javax.annotation.Nullable;

import net.neoforged.fml.ModList;

import appeng.api.stacks.AEKey;
import me.ramidzkh.mekae2.ae2.MekanismKey;

import logisticspipes.LPConstants;
import logisticspipes.integrations.mekanism.MekanismChemicals;
import logisticspipes.utils.FluidIdentifier;

/**
 * The chemicals of Mekanism in Applied Energistics 2, which Applied Mekanistics adds. Without that mod no
 * chemical has a key, and {@link Keys} is never loaded.
 */
final class AEChemicals {

    private static final boolean LOADED = ModList.get().isLoaded(LPConstants.APPLIED_MEKANISTICS_MOD_ID);

    private AEChemicals() {
    }

    @Nullable
    static AEKey toKey(FluidIdentifier chemical) {
        return LOADED ? Keys.toKey(chemical) : null;
    }

    @Nullable
    static FluidIdentifier toFluid(AEKey key) {
        return LOADED ? Keys.toFluid(key) : null;
    }

    private static final class Keys {

        /**
         * Null for a chemical that is not in the game any more.
         */
        @Nullable
        static AEKey toKey(FluidIdentifier chemical) {
            return MekanismKey.of(MekanismChemicals.toStack(chemical.makeFluidIdentifierStack(1)));
        }

        @Nullable
        static FluidIdentifier toFluid(AEKey key) {
            return key instanceof MekanismKey chemical
                ? FluidIdentifier.getChemical(chemical.getStack().getTypeRegistryName()) : null;
        }
    }
}
