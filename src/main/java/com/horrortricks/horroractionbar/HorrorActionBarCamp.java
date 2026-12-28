package com.horrortricks.horroractionbar;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Map.Entry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;

/**
 * The abandoned camp named in the last note. It is looked for after the eleventh note, only in chunks that are
 * loaded anyway, and it stands before the last note is written. That way the note never names an empty spot.
 */
final class HorrorActionBarCamp {
   static final int MAX_TRIES = 3000;
   private static final int SEARCH_INTERVAL_TICKS = 100;
   private static final int TRIES_PER_SEARCH = 8;
   private static final int MIN_DISTANCE = 60;
   private static final int MAX_DISTANCE = 160;
   private static final int MIN_PLAYER_DISTANCE = 40;
   private static final int VIEW_DISTANCE = 192;
   private static final int CLEAR_OF_BLOCK_ENTITIES = 16;
   private static final int MAX_LOWER_COLUMNS = 14;
   private static final int SHEETS_OF_PAPER = 12;
   private static final int PLACE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

   // The camp in its own directions: side is left to right, front points towards the player's home.
   private static final int HALF_WIDTH = 2;
   private static final int BACK = -3;
   private static final int FRONT = 5;
   private static final int FIRE = 3;
   private static final int HEIGHT = 3;

   private HorrorActionBarCamp() {
   }

   static boolean isEnabled() {
      return HorrorActionBarChestNotes.isEnabled()
         && HorrorActionBarConfig.NOTE_STORY_ENABLED.get()
         && HorrorActionBarConfig.ABANDONED_CAMP_ENABLED.get();
   }

   static boolean isSearching(HorrorActionBarNoteData.Progress progress) {
      return isEnabled()
         && progress.found == HorrorActionBarNoteTexts.STORY_LENGTH - 1
         && progress.camp == null
         && progress.campTries < MAX_TRIES;
   }

   static void tick(MinecraftServer server, long overworldTime) {
      if (overworldTime % SEARCH_INTERVAL_TICKS != 0L || !isEnabled()) {
         return;
      }
      HorrorActionBarNoteData data = HorrorActionBarNoteData.get(server);
      for (ServerPlayer player : server.getPlayerList().getPlayers()) {
         HorrorActionBarNoteData.Progress progress = data.progress(player.getUUID());
         for (int i = 0; i < TRIES_PER_SEARCH && isSearching(progress); i++) {
            search(player, data, progress);
         }
      }
   }

   /** Used by the command, does the whole search at once. */
   static void searchNow(ServerPlayer player, HorrorActionBarNoteData data, HorrorActionBarNoteData.Progress progress) {
      for (int i = 0; i < MAX_TRIES && isSearching(progress); i++) {
         search(player, data, progress);
      }
      if (isSearching(progress)) {
         progress.campTries = MAX_TRIES;
         data.setDirty();
      }
   }

   /**
    * Looks at one random spot around the player's home. A spot that is not loaded only counts as a try while the
    * player is at home: if it is too far away even then, waiting for it would hold back the last note forever.
    */
   private static void search(ServerPlayer player, HorrorActionBarNoteData data, HorrorActionBarNoteData.Progress progress) {
      ServerLevel level = player.getServer().overworld();
      BlockPos home = home(player, progress);
      if (home == null) {
         progress.campTries++;
         data.setDirty();
         return;
      }
      for (HorrorActionBarNoteData.Camp camp : data.camps()) {
         double distance = horizontalDistanceSqr(camp.pos(), home);
         if (distance <= MAX_DISTANCE * MAX_DISTANCE && isLoadedAround(level, camp.pos(), 2) && restock(level, player, camp)) {
            progress.camp = camp.pos();
            data.setDirty();
            return;
         }
      }
      BlockPos spot = randomSpot(player.getRandom(), home, MIN_DISTANCE, MAX_DISTANCE);
      if (isLoadedAround(level, spot, CLEAR_OF_BLOCK_ENTITIES)) {
         progress.campTries++;
         data.setDirty();
         HorrorActionBarNoteData.Camp camp = build(level, player, spot, home, true);
         if (camp != null) {
            data.camps().add(camp);
            progress.camp = camp.pos();
         }
      } else if (player.level() == level && horizontalDistanceSqr(player.blockPosition(), home) < MIN_DISTANCE * MIN_DISTANCE) {
         progress.campTries++;
         data.setDirty();
      }
   }

