package com.horrortricks.horroractionbar;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerRespawnEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerWakeUpEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent.Post;
import org.slf4j.Logger;

@EventBusSubscriber(modid = "horroractionbar")
public final class HorrorActionBarEvents {
   private static final int DEBUG_COMMAND_PERMISSION_LEVEL = 2;
   private static final int REFRESH_INTERVAL_TICKS = 40;
   private static final int SLIP_BEAT_DELAY_TICKS = 28; // 1.4 seconds before Beat 2 correction!
   private static final Logger LOGGER = LogUtils.getLogger();
   private static final Map<UUID, Long> NEXT_PLAYER_GAME_TIME = new HashMap<>();
   private static final Map<UUID, Long> PENDING_RESPAWN_NOTE_GAME_TIME = new HashMap<>();
   private static final List<PendingRefresh> PENDING_REFRESHES = new ArrayList<>();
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

   private static long overworldGameTime(MinecraftServer server) {
      return server.overworld().getGameTime();
   }

   @SubscribeEvent
   public static void onLevelTick(Post event) {
      if (!(event.getLevel() instanceof ServerLevel level)) {
         return;
      }
      long levelTime = level.getGameTime();
      for (ServerPlayer player : level.players()) {
         HorrorActionBarSituations.trackPlayer(player, levelTime);
      }

      if (level.dimension() != Level.OVERWORLD) {
         return;
      }

      MinecraftServer server = level.getServer();
      long overworldTime = level.getGameTime();
      processPendingRefreshes(server, overworldTime);
      processPendingRespawnNotes(server, overworldTime);

      if (HorrorActionBarConfig.ENABLED.get() && HorrorActionBarHauntedBridge.isAutoTriggerAllowed()) {
         if (HorrorActionBarConfig.BROADCAST_TO_ALL.get()) {
            processBroadcastTimer(level, overworldTime);
         } else {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
               processPlayerTimer(player, overworldTime);
            }
         }
         HorrorActionBarCamp.tick(server, overworldTime);
      }
   }

   @SubscribeEvent
   public static void onPlayerLoggedIn(PlayerLoggedInEvent event) {
      if (event.getEntity() instanceof ServerPlayer player) {
         HorrorActionBarSituations.onPlayerLoggedIn(player, player.serverLevel().getGameTime());
         HorrorActionBarChestNotes.onPlayerLoggedIn(player);
      }
   }

   @SubscribeEvent
   public static void onPlayerLoggedOut(PlayerLoggedOutEvent event) {
      NEXT_PLAYER_GAME_TIME.remove(event.getEntity().getUUID());
      PENDING_RESPAWN_NOTE_GAME_TIME.remove(event.getEntity().getUUID());
      if (event.getEntity() instanceof ServerPlayer player) {
         HorrorActionBarSituations.onPlayerLoggedOut(player);
         HorrorActionBarChestNotes.onPlayerLoggedOut(player);
      }
   }

   @SubscribeEvent
   public static void onPlayerRespawn(PlayerRespawnEvent event) {
      if (!event.isEndConquered() && event.getEntity() instanceof ServerPlayer player) {
         if (HorrorActionBarConfig.ENABLED.get() && HorrorActionBarConfig.RESPAWN_TRIGGER_ENABLED.get()) {
            RandomSource random = player.getRandom();
            int delay = 20 + random.nextInt(41);
            PENDING_RESPAWN_NOTE_GAME_TIME.put(player.getUUID(), overworldGameTime(player.getServer()) + delay);
         }
      }
   }

   @SubscribeEvent
   public static void onPlayerWakeUp(PlayerWakeUpEvent event) {
      if (event.getEntity() instanceof ServerPlayer player) {
         HorrorActionBarSituations.markWokeUp(player, player.serverLevel().getGameTime());
      }
   }

   @SubscribeEvent
   public static void onPlayerOpenContainer(PlayerContainerEvent.Open event) {
      if (event.getEntity() instanceof ServerPlayer player) {
         ServerLevel level = player.serverLevel();
         if (level.isNight() || level.getMaxLocalRawBrightness(player.blockPosition()) <= 8) {
            HorrorActionBarSituations.markContainerOpenedInDark(player, level.getGameTime());
         }
         HorrorActionBarChestNotes.onContainerOpened(player, event.getContainer());
      }
   }

   @SubscribeEvent
   public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
      if (event.getEntity() instanceof ServerPlayer player) {
         HorrorActionBarChestNotes.onChestClicked(player, event.getPos());
      }
   }

   @SubscribeEvent
   public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
      if (event.getEntity() instanceof ServerPlayer player && HorrorActionBarChestNotes.read(player, event.getHand(), event.getItemStack())) {
         event.setCancellationResult(InteractionResult.CONSUME);
         event.setCanceled(true);
      }
   }

   @SubscribeEvent
   public static void onServerStopped(ServerStoppedEvent event) {
      NEXT_PLAYER_GAME_TIME.clear();
      PENDING_RESPAWN_NOTE_GAME_TIME.clear();
      PENDING_REFRESHES.clear();
      HorrorActionBarSituations.clearAll();
      HorrorActionBarChestNotes.clearAll();
      nextBroadcastGameTime = null;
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
         Commands.literal("horroractionbar")
            .requires(source -> source.hasPermission(DEBUG_COMMAND_PERMISSION_LEVEL))
            .then(
               Commands.literal("trigger")
                  .executes(ctx -> triggerNow(ctx.getSource(), null))
                  .then(
                     Commands.literal("stateaware")
                        .executes(ctx -> triggerStateAware(ctx.getSource(), null, null))
                        .then(
                           Commands.argument("category", StringArgumentType.word())
                              .suggests(CATEGORY_SUGGESTIONS)
                              .executes(ctx -> triggerStateAware(ctx.getSource(), StringArgumentType.getString(ctx, "category"), null))
                              .then(
                                 Commands.argument("targets", EntityArgument.players())
                                    .executes(ctx -> triggerStateAware(
                                       ctx.getSource(),
                                       StringArgumentType.getString(ctx, "category"),
                                       EntityArgument.getPlayers(ctx, "targets")
                                    ))
                              )
                        )
                  )
                  .then(
                     Commands.literal("respawn")
                        .executes(ctx -> triggerRespawn(ctx.getSource(), null))
                        .then(
                           Commands.argument("targets", EntityArgument.players())
                              .executes(ctx -> triggerRespawn(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets")))
                        )
                  )
                  .then(
                     Commands.literal("glitch")
                        .executes(ctx -> triggerGlitch(ctx.getSource(), null))
                        .then(
                           Commands.argument("targets", EntityArgument.players())
                              .executes(ctx -> triggerGlitch(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets")))
                        )
                  )
                  .then(
                     Commands.literal("slip")
                        .executes(ctx -> triggerSlip(ctx.getSource(), null))
                        .then(
                           Commands.argument("targets", EntityArgument.players())
                              .executes(ctx -> triggerSlip(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets")))
                        )
                  )
                  .then(
                     Commands.literal("note")
                        .executes(ctx -> triggerChestNote(ctx.getSource(), null))
                        .then(
                           Commands.argument("targets", EntityArgument.players())
                              .executes(ctx -> triggerChestNote(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets")))
                        )
                  )
                  .then(
                     Commands.literal("camp")
                        .executes(ctx -> triggerCamp(ctx.getSource(), null))
                        .then(
                           Commands.argument("targets", EntityArgument.players())
                              .executes(ctx -> triggerCamp(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets")))
                        )
                  )
                  .then(
                     Commands.argument("targets", EntityArgument.players())
                        .executes(ctx -> triggerNow(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets")))
                  )
            )
            .then(
               Commands.literal("story")
                  .then(
                     Commands.literal("status")
                        .executes(ctx -> storyStatus(ctx.getSource(), null))
                        .then(
                           Commands.argument("targets", EntityArgument.players())
                              .executes(ctx -> storyStatus(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets")))
                        )
                  )
                  .then(
                     Commands.literal("reset")
                        .executes(ctx -> storyReset(ctx.getSource(), null))
                        .then(
                           Commands.argument("targets", EntityArgument.players())
                              .executes(ctx -> storyReset(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets")))
                        )
                  )
                  .then(
                     Commands.literal("set")
                        .then(
                           Commands.argument("found", IntegerArgumentType.integer(0, HorrorActionBarNoteTexts.STORY_LENGTH))
                              .executes(ctx -> storySet(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "found"), null))
                              .then(
                                 Commands.argument("targets", EntityArgument.players())
                                    .executes(ctx -> storySet(
                                       ctx.getSource(), IntegerArgumentType.getInteger(ctx, "found"), EntityArgument.getPlayers(ctx, "targets")
                                    ))
                              )
                        )
                  )
                  .then(
                     Commands.literal("give")
                        .then(
                           Commands.argument("number", IntegerArgumentType.integer(1, HorrorActionBarNoteTexts.STORY_LENGTH))
                              .executes(ctx -> storyGive(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "number"), null))
                              .then(
                                 Commands.argument("targets", EntityArgument.players())
                                    .executes(ctx -> storyGive(
                                       ctx.getSource(), IntegerArgumentType.getInteger(ctx, "number"), EntityArgument.getPlayers(ctx, "targets")
                                    ))
                              )
                        )
                  )
            )
      );
   }

   private static int triggerNow(CommandSourceStack source, Collection<ServerPlayer> explicitTargets) {
      MinecraftServer server = source.getServer();
      long now = overworldGameTime(server);
      RandomSource random = server.overworld().getRandom();

      if (explicitTargets != null) {
         if (explicitTargets.isEmpty()) {
            source.sendFailure(Component.literal("No matching target players found."));
            return 0;
         }
         for (ServerPlayer player : explicitTargets) {
            beginPlayerDisplay(player, random, false);
            scheduleNextPlayer(player.getUUID(), now, random);
         }
         source.sendSuccess(
            () -> Component.literal("Sent action bar note to " + explicitTargets.size() + " player(s)."),
            true
         );
         return explicitTargets.size();
      }

      if (HorrorActionBarConfig.BROADCAST_TO_ALL.get()) {
         beginBroadcastDisplay(server, now, random);
         scheduleNextBroadcast(now, random);
         int count = server.getPlayerList().getPlayers().size();
         source.sendSuccess(() -> Component.literal("Sent broadcast action bar note to " + count + " player(s)."), true);
         return Math.max(1, count);
      }

      ServerPlayer executor = tryGetExecutor(source);
      if (executor != null) {
         beginPlayerDisplay(executor, random, false);
         scheduleNextPlayer(executor.getUUID(), now, random);
         source.sendSuccess(() -> Component.literal("Sent action bar note to " + executor.getGameProfile().getName() + "."), true);
         return 1;
      }

      List<ServerPlayer> players = server.getPlayerList().getPlayers();
      for (ServerPlayer player : players) {
         beginPlayerDisplay(player, random, false);
         scheduleNextPlayer(player.getUUID(), now, random);
      }
      source.sendSuccess(() -> Component.literal("Sent action bar note to " + players.size() + " player(s)."), true);
      return players.size();
   }

   private static int triggerStateAware(CommandSourceStack source, String categoryKey, Collection<ServerPlayer> explicitTargets) {
      Collection<ServerPlayer> targets = resolveTargets(source, explicitTargets);
      if (targets.isEmpty()) {
         source.sendFailure(Component.literal("No target player found for state-aware note."));
         return 0;
      }

      HorrorActionBarCategory forcedCategory = null;
      if (categoryKey != null) {
         forcedCategory = HorrorActionBarCategory.byKey(categoryKey);
         if (forcedCategory == null || !forcedCategory.debugSelectable()) {
            source.sendFailure(
               Component.literal(
                  "Unknown category '" + categoryKey + "'. Valid categories: " + selectableCategoryKeys()
                     + " (for respawn lines use: /horroractionbar trigger respawn)"
               )
            );
            return 0;
         }
      }

      MinecraftServer server = source.getServer();
      long now = overworldGameTime(server);
      for (ServerPlayer target : targets) {
         RandomSource random = target.getRandom();
         String line = forcedCategory == null
            ? HorrorActionBarLines.selectLine(random, EnumSet.of(HorrorActionBarCategory.DEEP, HorrorActionBarCategory.DEEP_NIGHT))
            : HorrorActionBarLines.selectLineFromCategory(random, forcedCategory);
         String name = HorrorActionBarConfig.USE_PLAYER_NAME.get() ? target.getGameProfile().getName() : null;
         Component message = HorrorActionBarLines.resolve(line, target, name);
         startDisplaySequence(message, false, target.getUUID(), server, now, random, false);
      }

      String desc = forcedCategory == null ? "deep/deep_night" : forcedCategory.key();
      source.sendSuccess(
         () -> Component.literal("Sent state-aware note (" + desc + ") to " + targets.size() + " player(s)."),
         true
      );
      return targets.size();
   }

   private static int triggerRespawn(CommandSourceStack source, Collection<ServerPlayer> explicitTargets) {
      Collection<ServerPlayer> targets = resolveTargets(source, explicitTargets);
      if (targets.isEmpty()) {
         source.sendFailure(Component.literal("No target player found for respawn note."));
         return 0;
      }
      for (ServerPlayer target : targets) {
         deliverRespawnNote(target);
      }
      source.sendSuccess(
         () -> Component.literal("Sent respawn note to " + targets.size() + " player(s)."),
         true
      );
      return targets.size();
   }

   private static int triggerGlitch(CommandSourceStack source, Collection<ServerPlayer> explicitTargets) {
      Collection<ServerPlayer> targets = resolveTargets(source, explicitTargets);
      if (targets.isEmpty()) {
         source.sendFailure(Component.literal("No target player found for glitched note."));
         return 0;
      }
      long now = overworldGameTime(source.getServer());
      for (ServerPlayer target : targets) {
         RandomSource random = target.getRandom();
         beginPlayerDisplay(target, random, true);
         scheduleNextPlayer(target.getUUID(), now, random);
      }
      source.sendSuccess(
         () -> Component.literal("Sent glitched action bar note to " + targets.size() + " player(s)."),
         true
      );
      return targets.size();
   }

   private static int triggerSlip(CommandSourceStack source, Collection<ServerPlayer> explicitTargets) {
      Collection<ServerPlayer> targets = resolveTargets(source, explicitTargets);
      if (targets.isEmpty()) {
         source.sendFailure(Component.literal("No target player found for 2-beat slip note."));
         return 0;
      }
      MinecraftServer server = source.getServer();
      long now = overworldGameTime(server);
      for (ServerPlayer target : targets) {
         startSlipDisplay(target, false, target.getUUID(), server, now, target.getRandom());
         scheduleNextPlayer(target.getUUID(), now, target.getRandom());
      }
      source.sendSuccess(
         () -> Component.literal("Sent 2-beat correction slip note to " + targets.size() + " player(s)."),
         true
      );
      return targets.size();
   }

   private static int triggerChestNote(CommandSourceStack source, Collection<ServerPlayer> explicitTargets) {
      if (!HorrorActionBarChestNotes.isEnabled()) {
         source.sendFailure(Component.literal("Notes in chests are switched off in the config (enabled, chestNotesEnabled)."));
         return 0;
      }
      int count = 0;
      for (ServerPlayer target : resolveTargets(source, explicitTargets)) {
         String name = target.getGameProfile().getName();
         int found = HorrorActionBarNoteData.get(source.getServer()).progress(target.getUUID()).found;
         if (HorrorActionBarConfig.NOTE_STORY_ENABLED.get() && found >= HorrorActionBarNoteTexts.STORY_LENGTH) {
            source.sendFailure(Component.literal(name + " already has the last note. Start over with: /horroractionbar story reset"));
            continue;
         }
         HorrorActionBarChestNotes.makeReady(target);
         source.sendSuccess(() -> Component.literal("The next suitable chest " + name + " opens will hold a note."), true);
         count++;
      }
      return count;
   }

   private static int triggerCamp(CommandSourceStack source, Collection<ServerPlayer> explicitTargets) {
      int count = 0;
      for (ServerPlayer target : resolveTargets(source, explicitTargets)) {
         String name = target.getGameProfile().getName();
         BlockPos pos = HorrorActionBarCamp.buildNear(target, 12, 48);
         if (pos == null) {
            source.sendFailure(Component.literal("No flat, untouched spot for a camp near " + name + "."));
         } else {
            source.sendSuccess(() -> Component.literal("Abandoned camp for " + name + " stands at " + pos.toShortString() + "."), true);
            count++;
         }
      }
      return count;
   }

   private static int storyStatus(CommandSourceStack source, Collection<ServerPlayer> explicitTargets) {
      Collection<ServerPlayer> targets = resolveTargets(source, explicitTargets);
      for (ServerPlayer target : targets) {
         HorrorActionBarNoteData.Progress progress = HorrorActionBarNoteData.get(source.getServer()).progress(target.getUUID());
         long minutes = Math.max(0L, progress.nextNote - overworldGameTime(source.getServer())) / 1200L;
         String next = progress.found >= HorrorActionBarNoteTexts.STORY_LENGTH ? "story finished" : "next note in " + minutes + " min at the earliest";
         String camp = progress.camp != null ? "camp at " + progress.camp.toShortString() : "no camp yet";
         source.sendSuccess(
            () -> Component.literal(
               target.getGameProfile().getName() + ": " + progress.found + " of " + HorrorActionBarNoteTexts.STORY_LENGTH + " notes, " + next + ", " + camp + "."
            ),
            false
         );
      }
      return targets.size();
   }

   private static int storyReset(CommandSourceStack source, Collection<ServerPlayer> explicitTargets) {
      Collection<ServerPlayer> targets = resolveTargets(source, explicitTargets);
      for (ServerPlayer target : targets) {
         HorrorActionBarNoteData.get(source.getServer()).reset(target.getUUID());
         HorrorActionBarChestNotes.onPlayerLoggedIn(target);
      }
      source.sendSuccess(() -> Component.literal("The story starts over for " + targets.size() + " player(s)."), true);
      return targets.size();
   }

   private static int storySet(CommandSourceStack source, int found, Collection<ServerPlayer> explicitTargets) {
      Collection<ServerPlayer> targets = resolveTargets(source, explicitTargets);
      HorrorActionBarNoteData data = HorrorActionBarNoteData.get(source.getServer());
      for (ServerPlayer target : targets) {
         data.progress(target.getUUID()).found = found;
         data.progress(target.getUUID()).campTries = 0;
         data.setDirty();
      }
      source.sendSuccess(() -> Component.literal("Set the story to " + found + " found note(s) for " + targets.size() + " player(s)."), true);
      return targets.size();
   }

   private static int storyGive(CommandSourceStack source, int number, Collection<ServerPlayer> explicitTargets) {
      int count = 0;
      for (ServerPlayer target : resolveTargets(source, explicitTargets)) {
         BlockPos camp = HorrorActionBarNoteData.get(source.getServer()).progress(target.getUUID()).camp;
         if (target.getInventory().add(HorrorActionBarChestNotes.storyNote(target, number, null, null, 0L, camp))) {
            count++;
         } else {
            source.sendFailure(Component.literal(target.getGameProfile().getName() + " has no free slot."));
         }
      }
      int given = count;
      if (given > 0) {
         source.sendSuccess(() -> Component.literal("Gave note " + number + " to " + given + " player(s). Hold it and right-click to read."), true);
      }
      return given;
   }

   private static Collection<ServerPlayer> resolveTargets(CommandSourceStack source, Collection<ServerPlayer> explicitTargets) {
      if (explicitTargets != null) {
         return explicitTargets;
      }
      ServerPlayer executor = tryGetExecutor(source);
      if (executor != null) {
         return List.of(executor);
      }
      return source.getServer().getPlayerList().getPlayers();
   }

   private static ServerPlayer tryGetExecutor(CommandSourceStack source) {
      try {
         return source.getPlayerOrException();
      } catch (CommandSyntaxException e) {
         return null;
      }
   }

   private static void processBroadcastTimer(ServerLevel level, long overworldTime) {
      if (nextBroadcastGameTime == null) {
         scheduleNextBroadcast(overworldTime, level.getRandom());
      } else if (overworldTime >= nextBroadcastGameTime) {
         beginBroadcastDisplay(level.getServer(), overworldTime, level.getRandom());
         scheduleNextBroadcast(overworldTime, level.getRandom());
      }
   }

   private static void scheduleNextBroadcast(long overworldTime, RandomSource random) {
      int delay = rollDelay(random);
      nextBroadcastGameTime = delay == Integer.MAX_VALUE ? null : overworldTime + delay;
   }

   private static void processPlayerTimer(ServerPlayer player, long overworldTime) {
      UUID id = player.getUUID();
      Long next = NEXT_PLAYER_GAME_TIME.get(id);
      if (next == null) {
         scheduleNextPlayer(id, overworldTime, player.getRandom());
      } else if (overworldTime >= next) {
         beginPlayerDisplay(player, player.getRandom(), false);
         scheduleNextPlayer(id, overworldTime, player.getRandom());
      }
   }

   private static void scheduleNextPlayer(UUID id, long overworldTime, RandomSource random) {
      int delay = rollDelay(random);
      if (delay != Integer.MAX_VALUE) {
         NEXT_PLAYER_GAME_TIME.put(id, overworldTime + delay);
      }
   }

   private static int rollDelay(RandomSource random) {
      int min = HorrorActionBarHauntedBridge.scaleIntervalTicks(HorrorActionBarConfig.MIN_INTERVAL_TICKS.get());
      int max = HorrorActionBarHauntedBridge.scaleIntervalTicks(
         Math.max(HorrorActionBarConfig.MIN_INTERVAL_TICKS.get(), HorrorActionBarConfig.MAX_INTERVAL_TICKS.get())
      );
      if (min == Integer.MAX_VALUE || max == Integer.MAX_VALUE) {
         return Integer.MAX_VALUE;
      }
      int lo = Math.min(min, max);
      int hi = Math.max(min, max);
      return randomInclusive(random, lo, hi);
   }

   static int randomInclusive(RandomSource random, int min, int max) {
      long range = (long) max - min + 1L;
      return min + (int) Math.floorMod(random.nextLong(), range);
   }

   private static void beginBroadcastDisplay(MinecraftServer server, long overworldTime, RandomSource random) {
      List<ServerPlayer> players = server.getPlayerList().getPlayers();
      EnumSet<HorrorActionBarCategory> matched = EnumSet.noneOf(HorrorActionBarCategory.class);
      String name = null;
      ServerPlayer contextPlayer = null;
      if (!players.isEmpty()) {
         ServerPlayer referencePlayer = players.get(random.nextInt(players.size()));
         contextPlayer = referencePlayer;
         matched = HorrorActionBarSituations.matchingCategories(
            referencePlayer.serverLevel(), referencePlayer, referencePlayer.serverLevel().getGameTime()
         );
         if (HorrorActionBarConfig.USE_PLAYER_NAME.get()) {
            name = referencePlayer.getGameProfile().getName();
         }
      }

      if (shouldPlaySlip(random)) {
         startSlipDisplay(contextPlayer, true, null, server, overworldTime, random);
         return;
      }
      String line = HorrorActionBarLines.selectLine(random, matched);
      Component message = HorrorActionBarLines.resolve(line, contextPlayer, name);
      startDisplaySequence(message, true, null, server, overworldTime, random, false);
   }

   private static void beginPlayerDisplay(ServerPlayer player, RandomSource random, boolean forceGlitch) {
      MinecraftServer server = player.getServer();
      if (!forceGlitch && shouldPlaySlip(random)) {
         startSlipDisplay(player, false, player.getUUID(), server, overworldGameTime(server), random);
         return;
      }
      EnumSet<HorrorActionBarCategory> matched = HorrorActionBarSituations.matchingCategories(
         player.serverLevel(), player, player.serverLevel().getGameTime()
      );
      String line = HorrorActionBarLines.selectLine(random, matched);
      String name = HorrorActionBarConfig.USE_PLAYER_NAME.get() ? player.getGameProfile().getName() : null;
      Component message = HorrorActionBarLines.resolve(line, player, name);
      startDisplaySequence(message, false, player.getUUID(), server, overworldGameTime(server), random, forceGlitch);
   }

   private static boolean shouldPlaySlip(RandomSource random) {
      return HorrorActionBarConfig.TWO_BEAT_SLIP_ENABLED.get()
         && random.nextDouble() < HorrorActionBarConfig.TWO_BEAT_SLIP_CHANCE.get();
   }

   /** A new message replaces the old one for everybody who sees it. Otherwise both would take turns on screen. */
   private static void replaceOldMessages(MinecraftServer server, boolean broadcast, UUID targetId) {
      if (broadcast) {
         PENDING_REFRESHES.clear();
         return;
      }
      List<PendingRefresh> kept = new ArrayList<>();
      for (PendingRefresh refresh : PENDING_REFRESHES) {
         if (!refresh.broadcast) {
            if (!refresh.targetId.equals(targetId)) {
               kept.add(refresh);
            }
            continue;
         }
         // A message for all players goes on for everybody else, also for players who join in the meantime.
         Set<UUID> except = new HashSet<>(refresh.except);
         except.add(targetId);
         kept.add(new PendingRefresh(refresh.message, true, null, except, refresh.remainingSends, refresh.nextSendGameTime));
      }
      PENDING_REFRESHES.clear();
      PENDING_REFRESHES.addAll(kept);
   }

   private static void startSlipDisplay(
      ServerPlayer contextPlayer, boolean broadcast, UUID targetId, MinecraftServer server, long overworldTime, RandomSource random
   ) {
      String[] pair = HorrorActionBarLines.selectSlipPair(random);
      String name = (HorrorActionBarConfig.USE_PLAYER_NAME.get() && contextPlayer != null)
         ? contextPlayer.getGameProfile().getName()
         : null;
      Component beat1 = HorrorActionBarLines.resolve(pair[0], contextPlayer, name);
      Component beat2 = HorrorActionBarLines.resolve(pair[1], contextPlayer, name);
      replaceOldMessages(server, broadcast, targetId);
      deliver(server, beat1, broadcast, targetId, Set.of());
      int displayTicks = HorrorActionBarConfig.DISPLAY_TICKS.get();
      int remainingSends = Math.max(1, (displayTicks - SLIP_BEAT_DELAY_TICKS + REFRESH_INTERVAL_TICKS - 1) / REFRESH_INTERVAL_TICKS);
      PENDING_REFRESHES.add(new PendingRefresh(beat2, broadcast, targetId, Set.of(), remainingSends, overworldTime + SLIP_BEAT_DELAY_TICKS));
   }

   private static void startDisplaySequence(
      Component message, boolean broadcast, UUID targetId, MinecraftServer server, long overworldTime, RandomSource random, boolean forceGlitch
   ) {
      int displayTicks = HorrorActionBarConfig.DISPLAY_TICKS.get();
      int totalSends = Math.max(1, (displayTicks + REFRESH_INTERVAL_TICKS - 1) / REFRESH_INTERVAL_TICKS);
      replaceOldMessages(server, broadcast, targetId);
      boolean glitch = forceGlitch || random.nextDouble() < HorrorActionBarConfig.GLITCH_CHANCE.get();
      if (glitch) {
         deliver(server, glitchText(message, random), broadcast, targetId, Set.of());
         int glitchTicks = 6 + random.nextInt(5);
         PENDING_REFRESHES.add(new PendingRefresh(message, broadcast, targetId, Set.of(), totalSends, overworldTime + glitchTicks));
      } else {
         deliver(server, message, broadcast, targetId, Set.of());
         if (totalSends > 1) {
            PENDING_REFRESHES.add(new PendingRefresh(message, broadcast, targetId, Set.of(), totalSends - 1, overworldTime + REFRESH_INTERVAL_TICKS));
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

   private static void processPendingRespawnNotes(MinecraftServer server, long overworldTime) {
      if (!PENDING_RESPAWN_NOTE_GAME_TIME.isEmpty()) {
         List<UUID> due = new ArrayList<>();
         for (Entry<UUID, Long> entry : PENDING_RESPAWN_NOTE_GAME_TIME.entrySet()) {
            if (overworldTime >= entry.getValue()) {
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
      MinecraftServer server = player.getServer();
      startDisplaySequence(message, false, player.getUUID(), server, overworldGameTime(server), random, false);
   }

   private static void processPendingRefreshes(MinecraftServer server, long overworldTime) {
      if (!PENDING_REFRESHES.isEmpty()) {
         List<PendingRefresh> stillPending = new ArrayList<>(PENDING_REFRESHES.size());
         for (PendingRefresh refresh : PENDING_REFRESHES) {
            if (overworldTime < refresh.nextSendGameTime) {
               stillPending.add(refresh);
            } else {
               deliver(server, refresh.message, refresh.broadcast, refresh.targetId, refresh.except);
               if (refresh.remainingSends > 1) {
                  stillPending.add(
                     new PendingRefresh(refresh.message, refresh.broadcast, refresh.targetId, refresh.except, refresh.remainingSends - 1, overworldTime + REFRESH_INTERVAL_TICKS)
                  );
               }
            }
         }
         PENDING_REFRESHES.clear();
         PENDING_REFRESHES.addAll(stillPending);
      }
   }

   private static void deliver(MinecraftServer server, Component message, boolean broadcast, UUID targetId, Set<UUID> except) {
      if (!broadcast) {
         ServerPlayer target = server.getPlayerList().getPlayer(targetId);
         if (target != null) {
            target.displayClientMessage(message, true);
         }
      } else {
         for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!except.contains(player.getUUID())) {
               player.displayClientMessage(message, true);
            }
         }
      }
   }

   private record PendingRefresh(
      Component message, boolean broadcast, UUID targetId, Set<UUID> except, int remainingSends, long nextSendGameTime
   ) {
   }
}
