package com.horrortricks.horroractionbar;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerRespawnEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent.Post;
import org.slf4j.Logger;

@EventBusSubscriber(modid = "horroractionbar")
public final class HorrorActionBarEvents {
   private static final int DEBUG_COMMAND_PERMISSION_LEVEL = 2;
   private static final int REFRESH_INTERVAL_TICKS = 40;
   private static final Logger LOGGER = LogUtils.getLogger();
   private static final int RESPAWN_DELAY_MIN_TICKS = 20;
   private static final int RESPAWN_DELAY_MAX_TICKS = 60;
   private static final int GLITCH_MIN_TICKS = 6;
   private static final int GLITCH_MAX_TICKS = 10;
   private static final Map<UUID, Long> NEXT_PLAYER_GAME_TIME = new HashMap<>();
   private static final Map<UUID, Long> PENDING_RESPAWN_NOTE_GAME_TIME = new HashMap<>();
   private static final List<HorrorActionBarEvents.PendingRefresh> PENDING_REFRESHES = new ArrayList<>();
   private static Long nextBroadcastGameTime;
   private static final SuggestionProvider<CommandSourceStack> CATEGORY_SUGGESTIONS = (context, builder) -> {
      for (HorrorActionBarCategory category : HorrorActionBarCategory.values()) {
         if (category.debugSelectable()) {
            builder.suggest(category.key());
         }
      }

      return builder.buildFuture();
   };

   private HorrorActionBarEvents() {
   }

   @SubscribeEvent
   public static void onLevelTick(Post event) {
      if (event.getLevel() instanceof ServerLevel level) {
         long var6 = level.getGameTime();

         for (ServerPlayer player : level.players()) {
            HorrorActionBarSituations.trackPlayer(player, var6);
         }

         if (level.dimension() == Level.OVERWORLD) {
            processPendingRefreshes(level.getServer(), var6);
            processPendingRespawnNotes(level.getServer(), var6);
         }

         if ((Boolean)HorrorActionBarConfig.ENABLED.get()) {
            if ((Boolean)HorrorActionBarConfig.BROADCAST_TO_ALL.get()) {
               if (level.dimension() == Level.OVERWORLD) {
                  processBroadcastTimer(level, var6);
               }
            } else {
               for (ServerPlayer player : level.players()) {
                  processPlayerTimer(level, player, var6);
               }
            }
         }
      }
   }

   @SubscribeEvent
   public static void onPlayerLoggedIn(PlayerLoggedInEvent event) {
      if (event.getEntity() instanceof ServerPlayer player) {
         HorrorActionBarSituations.onPlayerLoggedIn(player, player.serverLevel().getGameTime());
      }
   }

   @SubscribeEvent
   public static void onPlayerLoggedOut(PlayerLoggedOutEvent event) {
      NEXT_PLAYER_GAME_TIME.remove(event.getEntity().getUUID());
      PENDING_RESPAWN_NOTE_GAME_TIME.remove(event.getEntity().getUUID());
      if (event.getEntity() instanceof ServerPlayer player) {
         HorrorActionBarSituations.onPlayerLoggedOut(player);
      }
   }

   @SubscribeEvent
   public static void onPlayerRespawn(PlayerRespawnEvent event) {
      if (!event.isEndConquered() && event.getEntity() instanceof ServerPlayer player) {
         if ((Boolean)HorrorActionBarConfig.ENABLED.get() && (Boolean)HorrorActionBarConfig.RESPAWN_TRIGGER_ENABLED.get()) {
            RandomSource random = player.getRandom();
            int delay = 20 + random.nextInt(41);
            PENDING_RESPAWN_NOTE_GAME_TIME.put(player.getUUID(), player.serverLevel().getGameTime() + delay);
         }
      }
   }

   @SubscribeEvent
   public static void onRegisterCommands(RegisterCommandsEvent event) {
      register(event.getDispatcher());
   }

   private static String selectableCategoryKeys() {
      List<String> keys = new ArrayList<>();

      for (HorrorActionBarCategory category : HorrorActionBarCategory.values()) {
         if (category.debugSelectable()) {
            keys.add(category.key());
         }
      }

      return String.join(", ", keys);
   }