   /** Used by the command: a camp close by, also while somebody is looking. */
   static BlockPos buildNear(ServerPlayer player, int minDistance, int maxDistance) {
      ServerLevel level = player.serverLevel();
      HorrorActionBarNoteData data = HorrorActionBarNoteData.get(player.getServer());
      for (int i = 0; i < MAX_TRIES && level.dimension() == Level.OVERWORLD; i++) {
         BlockPos spot = randomSpot(player.getRandom(), player.blockPosition(), minDistance, maxDistance);
         HorrorActionBarNoteData.Camp camp = isLoadedAround(level, spot, CLEAR_OF_BLOCK_ENTITIES)
            ? build(level, player, spot, player.blockPosition(), false)
            : null;
         if (camp != null) {
            data.camps().add(camp);
            data.progress(player.getUUID()).camp = camp.pos();
            data.setDirty();
            return camp.pos();
         }
      }
      return null;
   }

   /** The player's own bed in the overworld, or null. */
   static BlockPos bed(ServerPlayer player) {
      return player.getRespawnDimension() == Level.OVERWORLD && !player.isRespawnForced() ? player.getRespawnPosition() : null;
   }

   static double horizontalDistanceSqr(BlockPos a, BlockPos b) {
      return Mth.lengthSquared((double) a.getX() - b.getX(), (double) a.getZ() - b.getZ());
   }

   /** Where the player lives: the bed or the chest of the last note, whichever is closer. */
   private static BlockPos home(ServerPlayer player, HorrorActionBarNoteData.Progress progress) {
      BlockPos bed = bed(player);
      BlockPos chest = progress.lastChest;
      BlockPos here = player.level().dimension() == Level.OVERWORLD ? player.blockPosition() : null;
      if (bed == null && chest == null) {
         return here;
      }
      if (bed == null || chest == null) {
         return bed == null ? chest : bed;
      }
      return here != null && horizontalDistanceSqr(here, chest) < horizontalDistanceSqr(here, bed) ? chest : bed;
   }

   private static BlockPos randomSpot(RandomSource random, BlockPos center, int minDistance, int maxDistance) {
      double angle = random.nextDouble() * Math.PI * 2.0;
      double distance = Mth.lerp(random.nextDouble(), minDistance, maxDistance);
      return center.offset(Mth.floor(Math.cos(angle) * distance), 0, Mth.floor(Math.sin(angle) * distance));
   }

   private static LevelChunk loadedChunk(ServerLevel level, int x, int z) {
      return level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
   }

   private static boolean isLoadedAround(ServerLevel level, BlockPos pos, int radius) {
      for (int x = pos.getX() - radius; x <= pos.getX() + radius; x += Math.min(16, radius)) {
         for (int z = pos.getZ() - radius; z <= pos.getZ() + radius; z += Math.min(16, radius)) {
            if (loadedChunk(level, x, z) == null) {
               return false;
            }
         }
      }
      return true;
   }

