package logisticspipes.data.gametest;

import java.util.EnumSet;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import logisticspipes.LPConstants;

/**
 * Blocks that only exist on the game test server, for what vanilla has no block for. They are
 * registered only when {@code logisticspipes.gametest} is set, which the {@code gameTestServer} run
 * does, so they never reach a player's world. The same blocks as the 26.1 line's.
 */
public final class LPTestBlocks {

    private static final String PROPERTY = "logisticspipes.gametest";

    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(LPConstants.ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
        DeferredRegister.create(BuiltInRegistries.BLOCK_ENTITY_TYPE, LPConstants.ID);

    /**
     * A fluid tank, which the fluid pipes need: vanilla's cauldron has no block entity to connect to.
     */
    public static final DeferredBlock<TankBlock> TANK = BLOCKS.registerBlock("test_tank", TankBlock::new);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TankBlockEntity>> TANK_ENTITY =
        BLOCK_ENTITY_TYPES.register("test_tank",
            () -> BlockEntityType.Builder.of(TankBlockEntity::new, TANK.get()).build(null));

    /**
     * An energy store that takes FE and gives none back.
     */
    public static final DeferredBlock<BatteryBlock> BATTERY =
        BLOCKS.registerBlock("test_battery", properties -> new BatteryBlock(properties, false));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BatteryBlockEntity>> BATTERY_ENTITY =
        BLOCK_ENTITY_TYPES.register("test_battery",
            () -> BlockEntityType.Builder.of((pos, state) -> new BatteryBlockEntity(pos, state, false),
                BATTERY.get()).build(null));

    /**
     * A battery with an item slot too, like a machine that processes items: the RF power supplier
     * upgrade only powers what its pipe connects to, and a pipe connects to inventories.
     */
    public static final DeferredBlock<BatteryBlock> MACHINE =
        BLOCKS.registerBlock("test_machine", properties -> new BatteryBlock(properties, true));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BatteryBlockEntity>> MACHINE_ENTITY =
        BLOCK_ENTITY_TYPES.register("test_machine",
            () -> BlockEntityType.Builder.of((pos, state) -> new BatteryBlockEntity(pos, state, true),
                MACHINE.get()).build(null));

    private LPTestBlocks() {
    }

    /**
     * Registers the blocks on the game test server, and does nothing anywhere else.
     */
    public static void register(IEventBus modEventBus) {
        if (!Boolean.getBoolean(PROPERTY)) {
            return;
        }
        BLOCKS.register(modEventBus);
        BLOCK_ENTITY_TYPES.register(modEventBus);
        modEventBus.addListener((RegisterCapabilitiesEvent event) -> {
            event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, TANK_ENTITY.get(),
                (tank, side) -> side == null || tank.openSides.contains(side) ? tank.tank : null);
            event.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, BATTERY_ENTITY.get(),
                (battery, side) -> battery.energy);
            event.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, MACHINE_ENTITY.get(),
                (machine, side) -> machine.energy);
            event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, MACHINE_ENTITY.get(),
                (machine, side) -> machine.items);
        });
    }

    public static class TankBlock extends Block implements EntityBlock {

        public TankBlock(Properties properties) {
            super(properties);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new TankBlockEntity(pos, state);
        }
    }

    public static class TankBlockEntity extends BlockEntity {

        public static final int CAPACITY = 16_000;

        public final FluidTank tank = new FluidTank(CAPACITY);
        /**
         * The sides of the tank that give access to it, all of them unless a test closes some.
         */
        public final Set<Direction> openSides = EnumSet.allOf(Direction.class);

        public TankBlockEntity(BlockPos pos, BlockState state) {
            super(TANK_ENTITY.get(), pos, state);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.put("tank", tank.writeToNBT(registries, new CompoundTag()));
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            tank.readFromNBT(registries, tag.getCompound("tank"));
        }

        /**
         * Closes every side but {@code side}, like a machine with a single fluid port.
         */
        public void openOnly(Direction side) {
            openSides.clear();
            openSides.add(side);
        }
    }

    public static class BatteryBlock extends Block implements EntityBlock {

        private final boolean machine;

        public BatteryBlock(Properties properties, boolean machine) {
            super(properties);
            this.machine = machine;
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new BatteryBlockEntity(pos, state, machine);
        }
    }

    public static class BatteryBlockEntity extends BlockEntity {

        public static final int CAPACITY = 1_000_000;

        public final EnergyStorage energy = new EnergyStorage(CAPACITY, CAPACITY, 0);
        public final ItemStackHandler items = new ItemStackHandler(1);

        public BatteryBlockEntity(BlockPos pos, BlockState state, boolean machine) {
            super(machine ? MACHINE_ENTITY.get() : BATTERY_ENTITY.get(), pos, state);
        }
    }
}