   private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
      dispatcher.register(
         (LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("horroractionbar").requires(source -> source.hasPermission(DEBUG_COMMAND_PERMISSION_LEVEL)))
            .then(
               ((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("trigger")
                           .executes(context -> triggerNow((CommandSourceStack)context.getSource())))
                        .then(
                           ((LiteralArgumentBuilder)Commands.literal("stateaware")
                                 .executes(context -> triggerStateAware((CommandSourceStack)context.getSource(), null)))
                              .then(
                                 Commands.argument("category", StringArgumentType.word())
                                    .suggests(CATEGORY_SUGGESTIONS)
                                    .executes(
                                       context -> triggerStateAware((CommandSourceStack)context.getSource(), StringArgumentType.getString(context, "category"))
                                    )
                              )
                        ))
                     .then(Commands.literal("respawn").executes(context -> triggerRespawn((CommandSourceStack)context.getSource()))))
                  .then(Commands.literal("glitch").executes(context -> triggerGlitch((CommandSourceStack)context.getSource())))
            )
      );
   }

   private static int triggerNow(CommandSourceStack source) {
      MinecraftServer server = source.getServer();
      ServerLevel overworld = server.overworld();
      RandomSource random = overworld.getRandom();
      if ((Boolean)HorrorActionBarConfig.BROADCAST_TO_ALL.get()) {
         beginBroadcastDisplay(server, overworld.getGameTime(), random);
         scheduleNextBroadcast(overworld.getGameTime(), random);
         LOGGER.info("[horroractionbar debug] Sent a broadcast action bar message.");
         return 1;
      }

      ServerPlayer executor;
      try {
         executor = source.getPlayerOrException();
      } catch (CommandSyntaxException e) {
         executor = null;
      }

      if (executor != null) {
         beginPlayerDisplay(executor, random, false);
         scheduleNextPlayer(executor.getUUID(), executor.serverLevel().getGameTime(), random);
         LOGGER.info("[horroractionbar debug] Sent {} an action bar message.", executor.getGameProfile().getName());
         return 1;
      }

      List<ServerPlayer> players = server.getPlayerList().getPlayers();

      for (ServerPlayer player : players) {
         beginPlayerDisplay(player, random, false);
         scheduleNextPlayer(player.getUUID(), player.serverLevel().getGameTime(), random);
      }

      LOGGER.info(
         "[horroractionbar debug] Per-player mode with no command-executing player - sent an action bar message to all {} online player(s) instead.",
         players.size()
      );
      return players.size();
   }

   private static int triggerStateAware(CommandSourceStack source, String categoryKey) {
      ServerPlayer executor;
      try {
         executor = source.getPlayerOrException();
      } catch (CommandSyntaxException e) {
         LOGGER.info("[horroractionbar debug] This command needs an executing player.");
         return 0;
      }

      RandomSource random = executor.getRandom();
      String line;
      String selectionDescription;
      if (categoryKey == null) {
         EnumSet<HorrorActionBarCategory> forced = EnumSet.of(HorrorActionBarCategory.DEEP, HorrorActionBarCategory.DEEP_NIGHT);
         line = HorrorActionBarLines.selectLine(random, forced);
         selectionDescription = "forced deep/deep_night category selection";
      } else {
         HorrorActionBarCategory category = HorrorActionBarCategory.byKey(categoryKey);
         if (category == null || !category.debugSelectable()) {
            source.sendFailure(
               Component.literal(
                  "Unknown category '"
                     + categoryKey
                     + "'. Valid categories: "
                     + selectableCategoryKeys()
                     + " (for respawn lines use: /horroractionbar trigger respawn)"
               )
            );
            return 0;
         }

         line = HorrorActionBarLines.selectLineFromCategory(random, category);
         selectionDescription = "forced category '" + category.key() + "'";
      }

      String name = HorrorActionBarConfig.USE_PLAYER_NAME.get() ? executor.getGameProfile().getName() : null;
      Component message = HorrorActionBarLines.resolve(line, executor, name);
      startDisplaySequence(message, false, executor.getUUID(), executor.getServer(), executor.serverLevel().getGameTime(), random, false);
      LOGGER.info("[horroractionbar debug] Sent {} a state-aware note ({}).", executor.getGameProfile().getName(), selectionDescription);
      return 1;
   }

   private static int triggerRespawn(CommandSourceStack source) {
      ServerPlayer executor;
      try {
         executor = source.getPlayerOrException();
      } catch (CommandSyntaxException e) {
         LOGGER.info("[horroractionbar debug] This command needs an executing player.");
         return 0;
      }

      deliverRespawnNote(executor);
      LOGGER.info("[horroractionbar debug] Sent {} a respawn note.", executor.getGameProfile().getName());
      return 1;
   }

   private static int triggerGlitch(CommandSourceStack source) {
      ServerPlayer executor;
      try {
         executor = source.getPlayerOrException();
      } catch (CommandSyntaxException e) {
         LOGGER.info("[horroractionbar debug] This command needs an executing player.");
         return 0;
      }

      RandomSource random = executor.getRandom();
      beginPlayerDisplay(executor, random, true);
      scheduleNextPlayer(executor.getUUID(), executor.serverLevel().getGameTime(), random);
      LOGGER.info("[horroractionbar debug] Sent {} a glitched note.", executor.getGameProfile().getName());
      return 1;
   }

   private static void processBroadcastTimer(ServerLevel level, long gameTime) {
      if (nextBroadcastGameTime == null) {
         scheduleNextBroadcast(gameTime, level.getRandom());
      } else if (gameTime >= nextBroadcastGameTime) {
         beginBroadcastDisplay(level.getServer(), gameTime, level.getRandom());
         scheduleNextBroadcast(gameTime, level.getRandom());
      }
   }

   private static void scheduleNextBroadcast(long gameTime, RandomSource random) {
      int min = (Integer)HorrorActionBarConfig.MIN_INTERVAL_TICKS.get();
      int max = Math.max(min, (Integer)HorrorActionBarConfig.MAX_INTERVAL_TICKS.get());
      int delay = randomInclusive(random, min, max);
      nextBroadcastGameTime = gameTime + delay;
   }

   private static void processPlayerTimer(ServerLevel level, ServerPlayer player, long gameTime) {
      UUID id = player.getUUID();
      Long next = NEXT_PLAYER_GAME_TIME.get(id);
      if (next == null) {
         scheduleNextPlayer(id, gameTime, player.getRandom());
      } else if (gameTime >= next) {
         beginPlayerDisplay(player, player.getRandom(), false);
         scheduleNextPlayer(id, gameTime, player.getRandom());
      }
   }

   private static void scheduleNextPlayer(UUID id, long gameTime, RandomSource random) {
      int min = (Integer)HorrorActionBarConfig.MIN_INTERVAL_TICKS.get();
      int max = Math.max(min, (Integer)HorrorActionBarConfig.MAX_INTERVAL_TICKS.get());
      int delay = randomInclusive(random, min, max);
      NEXT_PLAYER_GAME_TIME.put(id, gameTime + delay);
   }

   private static int randomInclusive(RandomSource random, int min, int max) {
      long range = (long)max - min + 1L;
      return min + (int)Math.floorMod(random.nextLong(), range);
   }

   private static void beginBroadcastDisplay(MinecraftServer server, long gameTime, RandomSource random) {
      List<ServerPlayer> players = server.getPlayerList().getPlayers();
      EnumSet<HorrorActionBarCategory> matched = EnumSet.noneOf(HorrorActionBarCategory.class);
      String name = null;
      if (!players.isEmpty()) {
         ServerPlayer referencePlayer = players.get(random.nextInt(players.size()));
         matched = HorrorActionBarSituations.matchingCategories(referencePlayer.serverLevel(), referencePlayer, referencePlayer.serverLevel().getGameTime());
         if ((Boolean)HorrorActionBarConfig.USE_PLAYER_NAME.get()) {
            name = referencePlayer.getGameProfile().getName();
         }
      }

      String line = HorrorActionBarLines.selectLine(random, matched);
      ServerPlayer contextPlayer = players.isEmpty() ? null : players.get(random.nextInt(players.size()));
      Component message = HorrorActionBarLines.resolve(line, contextPlayer, name);
      startDisplaySequence(message, true, null, server, gameTime, random, false);
   }

   private static void beginPlayerDisplay(ServerPlayer player, RandomSource random, boolean forceGlitch) {
      EnumSet<HorrorActionBarCategory> matched = HorrorActionBarSituations.matchingCategories(player.serverLevel(), player, player.serverLevel().getGameTime());
      String line = HorrorActionBarLines.selectLine(random, matched);
      String name = HorrorActionBarConfig.USE_PLAYER_NAME.get() ? player.getGameProfile().getName() : null;
      Component message = HorrorActionBarLines.resolve(line, player, name);
      startDisplaySequence(message, false, player.getUUID(), player.getServer(), player.serverLevel().getGameTime(), random, forceGlitch);
   }

   private static void startDisplaySequence(
      Component message, boolean broadcast, UUID targetId, MinecraftServer server, long gameTime, RandomSource random, boolean forceGlitch
   ) {
      int displayTicks = (Integer)HorrorActionBarConfig.DISPLAY_TICKS.get();
      int totalSends = Math.max(1, (displayTicks + 40 - 1) / 40);
      boolean glitch = forceGlitch || random.nextDouble() < (Double)HorrorActionBarConfig.GLITCH_CHANCE.get();
      if (glitch) {
         deliver(server, glitchText(message, random), broadcast, targetId);
         int glitchTicks = 6 + random.nextInt(5);
         PENDING_REFRESHES.add(new HorrorActionBarEvents.PendingRefresh(message, broadcast, targetId, totalSends, gameTime + glitchTicks));
      } else {
         deliver(server, message, broadcast, targetId);
         if (totalSends > 1) {
            PENDING_REFRESHES.add(new HorrorActionBarEvents.PendingRefresh(message, broadcast, targetId, totalSends - 1, gameTime + 40L));
         }
      }
   }

   private static Component glitchText(Component message, RandomSource random) {
      String original = message.getString();
      String glitched = random.nextBoolean() ? new StringBuilder(original).reverse().toString() : shuffleChars(original, random);
      return Component.literal(glitched);
   }

   private static String shuffleChars(String text, RandomSource random) {
      char[] chars = text.toCharArray();

      for (int i = chars.length - 1; i > 0; i--) {
         int j = random.nextInt(i + 1);
         char temp = chars[i];
         chars[i] = chars[j];
         chars[j] = temp;
      }

      return new String(chars);
   }

   private static void processPendingRespawnNotes(MinecraftServer server, long gameTime) {
      if (!PENDING_RESPAWN_NOTE_GAME_TIME.isEmpty()) {
         List<UUID> due = new ArrayList<>();

         for (Entry<UUID, Long> entry : PENDING_RESPAWN_NOTE_GAME_TIME.entrySet()) {
            if (gameTime >= entry.getValue()) {
               due.add(entry.getKey());
            }
         }

         for (UUID id : due) {
            PENDING_RESPAWN_NOTE_GAME_TIME.remove(id);
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) {
               deliverRespawnNote(player);
            }
         }
      }
   }

   private static void deliverRespawnNote(ServerPlayer player) {
      RandomSource random = player.getRandom();
      String line = HorrorActionBarLines.selectRespawnLine(random);
      String name = HorrorActionBarConfig.USE_PLAYER_NAME.get() ? player.getGameProfile().getName() : null;
      Component message = HorrorActionBarLines.resolve(line, player, name);
      startDisplaySequence(message, false, player.getUUID(), player.getServer(), player.serverLevel().getGameTime(), random, false);
   }

   private static void processPendingRefreshes(MinecraftServer server, long gameTime) {
      if (!PENDING_REFRESHES.isEmpty()) {
         List<HorrorActionBarEvents.PendingRefresh> stillPending = new ArrayList<>(PENDING_REFRESHES.size());

         for (HorrorActionBarEvents.PendingRefresh refresh : PENDING_REFRESHES) {
            if (gameTime < refresh.nextSendGameTime) {
               stillPending.add(refresh);
            } else {
               deliver(server, refresh.message, refresh.broadcast, refresh.targetId);
               if (refresh.remainingSends > 1) {
                  stillPending.add(
                     new HorrorActionBarEvents.PendingRefresh(refresh.message, refresh.broadcast, refresh.targetId, refresh.remainingSends - 1, gameTime + 40L)
                  );
               }
            }
         }

         PENDING_REFRESHES.clear();
         PENDING_REFRESHES.addAll(stillPending);
      }
   }

   private static void deliver(MinecraftServer server, Component message, boolean broadcast, UUID targetId) {
      if (!broadcast) {
         ServerPlayer target = server.getPlayerList().getPlayer(targetId);
         if (target != null) {
            target.displayClientMessage(message, true);
         }
      } else {
         for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            player.displayClientMessage(message, true);
         }
      }
   }

   private record PendingRefresh(Component message, boolean broadcast, UUID targetId, int remainingSends, long nextSendGameTime) {
   }
}
