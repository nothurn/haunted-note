package com.horrortricks.horroractionbar;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundOpenBookPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.DropperBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

/**
 * Notes that lie in a chest the player has not opened for a while. The chest itself remembers who opened it
 * when, and the note is put in at the moment it is opened again. Nothing ever has to be searched or loaded.
 */
final class HorrorActionBarChestNotes {
   static final String NOTE_TAG = "horroractionbar_note";
   private static final String CHEST_TAG = "horroractionbar";
   private static final String OPENED_TAG = "opened";
   private static final String OPENED_DAY_TAG = "openedDay";
   private static final String LOOT_TAG = "loot";
   private static final int DAY_TICKS = 24000;
   private static final int MAX_REMEMBERED_PLAYERS = 40;
   private static final int TEASER_LENGTH = 34;
   private static final Map<UUID, ClickedChest> CLICKED = new HashMap<>();
   private static final Set<UUID> READY = new HashSet<>();

   private HorrorActionBarChestNotes() {
   }

   static boolean isEnabled() {
      return HorrorActionBarConfig.ENABLED.get() && HorrorActionBarConfig.CHEST_NOTES_ENABLED.get();
   }

   static void onPlayerLoggedIn(ServerPlayer player) {
      if (isEnabled() && HorrorActionBarHauntedBridge.isAutoTriggerAllowed()) {
         HorrorActionBarNoteData data = HorrorActionBarNoteData.get(player.getServer());
         if (data.progress(player.getUUID()).nextNote < 0L) {
            scheduleNext(player, data);
         }
      }
   }

   static void onPlayerLoggedOut(ServerPlayer player) {
      CLICKED.remove(player.getUUID());
      READY.remove(player.getUUID());
   }

   static void clearAll() {
      CLICKED.clear();
      READY.clear();
   }

   /** Used by the command: the next chest that is allowed to hold a note gets one, without any waiting. */
   static void makeReady(ServerPlayer player) {
      READY.add(player.getUUID());
   }

   /** The loot table is gone as soon as the chest is open, so it has to be noticed here. */
   static void onChestClicked(ServerPlayer player, BlockPos pos) {
      if (isEnabled() && player.serverLevel().getBlockEntity(pos) instanceof ChestBlockEntity chest) {
         boolean loot = false;
         for (ChestBlockEntity half : halves(player.serverLevel(), chest)) {
            loot |= half.getLootTable() != null;
         }
         CLICKED.put(player.getUUID(), new ClickedChest(pos.immutable(), loot, player.serverLevel().getGameTime()));
      }
   }

   static void onContainerOpened(ServerPlayer player, AbstractContainerMenu menu) {
      ClickedChest clicked = CLICKED.remove(player.getUUID());
      ServerLevel level = player.serverLevel();
      if (clicked == null || clicked.gameTime != level.getGameTime() || player.isSpectator() || player.isFakePlayer()) {
         return;
      }
      if (!(menu instanceof ChestMenu chestMenu) || !(level.getBlockEntity(clicked.pos) instanceof ChestBlockEntity chest)) {
         return;
      }
      Container container = chestMenu.getContainer();
      if (container != chest && !(container instanceof CompoundContainer both && both.contains(chest))) {
         return;
      }

      List<ChestBlockEntity> halves = halves(level, chest);
      ServerLevel overworld = level.getServer().overworld();
      long now = overworld.getGameTime();
      long today = overworld.getDayTime() / DAY_TICKS;
      LastOpened last = remember(halves, player.getUUID(), now, today, clicked.loot);
      if (!hadLoot(halves)) {
         long ticksUnopened = last.time < 0L ? -1L : now - last.time;
         // Every night slept through is a day more on the calendar, although hardly any time has passed.
         long daysUnopened = Math.max(Math.max(0L, ticksUnopened) / DAY_TICKS, last.day < 0L ? 0L : today - last.day);
         leaveNote(player, level, halves, container, ticksUnopened, daysUnopened);
      }
   }

