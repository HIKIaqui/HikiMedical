package io.github.hiki.medical;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.joml.Vector3f;

final class Vomiting {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(HikiMedical.MOD_ID);
    private static final DustParticleOptions OLIVE = new DustParticleOptions(new Vector3f(0.42F, 0.49F, 0.19F), 0.85F);
    private static final DustParticleOptions OCHRE = new DustParticleOptions(new Vector3f(0.58F, 0.43F, 0.23F), 0.65F);
    private static final DeferredBlock<Block> PUDDLE =
            BLOCKS.register("vomit", () -> new Puddle(BlockBehaviour.Properties.of()
                    .noCollission().noOcclusion().replaceable().instabreak().noLootTable()
                    .pushReaction(PushReaction.DESTROY)));

    private Vomiting() {}

    static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
    }

    static void episode(ServerPlayer player, SymptomConfig config) {
        var food = player.getFoodData();
        int remaining = Math.max(0, food.getFoodLevel() - config.vomitFoodLoss());
        food.setFoodLevel(remaining);
        food.setSaturation(Math.clamp(food.getSaturationLevel() - config.vomitFoodLoss(), 0, remaining));
        ThirstCompat.loseHydration(player, config.vomitHydrationLoss());

        ServerLevel level = player.serverLevel();
        level.playSound(null, player.getX(), player.getY(), player.getZ(), Symptom.VOMIT_SOUND.get(),
                SoundSource.PLAYERS, 0.85F, 0.9F + player.getRandom().nextFloat() * 0.2F);
        spray(level, player);
        placePuddle(level, player.blockPosition(), config.vomitPuddleSeconds());
    }

    private static void spray(ServerLevel level, ServerPlayer player) {
        var look = player.getLookAngle();
        var mouth = player.getEyePosition().add(look.x * 0.30, -0.22, look.z * 0.30);
        var random = player.getRandom();
        for (int i = 0; i < 16; i++) {
            double speed = 0.5 + random.nextDouble() * 0.45;
            double dx = look.x * speed + (random.nextDouble() - 0.5) * 0.44;
            double dy = Math.min(0, look.y) * speed - 0.24 - random.nextDouble() * 0.20;
            double dz = look.z * speed + (random.nextDouble() - 0.5) * 0.44;
            // A zero count makes the packet use the offsets as the particle's velocity.
            level.sendParticles(i % 3 == 0 ? OCHRE : OLIVE, mouth.x, mouth.y, mouth.z, 0, dx, dy, dz, 1.0);
        }
    }

    private static void placePuddle(ServerLevel level, BlockPos pos, int seconds) {
        BlockState state = PUDDLE.get().defaultBlockState();
        if (seconds > 0 && level.getBlockState(pos).isAir() && state.canSurvive(level, pos)
                && level.setBlock(pos, state, Block.UPDATE_ALL)) {
            level.scheduleTick(pos, PUDDLE.get(), seconds * InjuryState.TICKS_PER_SECOND);
        }
    }

    private static final class Puddle extends Block {
        private static final VoxelShape SHAPE = box(0, 0, 0, 16, 0.25, 16);

        Puddle(Properties properties) {
            super(properties);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return SHAPE;
        }

        @Override
        protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
            return level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP);
        }

        @Override
        protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
                                         LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
            return direction == Direction.DOWN && !canSurvive(state, level, pos)
                    ? Blocks.AIR.defaultBlockState() : state;
        }

        @Override
        protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
            level.removeBlock(pos, false);
        }
    }
}
