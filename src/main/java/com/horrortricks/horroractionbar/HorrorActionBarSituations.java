package com.horrortricks.horroractionbar;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.phys.Vec3;

final class HorrorActionBarSituations {
   private static final int SAMPLE_INTERVAL_TICKS = 20;
   private static final double STILL_MOVE_EPSILON = 0.3;
   private static final int LOW_LIGHT_THRESHOLD = 8;
   private static final long LONG_SESSION_TICKS = 72000L;
   private static final long STILL_TICKS_THRESHOLD = 2400L;
   private static final long RECENT_DAMAGE_WINDOW_TICKS = 600L;
   private static final long POST_WAKE_WINDOW_TICKS = 2400L;
   private static final long CONTAINER_NIGHT_WINDOW_TICKS = 600L;
   private static final int VOID_EDGE_DROP_DEPTH = 12;
   private static final float LOW_HEALTH_FRACTION = 0.3F;
   private static final int DEEP_Y_THRESHOLD = 0;
   private static final long DEEP_NIGHT_MIN_DAYTIME = 17500L;
   private static final long DEEP_NIGHT_MAX_DAYTIME = 18500L;
   private static final int DEPTH_SHALLOW_MIN_Y = 32;
   private static final int DEPTH_BURIED_MIN_Y = 0;
   private static final int DEPTH_DEEP_MIN_Y = -32;
   private static final int MOUNTAIN_MIN_ABOVE_SEA_LEVEL = 40;
   private static final int MOUNTAIN_PROMINENCE_RADIUS = 24;
   private static final int MOUNTAIN_MIN_PROMINENCE = 12;
   private static final int MOUNTAIN_MIN_SAMPLES = 4;
   private static final int MOUNTAIN_MAX_HEIGHT_ABOVE_GROUND = 4;
   private static final int[][] MOUNTAIN_PROMINENCE_OFFSETS = new int[][]{{24, 0}, {-24, 0}, {0, 24}, {0, -24}, {17, 17}, {17, -17}, {-17, 17}, {-17, -17}};
   private static final Map<UUID, HorrorActionBarSituations.PlayerState> STATES = new HashMap<>();

   private HorrorActionBarSituations() {
   }

   static void onPlayerLoggedIn(ServerPlayer player, long gameTime) {
      STATES.put(player.getUUID(), new HorrorActionBarSituations.PlayerState(gameTime, player.position(), gameTime, player.getHealth(), gameTime));
   }

   static void onPlayerLoggedOut(ServerPlayer player) {
      STATES.remove(player.getUUID());
   }

   static void clearAll() {
      STATES.clear();
   }

   static void markWokeUp(ServerPlayer player, long gameTime) {
      PlayerState state = STATES.computeIfAbsent(
         player.getUUID(),
         id -> new PlayerState(gameTime, player.position(), gameTime, player.getHealth(), gameTime)
      );
      state.lastWakeGameTime = gameTime;
   }

   static void markContainerOpenedInDark(ServerPlayer player, long gameTime) {
      PlayerState state = STATES.computeIfAbsent(
         player.getUUID(),
         id -> new PlayerState(gameTime, player.position(), gameTime, player.getHealth(), gameTime)
      );
      state.lastContainerNightGameTime = gameTime;
   }

   static void trackPlayer(ServerPlayer player, long gameTime) {
      HorrorActionBarSituations.PlayerState state = STATES.get(player.getUUID());
      if (state == null) {
         onPlayerLoggedIn(player, gameTime);
      } else if (gameTime - state.lastSampleGameTime >= 20L) {
         Vec3 currentPos = player.position();
         if (currentPos.distanceTo(state.lastPosition) > 0.3) {
            state.lastMovedGameTime = gameTime;
         }

         state.lastPosition = currentPos;
         float currentHealth = player.getHealth();
         if (currentHealth < state.lastHealth) {
            state.lastDamageGameTime = gameTime;
         }

         state.lastHealth = currentHealth;
         state.lastSampleGameTime = gameTime;
      }
   }