   /** Opens a note like a book. The game can show it for any item with written pages, also without this mod. */
   static boolean read(ServerPlayer player, InteractionHand hand, ItemStack stack) {
      if (!isNote(stack)) {
         return false;
      }
      player.connection.send(new ClientboundOpenBookPacket(hand));
      player.serverLevel().playSound(null, player, SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 0.7F, 1.0F);
      return true;
   }

   static boolean isNote(ItemStack stack) {
      return stack.is(Items.PAPER)
         && stack.has(DataComponents.WRITTEN_BOOK_CONTENT)
         && stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).contains(NOTE_TAG);
   }

   /** One story note for this player. Chest and position may be null, see the command. */
   static ItemStack storyNote(ServerPlayer player, int number, Container chest, BlockPos chestPos, long daysUnopened, BlockPos camp) {
      List<Component> pages = HorrorActionBarNoteTexts.story(player, number, chest, chestPos, daysUnopened, camp);
      return signedNote(player, pages, number);
   }

   /** The note that is still lying in the barrel at the camp. It is not from the same person, so nobody signed it. */
   static ItemStack oldNote(ServerPlayer player) {
      return note(HorrorActionBarNoteTexts.oldNoteName(player), List.of(Component.literal(HorrorActionBarNoteTexts.oldNote(player))), "", 0, false);
   }

   private static ItemStack signedNote(ServerPlayer player, List<Component> pages, int number) {
      String guest = HorrorActionBarHauntedBridge.guestName(player.getServer()).orElse("");
      List<Component> signed = new ArrayList<>(pages);
      if (!guest.isEmpty()) {
         int last = signed.size() - 1;
         signed.set(last, signed.get(last).copy().append("\n\n" + guest));
      }
      return note(HorrorActionBarNoteTexts.name(player), signed, guest, number, true);
   }

   private static ItemStack note(String name, List<Component> pages, String author, int number, boolean teaser) {
      ItemStack stack = new ItemStack(Items.PAPER);
      // A named item is left alone when the recipe book looks for paper.
      stack.set(DataComponents.CUSTOM_NAME, Component.literal(name).withStyle(style -> style.withItalic(false)));
      stack.set(DataComponents.MAX_STACK_SIZE, 1);
      if (teaser) {
         Component firstWords = Component.literal(firstWords(pages.get(0).getString())).withStyle(ChatFormatting.GRAY);
         stack.set(DataComponents.LORE, new ItemLore(List.of(firstWords)));
      }
      List<Filterable<Component>> written = pages.stream().map(Filterable::passThrough).toList();
      stack.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(Filterable.passThrough(name), author, 0, written, true));
      CompoundTag tag = new CompoundTag();
      tag.putInt(NOTE_TAG, number);
      stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
      return stack;
   }

   /** What can be seen without unfolding it: the first sentence, or its beginning. */
   private static String firstWords(String text) {
      String line = text.lines().findFirst().orElse("");
      int sentence = line.indexOf(". ") + 1;
      if (sentence > 0 && sentence <= TEASER_LENGTH) {
         return line.substring(0, sentence);
      }
      if (line.length() <= TEASER_LENGTH) {
         return line;
      }
      int end = line.lastIndexOf(' ', TEASER_LENGTH);
      return line.substring(0, end > 0 ? end : TEASER_LENGTH) + " ...";
   }

   private static void leaveNote(
      ServerPlayer player, ServerLevel level, List<ChestBlockEntity> halves, Container container, long ticksUnopened, long daysUnopened
   ) {
      if (!isEnabled()) {
         return;
      }
      HorrorActionBarNoteData data = HorrorActionBarNoteData.get(level.getServer());
      HorrorActionBarNoteData.Progress progress = data.progress(player.getUUID());
      boolean ready = READY.contains(player.getUUID());
      if (!ready) {
         if (!HorrorActionBarHauntedBridge.isAutoTriggerAllowed()) {
            return;
         }
         if (progress.nextNote < 0L) {
            scheduleNext(player, data);
            return;
         }
         if (level.getServer().overworld().getGameTime() < progress.nextNote
            || ticksUnopened < 0L
            || ticksUnopened < (long) HorrorActionBarConfig.NOTE_CHEST_UNOPENED_DAYS.get() * DAY_TICKS) {
            return;
         }
      }

      int slot = freeSlot(container, player);
      if (slot < 0) {
         return;
      }
      for (ChestBlockEntity half : halves) {
         if (isAutomated(level, half.getBlockPos()) || !mayChange(player, level, half.getBlockPos())) {
            return;
         }
      }

      BlockPos pos = halves.get(0).getBlockPos();
      if (level.dimension() == Level.OVERWORLD) {
         progress.lastChest = pos;
         data.setDirty();
      }
      ItemStack note = nextNote(player, level, data, progress, container, pos, daysUnopened, ready);
      if (note.isEmpty()) {
         return;
      }
      container.setItem(slot, note);
      READY.remove(player.getUUID());
      scheduleNext(player, data);
   }

   /** Writes the next note and counts it as found. Empty if there is nothing to say right now, or nothing any more. */
   private static ItemStack nextNote(
      ServerPlayer player, ServerLevel level, HorrorActionBarNoteData data, HorrorActionBarNoteData.Progress progress,
      Container container, BlockPos pos, long daysUnopened, boolean ready
   ) {
      if (!HorrorActionBarConfig.NOTE_STORY_ENABLED.get()) {
         List<Integer> unused = new ArrayList<>();
         for (int i = 0; i < HorrorActionBarNoteTexts.looseCount(); i++) {
            if ((progress.looseUsed & 1 << i) == 0 && HorrorActionBarNoteTexts.loose(player, i, daysUnopened) != null) {
               unused.add(i);
            }
         }
         if (unused.isEmpty()) {
            return ItemStack.EMPTY;
         }
         int index = unused.get(player.getRandom().nextInt(unused.size()));
         progress.looseUsed |= 1 << index;
         return signedNote(player, HorrorActionBarNoteTexts.loose(player, index, daysUnopened), 0);
      }

      int number = progress.found + 1;
      if (number > HorrorActionBarNoteTexts.STORY_LENGTH) {
         return ItemStack.EMPTY;
      }
      if (number == HorrorActionBarNoteTexts.STORY_LENGTH) {
         if (ready) {
            HorrorActionBarCamp.searchNow(player, data, progress);
         }
         // The last note names a place, so it waits until the camp stands or there is no place for one.
         if (HorrorActionBarCamp.isSearching(progress) || progress.camp != null && level.dimension() != Level.OVERWORLD) {
            return ItemStack.EMPTY;
         }
      }
      progress.found = number;
      return storyNote(player, number, container, pos, daysUnopened, progress.camp);
   }

   private static void scheduleNext(ServerPlayer player, HorrorActionBarNoteData data) {
      int minDays = HorrorActionBarConfig.NOTE_MIN_DAYS.get();
      int maxDays = Math.max(minDays, HorrorActionBarConfig.NOTE_MAX_DAYS.get());
      int min = HorrorActionBarHauntedBridge.scaleIntervalTicks(minDays * DAY_TICKS);
      int max = HorrorActionBarHauntedBridge.scaleIntervalTicks(maxDays * DAY_TICKS);
      long now = player.getServer().overworld().getGameTime();
      data.progress(player.getUUID()).nextNote = now + HorrorActionBarEvents.randomInclusive(player.getRandom(), Math.min(min, max), Math.max(min, max));
      data.setDirty();
   }

   private static int freeSlot(Container container, ServerPlayer player) {
      List<Integer> free = new ArrayList<>();
      ItemStack paper = new ItemStack(Items.PAPER);
      for (int slot = 0; slot < container.getContainerSize(); slot++) {
         if (container.getItem(slot).isEmpty() && container.canPlaceItem(slot, paper)) {
            free.add(slot);
         }
      }
      return free.isEmpty() ? -1 : free.get(player.getRandom().nextInt(free.size()));
   }

   /** Asks the way a player placing a block would be asked, so spawn protection and land claims can refuse. */
   static boolean mayChange(ServerPlayer player, ServerLevel level, BlockPos pos) {
      return level.mayInteract(player, pos)
         && !EventHooks.onBlockPlace(player, BlockSnapshot.create(level.dimension(), level, pos), Direction.UP);
   }

   /** True if something could carry the note off, or would notice one more item in the chest. */
   static boolean isAutomated(ServerLevel level, BlockPos pos) {
      for (Direction direction : Direction.values()) {
         BlockPos next = pos.relative(direction);
         if (!level.isLoaded(next)) {
            if (level.isOutsideBuildHeight(next)) {
               continue;
            }
            return true;
         }
         BlockState state = level.getBlockState(next);
         Block block = state.getBlock();
         if (block instanceof HopperBlock || block instanceof DropperBlock || block instanceof CrafterBlock || block instanceof ComparatorBlock) {
            return true;
         }
         // Pipes and the like from other mods. Their chests and shelves next to this one are fine.
         BlockEntity entity = level.getBlockEntity(next);
         if (entity != null && !(entity instanceof Container)
            && !BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals(ResourceLocation.DEFAULT_NAMESPACE)) {
            return true;
         }
         // A comparator also reads a chest through one solid block.
         BlockPos behind = next.relative(direction);
         if (direction.getAxis().isHorizontal() && state.isRedstoneConductor(level, next)
            && (!level.isLoaded(behind) || level.getBlockState(behind).getBlock() instanceof ComparatorBlock)) {
            return true;
         }
      }
      return !level.getEntitiesOfClass(MinecartHopper.class, new AABB(pos).inflate(1.0)).isEmpty();
   }

   /** Both halves of a large chest, the clicked one first. */
   private static List<ChestBlockEntity> halves(ServerLevel level, ChestBlockEntity chest) {
      BlockState state = chest.getBlockState();
      if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
         BlockPos other = chest.getBlockPos().relative(ChestBlock.getConnectedDirection(state));
         if (level.isLoaded(other) && level.getBlockEntity(other) instanceof ChestBlockEntity second && second != chest) {
            return List.of(chest, second);
         }
      }
      return List.of(chest);
   }

   private static boolean hadLoot(List<ChestBlockEntity> halves) {
      return halves.stream().anyMatch(half -> half.getPersistentData().getCompound(CHEST_TAG).getBoolean(LOOT_TAG));
   }

   /** Notes the time and the day in the chest and returns when this player last opened it. */
   private static LastOpened remember(List<ChestBlockEntity> halves, UUID id, long now, long today, boolean loot) {
      long lastTime = -1L;
      long lastDay = -1L;
      String key = id.toString();
      for (ChestBlockEntity half : halves) {
         CompoundTag memory = half.getPersistentData().getCompound(CHEST_TAG);
         CompoundTag opened = memory.getCompound(OPENED_TAG);
         CompoundTag openedDay = memory.getCompound(OPENED_DAY_TAG);
         if (opened.contains(key)) {
            lastTime = Math.max(lastTime, opened.getLong(key));
         }
         if (openedDay.contains(key)) {
            lastDay = Math.max(lastDay, openedDay.getLong(key));
         }
         opened.putLong(key, now);
         openedDay.putLong(key, today);
         if (opened.size() > MAX_REMEMBERED_PLAYERS) {
            opened.getAllKeys().stream().min((a, b) -> Long.compare(opened.getLong(a), opened.getLong(b))).ifPresent(oldest -> {
               opened.remove(oldest);
               openedDay.remove(oldest);
            });
         }
         memory.put(OPENED_TAG, opened);
         memory.put(OPENED_DAY_TAG, openedDay);
         if (loot) {
            memory.putBoolean(LOOT_TAG, true);
         }
         half.getPersistentData().put(CHEST_TAG, memory);
         half.getLevel().blockEntityChanged(half.getBlockPos());
      }
      return new LastOpened(lastTime, lastDay);
   }

   /** Game time and day of the world, -1 if this player has never opened the chest. */
   private record LastOpened(long time, long day) {
   }

   private record ClickedChest(BlockPos pos, boolean loot, long gameTime) {
   }
}