   /** Builds the camp at this column, or does nothing at all and returns null. The surroundings have to be loaded. */
   static HorrorActionBarNoteData.Camp build(ServerLevel level, ServerPlayer player, BlockPos spot, BlockPos home, boolean hidden) {
      int y = level.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, spot.getX(), spot.getZ());
      if (y <= level.getMinBuildHeight() + 1 || y + HEIGHT + 4 >= level.getMaxBuildHeight()) {
         return null;
      }
      BlockPos origin = new BlockPos(spot.getX(), y, spot.getZ());
      Direction front = Direction.getNearest(home.getX() - spot.getX(), 0, home.getZ() - spot.getZ());
      if (front.getAxis().isVertical()) {
         front = Direction.NORTH;
      }
      if (!isFlatAndFree(level, origin, front) || !isWilderness(level, origin, front) || hidden && isInSight(level, origin)) {
         return null;
      }
      Map<BlockPos, BlockState> plan = plan(level, origin, front, player.getRandom());
      for (BlockPos pos : plan.keySet()) {
         // Grass and snow may go. Anything else, even a flower, may have been put there by somebody.
         BlockState old = level.getBlockState(pos);
         if (!old.canBeReplaced() && !isGround(old) || !HorrorActionBarChestNotes.mayChange(player, level, pos)) {
            return null;
         }
      }
      for (Entry<BlockPos, BlockState> entry : plan.entrySet()) {
         level.setBlock(entry.getKey(), entry.getValue(), PLACE_FLAGS);
      }
      BlockPos barrel = at(origin, front, 0, -2, 0);
      if (level.getBlockEntity(barrel) instanceof BarrelBlockEntity entity) {
         entity.setItem(12, new ItemStack(Items.PAPER, SHEETS_OF_PAPER));
         entity.setItem(13, HorrorActionBarChestNotes.oldNote(player));
         entity.setItem(14, new ItemStack(Items.INK_SAC));
         entity.setItem(15, new ItemStack(Items.FEATHER));
      }
      return new HorrorActionBarNoteData.Camp(origin, barrel);
   }

   /** Somebody else was here already. The next one finds the barrel filled again, next to what is in it now. */
   private static boolean restock(ServerLevel level, ServerPlayer player, HorrorActionBarNoteData.Camp camp) {
      BlockPos pos = camp.barrel();
      if (!(level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)
         || HorrorActionBarChestNotes.isAutomated(level, pos)
         || !HorrorActionBarChestNotes.mayChange(player, level, pos)) {
         return false;
      }
      ItemStack[] supplies = {
         new ItemStack(Items.PAPER, SHEETS_OF_PAPER), HorrorActionBarChestNotes.oldNote(player), new ItemStack(Items.INK_SAC), new ItemStack(Items.FEATHER)
      };
      int[] slots = new int[supplies.length];
      int found = 0;
      for (int slot = 0; slot < barrel.getContainerSize() && found < slots.length; slot++) {
         if (barrel.getItem(slot).isEmpty()) {
            slots[found++] = slot;
         }
      }
      if (found < slots.length) {
         return false;
      }
      for (int i = 0; i < slots.length; i++) {
         barrel.setItem(slots[i], supplies[i]);
      }
      return true;
   }

   private static BlockPos at(BlockPos origin, Direction front, int side, int forward, int up) {
      return origin.relative(front, forward).relative(front.getClockWise(), side).above(up);
   }

   private static int groundHeight(ServerLevel level, BlockPos column) {
      return level.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ());
   }

   private static boolean isFlatAndFree(ServerLevel level, BlockPos origin, Direction front) {
      int lower = 0;
      for (int side = -HALF_WIDTH; side <= HALF_WIDTH; side++) {
         for (int forward = BACK; forward <= FRONT; forward++) {
            BlockPos column = at(origin, front, side, forward, 0);
            int height = groundHeight(level, column);
            if (height != origin.getY() && height != origin.getY() - 1) {
               return false;
            }
            lower += origin.getY() - height;
            if (!isGround(level.getBlockState(column.atY(height - 1)))) {
               return false;
            }
            for (int y = height; y <= origin.getY() + HEIGHT; y++) {
               BlockState state = level.getBlockState(column.atY(y));
               boolean plant = state.canBeReplaced() || state.is(BlockTags.SMALL_FLOWERS);
               if (!state.isAir() && (!plant || !state.getFluidState().isEmpty())) {
                  return false;
               }
            }
         }
      }
      AABB area = AABB.encapsulatingFullBlocks(
         at(origin, front, -HALF_WIDTH, BACK, -1), at(origin, front, HALF_WIDTH, FRONT, HEIGHT)
      );
      return lower <= MAX_LOWER_COLUMNS && level.getEntities((Entity) null, area).isEmpty();
   }

   /** Only untouched land will do. One plank, torch or path close by, and it is somebody's place. */
   private static boolean isWilderness(ServerLevel level, BlockPos origin, Direction front) {
      BlockPos from = at(origin, front, -HALF_WIDTH - 4, BACK - 4, -3);
      BlockPos to = at(origin, front, HALF_WIDTH + 4, FRONT + 4, HEIGHT + 4);
      for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
         if (!isNatural(level.getBlockState(pos))) {
            return false;
         }
      }
      int range = CLEAR_OF_BLOCK_ENTITIES;
      for (int x = origin.getX() - range; x <= origin.getX() + range; x += 16) {
         for (int z = origin.getZ() - range; z <= origin.getZ() + range; z += 16) {
            LevelChunk chunk = loadedChunk(level, x, z);
            if (chunk == null || chunk.getBlockEntities().keySet().stream().anyMatch(pos -> pos.closerThan(origin, range))) {
               return false;
            }
         }
      }
      return true;
   }

   private static boolean isGround(BlockState state) {
      return state.is(BlockTags.DIRT)
         || state.is(BlockTags.SAND)
         || state.is(BlockTags.BASE_STONE_OVERWORLD)
         || state.is(BlockTags.TERRACOTTA)
         || state.is(Tags.Blocks.GRAVELS)
         || state.is(Blocks.SNOW_BLOCK);
   }

   private static boolean isNatural(BlockState state) {
      if (state.is(BlockTags.LEAVES)) {
         return !state.hasProperty(LeavesBlock.PERSISTENT) || !state.getValue(LeavesBlock.PERSISTENT);
      }
      return state.isAir()
         || isGround(state)
         || state.is(BlockTags.REPLACEABLE) && !state.is(BlockTags.FIRE) && !state.is(Blocks.LAVA)
         || state.is(BlockTags.FLOWERS)
         || state.is(BlockTags.OVERWORLD_NATURAL_LOGS)
         || state.is(BlockTags.ICE)
         || state.is(BlockTags.SNOW)
         || state.is(Tags.Blocks.ORES)
         || state.is(Tags.Blocks.SANDSTONE_BLOCKS)
         || state.is(Blocks.CLAY)
         || state.is(Blocks.CALCITE)
         || state.is(Blocks.SUGAR_CANE)
         || state.is(Blocks.CACTUS)
         || state.is(Blocks.BAMBOO)
         || state.is(Blocks.SWEET_BERRY_BUSH)
         || state.is(Blocks.BROWN_MUSHROOM)
         || state.is(Blocks.RED_MUSHROOM)
         || state.is(Blocks.LILY_PAD)
         || state.is(Blocks.MOSS_CARPET)
         || state.is(Blocks.AZALEA)
         || state.is(Blocks.BEE_NEST)
         || state.is(Blocks.MANGROVE_ROOTS)
         || state.is(Blocks.COCOA)
         || state.is(Blocks.BEDROCK);
   }

   /** Nobody should see a tent appear. Looks along the line of sight without loading a chunk. */
   private static boolean isInSight(ServerLevel level, BlockPos origin) {
      Vec3 target = Vec3.atBottomCenterOf(origin).add(0.0, 1.5, 0.0);
      for (ServerPlayer player : level.players()) {
         Vec3 eye = player.getEyePosition();
         double distance = eye.distanceTo(target);
         if (distance < MIN_PLAYER_DISTANCE) {
            return true;
         }
         Vec3 direction = target.subtract(eye).normalize();
         if (distance <= VIEW_DISTANCE && player.getLookAngle().dot(direction) > 0.2 && isClear(level, eye, direction, distance)) {
            return true;
         }
      }
      return false;
   }

   private static boolean isClear(ServerLevel level, Vec3 eye, Vec3 direction, double distance) {
      for (double step = 1.0; step < distance - 1.0; step += 0.8) {
         BlockPos pos = BlockPos.containing(eye.add(direction.scale(step)));
         LevelChunk chunk = loadedChunk(level, pos.getX(), pos.getZ());
         if (chunk == null || chunk.getBlockState(pos).isSolidRender(level, pos)) {
            return false;
         }
      }
      return true;
   }

   /**
    * A small tent with its opening towards the player's home, a dead fire, and one single seat with its back to the
    * fire. Whoever sat there was looking at the house.
    */
   private static Map<BlockPos, BlockState> plan(ServerLevel level, BlockPos origin, Direction front, RandomSource random) {
      Map<BlockPos, BlockState> plan = new LinkedHashMap<>();
      Direction right = front.getClockWise();
      Wood wood = Wood.of(level.getBiome(origin));
      boolean snowy = level.getBlockState(origin).is(Blocks.SNOW);
      int torn = random.nextBoolean() ? 1 : -1;

      for (int side = -HALF_WIDTH; side <= HALF_WIDTH; side++) {
         for (int forward = BACK; forward <= FRONT; forward++) {
            boolean tent = forward <= 0;
            boolean used = tent || side == 0 && (forward == FIRE || forward == FRONT) || side == -torn * 2 && (forward == 2 || forward == 3);
            boolean trodden = Math.abs(side) <= 1 && random.nextInt(5) < 3;
            prepareGround(level, plan, at(origin, front, side, forward, 0), used, trodden, tent && Math.abs(side) <= 1);
         }
      }

      for (int forward = BACK; forward <= 0; forward++) {
         for (int side = -1; side <= 1; side += 2) {
            plan.put(at(origin, front, side * 2, forward, 0), cloth(random));
            plan.put(at(origin, front, side, forward, 1), cloth(random));
         }
      }
      // The trunk that carries the cloth sticks out a little over the opening.
      BlockState log = wood.log.defaultBlockState().setValue(RotatedPillarBlock.AXIS, front.getAxis());
      for (int forward = BACK; forward <= 1; forward++) {
         plan.put(at(origin, front, 0, forward, 2), log);
      }
      for (int side = -1; side <= 1; side++) {
         plan.put(at(origin, front, side, BACK, 0), cloth(random));
      }
      plan.put(at(origin, front, 0, BACK, 1), cloth(random));
      plan.put(at(origin, front, torn, -1, 1), Blocks.COBWEB.defaultBlockState());

      plan.put(at(origin, front, torn, -2, 0), Blocks.WHITE_CARPET.defaultBlockState());
      plan.put(at(origin, front, torn, -1, 0), Blocks.BROWN_CARPET.defaultBlockState());
      plan.put(at(origin, front, torn, 0, 0), Blocks.BROWN_CARPET.defaultBlockState());
      plan.put(at(origin, front, -torn, -2, 0), Blocks.COBWEB.defaultBlockState());
      plan.put(at(origin, front, 0, -2, 0), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, front));
      plan.put(at(origin, front, 0, -2, 1), Blocks.CANDLE.defaultBlockState());

      plan.put(
         at(origin, front, 0, FIRE, 0),
         Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false).setValue(CampfireBlock.FACING, front)
      );
      plan.put(at(origin, front, -torn * 2, 2, 0), log);
      plan.put(at(origin, front, -torn * 2, 3, 0), log);
      plan.put(at(origin, front, 0, FRONT, 0), wood.stairs.defaultBlockState().setValue(StairBlock.FACING, front.getOpposite()));

      if (snowy) {
         BlockState snow = Blocks.SNOW.defaultBlockState();
         for (int forward = BACK; forward <= 0; forward++) {
            for (int side = -HALF_WIDTH; side <= HALF_WIDTH; side++) {
               if (side != torn || forward != -1) {
                  plan.put(at(origin, front, side, forward, HEIGHT - Math.abs(side)), snow);
               }
            }
         }
         plan.put(at(origin, front, 0, 1, HEIGHT), snow);
      }
      return plan;
   }

   private static void prepareGround(
      ServerLevel level, Map<BlockPos, BlockState> plan, BlockPos column, boolean used, boolean trodden, boolean inside
   ) {
      int height = groundHeight(level, column);
      BlockPos groundPos = column.atY(height - 1);
      BlockState ground = level.getBlockState(groundPos);
      if (ground.hasProperty(BlockStateProperties.SNOWY)) {
         ground = ground.setValue(BlockStateProperties.SNOWY, false);
      }
      boolean soil = ground.is(BlockTags.DIRT);
      if (used) {
         if (height < column.getY()) {
            // One block lower than the rest: filled up with the same ground.
            plan.put(groundPos, soil ? Blocks.DIRT.defaultBlockState() : ground);
            groundPos = groundPos.above();
            plan.put(groundPos, ground);
         }
         for (int y = column.getY(); y < column.getY() + HEIGHT; y++) {
            if (!level.getBlockState(column.atY(y)).isAir()) {
               plan.put(column.atY(y), Blocks.AIR.defaultBlockState());
            }
         }
      }
      if (soil && (trodden || inside) && (used || level.getBlockState(groundPos.above()).isAir())) {
         plan.put(groundPos, Blocks.COARSE_DIRT.defaultBlockState());
      }
   }

   private static BlockState cloth(RandomSource random) {
      return (random.nextInt(4) == 0 ? Blocks.WHITE_WOOL : Blocks.LIGHT_GRAY_WOOL).defaultBlockState();
   }

   private enum Wood {
      OAK(Blocks.OAK_LOG, Blocks.OAK_STAIRS),
      SPRUCE(Blocks.SPRUCE_LOG, Blocks.SPRUCE_STAIRS),
      BIRCH(Blocks.BIRCH_LOG, Blocks.BIRCH_STAIRS),
      JUNGLE(Blocks.JUNGLE_LOG, Blocks.JUNGLE_STAIRS),
      ACACIA(Blocks.ACACIA_LOG, Blocks.ACACIA_STAIRS),
      DARK_OAK(Blocks.DARK_OAK_LOG, Blocks.DARK_OAK_STAIRS),
      MANGROVE(Blocks.MANGROVE_LOG, Blocks.MANGROVE_STAIRS),
      CHERRY(Blocks.CHERRY_LOG, Blocks.CHERRY_STAIRS);

      private final Block log;
      private final Block stairs;

      Wood(Block log, Block stairs) {
         this.log = log;
         this.stairs = stairs;
      }

      /** The wood that grows around there. */
      private static Wood of(Holder<Biome> biome) {
         if (biome.is(BiomeTags.IS_TAIGA) || biome.is(BiomeTags.IS_MOUNTAIN) || biome.is(Tags.Biomes.IS_SNOWY)) {
            return biome.is(Biomes.CHERRY_GROVE) ? CHERRY : SPRUCE;
         } else if (biome.is(BiomeTags.IS_SAVANNA)) {
            return ACACIA;
         } else if (biome.is(BiomeTags.IS_JUNGLE)) {
            return JUNGLE;
         } else if (biome.is(Biomes.BIRCH_FOREST) || biome.is(Biomes.OLD_GROWTH_BIRCH_FOREST)) {
            return BIRCH;
         } else if (biome.is(Biomes.DARK_FOREST)) {
            return DARK_OAK;
         } else if (biome.is(Biomes.MANGROVE_SWAMP)) {
            return MANGROVE;
         }
         return biome.is(Biomes.CHERRY_GROVE) ? CHERRY : OAK;
      }
   }
}