   static EnumSet<HorrorActionBarCategory> matchingCategories(ServerLevel level, ServerPlayer player, long gameTime) {
      EnumSet<HorrorActionBarCategory> matched = EnumSet.noneOf(HorrorActionBarCategory.class);
      HorrorActionBarSituations.PlayerState state = STATES.get(player.getUUID());
      BlockPos pos = player.blockPosition();
      if (!level.canSeeSky(pos) && level.getMaxLocalRawBrightness(pos) <= 8) {
         matched.add(HorrorActionBarCategory.UNDERGROUND);
      }

      if (level.isNight()) {
         matched.add(HorrorActionBarCategory.NIGHT);
         long dayTime = level.getDayTime() % 24000L;
         if (dayTime >= 17500L && dayTime <= 18500L) {
            matched.add(HorrorActionBarCategory.DEEP_NIGHT);
         }
      }

      if (pos.getY() <= 0) {
         matched.add(HorrorActionBarCategory.DEEP);
      }

      if (isElevated(level, pos)) {
         matched.add(HorrorActionBarCategory.MOUNTAIN);
      }

      if (isNearVoidOrCliffEdge(level, pos)) {
         matched.add(HorrorActionBarCategory.VOID_EDGE);
      }

      if (player.getServer().getPlayerList().getPlayerCount() <= 1) {
         matched.add(HorrorActionBarCategory.ALONE);
      }

      boolean lowHealthNow = player.getHealth() <= player.getMaxHealth() * 0.3F;
      if (state != null) {
         if (gameTime - state.sessionStartGameTime >= 72000L) {
            matched.add(HorrorActionBarCategory.LONG_SESSION);
         }

         if (gameTime - state.lastMovedGameTime >= 2400L) {
            matched.add(HorrorActionBarCategory.STILL);
         }

         if (lowHealthNow || gameTime - state.lastDamageGameTime <= 600L) {
            matched.add(HorrorActionBarCategory.LOW_HEALTH);
         }

         if (state.lastWakeGameTime >= 0L && gameTime - state.lastWakeGameTime <= POST_WAKE_WINDOW_TICKS) {
            matched.add(HorrorActionBarCategory.POST_WAKE);
         }

         if (state.lastContainerNightGameTime >= 0L && gameTime - state.lastContainerNightGameTime <= CONTAINER_NIGHT_WINDOW_TICKS) {
            matched.add(HorrorActionBarCategory.CONTAINER_NIGHT);
         }
      } else if (lowHealthNow) {
         matched.add(HorrorActionBarCategory.LOW_HEALTH);
      }

      return matched;
   }

   static HorrorActionBarCategory depthTier(int y) {
      if (y >= 32) {
         return HorrorActionBarCategory.DEPTH_SHALLOW;
      } else if (y >= 0) {
         return HorrorActionBarCategory.DEPTH_BURIED;
      } else {
         return y >= -32 ? HorrorActionBarCategory.DEPTH_DEEP : HorrorActionBarCategory.DEPTH_ABYSSAL;
      }
   }

   private static boolean isNearVoidOrCliffEdge(ServerLevel level, BlockPos pos) {
      int minY = level.getMinBuildHeight();
      int[][] offsets = new int[][]{{2, 0}, {-2, 0}, {0, 2}, {0, -2}};
      int dropSides = 0;
      for (int[] off : offsets) {
         BlockPos probe = pos.offset(off[0], 0, off[1]);
         if (!level.hasChunkAt(probe.getX(), probe.getZ())) {
            continue;
         }
         boolean solidFound = false;
         int limit = Math.max(minY, probe.getY() - VOID_EDGE_DROP_DEPTH);
         for (int y = probe.getY(); y >= limit; y--) {
            if (!level.getBlockState(new BlockPos(probe.getX(), y, probe.getZ())).isAir()) {
               solidFound = true;
               break;
            }
         }
         if (!solidFound) {
            dropSides++;
         }
      }
      return dropSides >= 1 && !level.getBlockState(pos.below()).isAir();
   }

   private static boolean isElevated(ServerLevel level, BlockPos pos) {
      if (level.dimensionType().hasSkyLight() && level.canSeeSky(pos)) {
         if (pos.getY() < level.getSeaLevel() + 40) {
            return false;
         }

         int ownGround = level.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
         if (pos.getY() - ownGround > 4) {
            return false;
         }

         long total = 0L;
         int samples = 0;

         for (int[] offset : MOUNTAIN_PROMINENCE_OFFSETS) {
            int x = pos.getX() + offset[0];
            int z = pos.getZ() + offset[1];
            if (level.hasChunkAt(x, z)) {
               total += level.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, x, z);
               samples++;
            }
         }

         return samples < 4 ? true : pos.getY() - (int)(total / samples) >= 12;
      } else {
         return false;
      }
   }

   private static final class PlayerState {
      private final long sessionStartGameTime;
      private Vec3 lastPosition;
      private long lastMovedGameTime;
      private float lastHealth;
      private long lastDamageGameTime;
      private long lastSampleGameTime;
      private long lastWakeGameTime = -999999L;
      private long lastContainerNightGameTime = -999999L;

      private PlayerState(long sessionStartGameTime, Vec3 lastPosition, long lastMovedGameTime, float lastHealth, long lastDamageGameTime) {
         this.sessionStartGameTime = sessionStartGameTime;
         this.lastPosition = lastPosition;
         this.lastMovedGameTime = lastMovedGameTime;
         this.lastHealth = lastHealth;
         this.lastDamageGameTime = lastDamageGameTime;
         this.lastSampleGameTime = sessionStartGameTime;
      }
   }
}
