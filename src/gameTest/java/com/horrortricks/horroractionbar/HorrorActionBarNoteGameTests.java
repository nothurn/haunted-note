package com.horrortricks.horroractionbar;

import com.horrortricks.phantomjoin.PhantomJoinGuest;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundOpenBookPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.stats.Stats;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.entity.player.StackedContents;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * Every test does all of its work inside one tick, so the settings and the world time it changes never reach
 * another test.
 */
@GameTestHolder(HorrorActionBarMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HorrorActionBarNoteGameTests {
   private static final long DAY = 24000L;
   private static final long START = 1_000_000L;
   private static final int GROUND = -60;

   private HorrorActionBarNoteGameTests() {
   }

   // ------------------------------------------------------------------------------------------------ notes in chests

   @GameTest(template = "empty")
   public static void noteNeedsTimeAndALongClosedChest(GameTestHelper helper) {
      run(helper, test -> {
         ServerPlayer player = test.player("waits", "en_us");
         HorrorActionBarNoteData.Progress progress = test.data.progress(player.getUUID());
         long wait = progress.nextNote - START;
         test.check(wait >= 3 * DAY && wait <= 6 * DAY, "first note is rolled for day 3 to 6, was " + wait);
         BlockPos a = test.chest(0, 0);
         BlockPos b = test.chest(2, 0);
         BlockPos c = test.chest(4, 0);
         BlockPos untouched = test.chest(0, 4);
         test.container(a).setItem(5, new ItemStack(Items.COBBLESTONE, 64));

         test.check(test.open(player, a).isEmpty(), "a chest opened for the first time holds no note");
         test.open(player, b);
         test.open(player, c);
         test.day(1);
         test.check(test.open(player, b).isEmpty(), "no note before the time is up");
         test.day(7);
         test.check(test.open(player, untouched).isEmpty(), "no note in a chest that was never opened before");
         test.check(!test.open(player, a).isEmpty(), "note in the chest that was closed for a week");
         test.check(numbers(test.container(a)).equals(List.of(1)), "it is the first one: " + numbers(test.container(a)));
         test.check(test.container(a).getItem(5).getCount() == 64, "nothing else in the chest changed");
         test.check(test.open(player, c).isEmpty(), "the next chest right after it stays empty");
         wait = progress.nextNote - START - 7 * DAY;
         test.check(wait >= 3 * DAY && wait <= 6 * DAY, "the next one is rolled the same way, was " + wait);
         progress.nextNote = START + 10 * DAY;
         test.day(9.5);
         test.open(player, b);
         test.day(10.5);
         test.check(test.open(player, b).isEmpty(), "no note in a chest opened yesterday");
         test.check(!test.open(player, c).isEmpty() && numbers(test.container(c)).equals(List.of(2)), "the second note is in the other one");
      });
   }

   @GameTest(template = "empty")
   public static void noteStaysOutOfUnsuitableChests(GameTestHelper helper) {
      run(helper, test -> {
         ServerPlayer player = test.player("careful", "en_us");
         refused(test, player, "loot table", pos -> {
            ChestBlockEntity chest = (ChestBlockEntity) test.level.getBlockEntity(pos);
            chest.setLootTable(BuiltInLootTables.SIMPLE_DUNGEON, 1L);
         });
         refused(test, player, "hopper below", pos -> test.level.setBlock(pos.below(), Blocks.HOPPER.defaultBlockState(), 3));
         refused(test, player, "hopper cart below", pos -> {
            MinecartHopper cart = EntityType.HOPPER_MINECART.create(test.level);
            cart.setPos(Vec3.atBottomCenterOf(pos.below()));
            test.level.addFreshEntity(cart);
         });
         refused(test, player, "comparator", pos -> test.level.setBlock(pos.west(), Blocks.COMPARATOR.defaultBlockState(), 18));
         refused(test, player, "comparator behind a block", pos -> {
            test.level.setBlock(pos.west(), Blocks.STONE.defaultBlockState(), 18);
            test.level.setBlock(pos.west(2), Blocks.COMPARATOR.defaultBlockState(), 18);
         });
         refused(test, player, "no free slot", pos -> {
            for (int slot = 0; slot < 27; slot++) {
               test.container(pos).setItem(slot, new ItemStack(Items.DIRT, slot + 1));
            }
         });
         Consumer<BlockEvent.EntityPlaceEvent> claim = event -> event.setCanceled(true);
         NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent.class, claim);
         try {
            refused(test, player, "protected land", pos -> {
            });
         } finally {
            NeoForge.EVENT_BUS.unregister(claim);
         }
         BlockPos plain = test.chest(2, 2);
         test.day(100);
         test.open(player, plain);
         test.day(110);
         test.check(!test.open(player, plain).isEmpty(), "cross-check: an ordinary chest gets the note");
      });
   }

   private static void refused(TestRun test, ServerPlayer player, String what, Consumer<BlockPos> setup) {
      test.clear();
      HorrorActionBarNoteData.Progress progress = test.data.progress(player.getUUID());
      progress.found = 0;
      progress.nextNote = START;
      BlockPos pos = test.chest(2, 2);
      setup.accept(pos);
      test.day(20);
      test.open(player, pos);
      test.day(30);
      List<ItemStack> before = copy(test.container(pos));
      test.check(test.open(player, pos).isEmpty(), "no note with: " + what);
      test.check(ItemStack.listMatches(before, copy(test.container(pos))), "contents stay as they are with: " + what);
      test.check(progress.found == 0, "it does not use up a note with: " + what);
      test.clear();
   }

   @GameTest(template = "empty")
   public static void largeChestCountsAsOne(GameTestHelper helper) {
      run(helper, test -> {
         ServerPlayer player = test.player("large", "en_us");
         BlockPos left = test.at(1, 1);
         BlockState chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH);
         test.level.setBlock(left, chest.setValue(ChestBlock.TYPE, ChestType.LEFT), 18);
         BlockPos right = left.relative(ChestBlock.getConnectedDirection(test.level.getBlockState(left)));
         test.level.setBlock(right, chest.setValue(ChestBlock.TYPE, ChestType.RIGHT), 18);
         test.open(player, left);
         test.data.progress(player.getUUID()).nextNote = START + 3 * DAY;
         test.day(2.5);
         test.open(player, right);
         test.day(3.5);
         test.check(test.open(player, left).isEmpty(), "the other half was opened yesterday");
         test.day(14);
         for (int slot = 0; slot < 27; slot++) {
            test.container(left).setItem(slot, new ItemStack(Items.DIRT));
         }
         test.check(!test.open(player, left).isEmpty() && numbers(test.container(right)).equals(List.of(1)), "the note uses the free half");
      });
   }

   @GameTest(template = "empty")
   public static void switchesTurnEverythingOff(GameTestHelper helper) {
      run(helper, test -> {
         ServerPlayer player = test.player("switches", "en_us");
         BlockPos pos = test.chest(2, 2);
         test.open(player, pos);
         test.day(10);
         HorrorActionBarConfig.CHEST_NOTES_ENABLED.set(false);
         test.check(test.open(player, pos).isEmpty(), "chestNotesEnabled = false");
         HorrorActionBarConfig.CHEST_NOTES_ENABLED.set(true);
         HorrorActionBarConfig.ENABLED.set(false);
         test.check(test.open(player, pos).isEmpty(), "enabled = false");
         BlockPos fresh = test.chest(4, 4);
         test.open(player, fresh);
         test.check(!test.level.getBlockEntity(fresh).getPersistentData().contains("horroractionbar"), "switched off, a chest remembers nothing");
         HorrorActionBarConfig.ENABLED.set(true);
         test.check(!test.open(player, pos).isEmpty(), "cross-check: switched on again");

         HorrorActionBarConfig.NOTE_STORY_ENABLED.set(false);
         Set<String> lines = new HashSet<>();
         for (int i = 1; i <= HorrorActionBarNoteTexts.looseCount(); i++) {
            test.day(10 + i * 10);
            ItemStack note = test.open(player, pos);
            test.check(number(note) == 0, "without the story the note has no number");
            lines.add(text(note));
         }
         test.check(lines.size() == HorrorActionBarNoteTexts.looseCount(), "every single line once: " + lines);
         test.day(200);
         test.check(test.open(player, pos).isEmpty(), "then it stays quiet");
         test.check(test.data.progress(player.getUUID()).found == 1, "single lines do not move the story on");
      });
   }

   @GameTest(template = "empty")
   public static void playersHaveTheirOwnStoryAndLanguage(GameTestHelper helper) {
      run(helper, test -> {
         ServerPlayer english = test.player("english", "en_us");
         ServerPlayer german = test.player("german", "de_at");
         BlockPos pos = test.chest(2, 2);
         test.open(english, pos);
         test.open(german, pos);
         test.day(7);
         ItemStack first = test.open(english, pos);
         test.check(text(first).startsWith("I lived here before you."), "English text: " + text(first));
         test.check(test.data.progress(german.getUUID()).found == 0, "the other player's story has not moved");
         ItemStack second = test.open(german, pos);
         test.check(number(second) == 1 && text(second).startsWith("Ich habe vor dir hier gewohnt."), "German text: " + text(second));
         test.check(second.getHoverName().getString().equals("Gefalteter Zettel"), "German name");
         test.check(!first.getHoverName().getString().contains("."), "no translation key as a name");
      });
   }

   @GameTest(template = "empty")
   public static void progressSurvivesARestart(GameTestHelper helper) {
      run(helper, test -> {
         ServerPlayer player = test.player("restart", "en_us");
         HorrorActionBarNoteData data = new HorrorActionBarNoteData();
         HorrorActionBarNoteData.Progress progress = data.progress(player.getUUID());
         progress.found = 7;
         progress.looseUsed = 5;
         progress.nextNote = 123456789L;
         progress.lastChest = new BlockPos(-12, 70, 34);
         progress.camp = new BlockPos(-300, 64, 512);
         progress.campTries = 9;
         data.progress(UUID.randomUUID()).found = 2;
         data.camps().add(new HorrorActionBarNoteData.Camp(progress.camp, progress.camp.north(2)));
         HorrorActionBarNoteData loaded = HorrorActionBarNoteData.load(data.save(new CompoundTag(), test.level.registryAccess()), test.level.registryAccess());
         HorrorActionBarNoteData.Progress again = loaded.progress(player.getUUID());
         test.check(
            again.found == 7 && again.looseUsed == 5 && again.nextNote == 123456789L && progress.lastChest.equals(again.lastChest)
               && progress.camp.equals(again.camp) && again.campTries == 9,
            "progress is the same after loading"
         );
         test.check(loaded.camps().equals(data.camps()), "camps are the same after loading");

         BlockPos pos = test.chest(2, 2);
         test.open(player, pos);
         player.closeContainer();
         CompoundTag saved = test.level.getBlockEntity(pos).saveWithFullMetadata(test.level.registryAccess());
         test.level.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
         test.level.setBlock(pos, Blocks.CHEST.defaultBlockState(), 18);
         test.level.setBlockEntity(BlockEntity.loadStatic(pos, test.level.getBlockState(pos), saved, test.level.registryAccess()));
         test.day(7);
         test.check(!test.open(player, pos).isEmpty(), "a chest still knows after loading when it was last opened");
      });
   }

   // ------------------------------------------------------------------------------------------------ texts

   @GameTest(template = "empty")
   public static void everyTextIsCompleteAndFitsThePage(GameTestHelper helper) {
      run(helper, test -> {
         test.check(texts("ENGLISH").keySet().equals(texts("GERMAN").keySet()), "both languages have the same sections");
         test.check(texts("ENGLISH").size() > 30, "sections were loaded: " + texts("ENGLISH").size());
         test.check(texts("GERMAN").get("loose").split("\n").length == HorrorActionBarNoteTexts.looseCount(), "same number of single lines");
         PhantomJoinGuest.name = Optional.of("WWWWWWWWWWWWWWWW");
         for (String language : List.of("en_us", "de_de")) {
            ServerPlayer player = test.player("WWWWWWWWWWWWWWWM", language);
            BlockPos pos = test.chest(2, 2);
            Container chest = test.container(pos);
            for (int round = 0; round < 4; round++) {
               int count = new int[]{0, 1, 2, 1234}[round];
               player.getStats().setValue(player, Stats.CUSTOM.get(Stats.DEATHS), count);
               player.getStats().setValue(player, Stats.CUSTOM.get(Stats.SLEEP_IN_BED), count);
               player.setLastDeathLocation(round == 2 ? Optional.empty() : Optional.of(GlobalPos.of(Level.OVERWORLD, new BlockPos(-29999, 5, -29999))));
               chest.setItem(0, round == 0 ? ItemStack.EMPTY : new ItemStack(Items.WAXED_WEATHERED_CUT_COPPER_STAIRS, round == 3 ? 64 : 1));
               chest.setItem(1, round == 2 ? new ItemStack(Items.STONE) : ItemStack.EMPTY);
               BlockPos camp = round % 2 == 0 ? null : new BlockPos(-29999, 64, -29999);
               BlockPos chestPos = round == 1 ? pos : new BlockPos(-29900, 64, -29900);
               for (int number = 1; number <= HorrorActionBarNoteTexts.STORY_LENGTH; number++) {
                  checkText(test, language + " " + number + "/" + round, HorrorActionBarChestNotes.storyNote(player, number, chest, chestPos, count, camp));
               }
               for (int i = 0; i < HorrorActionBarNoteTexts.looseCount(); i++) {
                  List<Component> line = HorrorActionBarNoteTexts.loose(player, i, count);
                  test.check((line == null) == (count < 2 && texts("ENGLISH").get("loose").split("\n")[i].contains("{n}")), "single line " + i + " at " + count);
                  test.check(line == null || !line.get(0).getString().contains("{"), "single line " + i + " is filled in");
               }
            }
            checkText(test, language + " old", HorrorActionBarChestNotes.oldNote(player));
         }
      });
   }

   private static void checkText(TestRun test, String which, ItemStack note) {
      String text = text(note);
      test.check(!text.isBlank() && !text.contains("{") && !text.contains("}"), which + " is filled in: " + text);
      test.check(!text.contains("\u2013") && !text.contains("\u2014") && !text.contains("  "), which + " is typeset cleanly: " + text);
      for (Component page : pages(note)) {
         test.check(lines(page.getString()) <= 14, which + " needs " + lines(page.getString()) + " lines: " + page.getString());
      }
   }

   @GameTest(template = "empty")
   public static void lastNotesUseRealThings(GameTestHelper helper) {
      run(helper, test -> {
         ServerPlayer player = test.player("Noah_Test", "en_us");
         player.getStats().setValue(player, Stats.CUSTOM.get(Stats.SLEEP_IN_BED), 23);
         player.getStats().setValue(player, Stats.CUSTOM.get(Stats.DEATHS), 4);
         player.setLastDeathLocation(Optional.of(GlobalPos.of(Level.OVERWORLD, new BlockPos(-120, 12, 344))));
         BlockPos pos = test.chest(2, 2);
         test.container(pos).setItem(3, new ItemStack(Items.COBBLESTONE, 40));
         test.container(pos).setItem(9, new ItemStack(Items.STICK, 5));
         test.open(player, pos);
         test.data.progress(player.getUUID()).found = 8;
         test.day(8);
         String nine = text(test.open(player, pos));
         test.check(nine.contains("Then you came, Noah_Test.") && nine.contains("gone to bed 23 times"), "note 9: " + nine);
         test.day(16);
         String ten = text(test.open(player, pos));
         test.check(ten.contains("died 4 times") && ten.contains("x -120, z 344"), "note 10: " + ten);
         test.container(pos).clearContent();
         test.container(pos).setItem(3, new ItemStack(Items.COBBLESTONE, 40));
         test.container(pos).setItem(9, new ItemStack(Items.STICK, 5));
         test.day(25);
         ItemStack note = test.open(player, pos);
         test.check(text(note).contains("for 9 days. There are 45 things in it, mostly Cobblestone."), "note 11: " + text(note));

         HorrorActionBarConfig.USE_PLAYER_NAME.set(false);
         String nameless = text(HorrorActionBarChestNotes.storyNote(player, 9, null, null, 0L, null));
         test.check(nameless.startsWith("Then you came. "), "usePlayerName = false: " + nameless);
         HorrorActionBarConfig.USE_PLAYER_NAME.set(true);
         player.setLastDeathLocation(Optional.of(GlobalPos.of(Level.NETHER, new BlockPos(-120, 12, 344))));
         String nether = text(HorrorActionBarChestNotes.storyNote(player, 10, null, null, 0L, null));
         test.check(!nether.contains("-120") && nether.contains("not one I can walk to"), "death in the Nether: " + nether);
         player.setLastDeathLocation(Optional.of(GlobalPos.of(Level.OVERWORLD, new BlockPos(3, -90, 4))));
         String nothing = text(HorrorActionBarChestNotes.storyNote(player, 10, null, null, 0L, null));
         test.check(nothing.contains("not one I can walk to"), "death in the void: " + nothing);
      });
   }

   /** Sleeping moves the day of the world on, but not its age. The note has to agree with the day the player can look up. */
   @GameTest(template = "empty")
   public static void sleptNightsCountAsDays(GameTestHelper helper) {
      run(helper, test -> {
         ServerPlayer player = test.player("sleeper", "en_us");
         HorrorActionBarNoteData.Progress progress = test.data.progress(player.getUUID());
         BlockPos pos = test.chest(2, 2);
         progress.found = 10;
         progress.nextNote = START;
         test.level.setDayTime(40 * DAY + 2000L);
         test.open(player, pos);
         test.day(4);
         test.level.setDayTime(47 * DAY + 1000L);
         String slept = text(test.open(player, pos));
         test.check(slept.contains("for 7 days"), "seven days, four of them without the slept nights: " + slept);

         progress.found = 10;
         progress.nextNote = START;
         test.day(9);
         test.level.setDayTime(3 * DAY);
         String setBack = text(test.open(player, pos));
         test.check(setBack.contains("for 5 days"), "somebody set the time back: " + setBack);
      });
   }

   @GameTest(template = "empty")
   public static void noteOpensLikeABook(GameTestHelper helper) {
      run(helper, test -> {
         ServerPlayer player = test.player("reader", "en_us");
         EmbeddedChannel channel = test.channels.get(player);
         ItemStack note = HorrorActionBarChestNotes.storyNote(player, 4, null, null, 0L, null);
         player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.PAPER));
         test.check(!opensBook(channel, player), "ordinary paper opens nothing");
         player.setItemInHand(InteractionHand.MAIN_HAND, note);
         test.check(opensBook(channel, player), "the note opens");
         test.check(note.is(Items.PAPER) && player.getMainHandItem() == note && note.getCount() == 1, "it stays in the hand");
         test.check(note.getOrDefault(DataComponents.LORE, null).lines().get(0).getString().startsWith("There was a note"), "first words on the outside");
         StackedContents recipeBook = new StackedContents();
         recipeBook.accountSimpleStack(note);
         test.check(recipeBook.contents.isEmpty(), "the recipe book does not take it for paper");
         ItemStack copy = ItemStack.parse(test.level.registryAccess(), note.save(test.level.registryAccess())).orElse(ItemStack.EMPTY);
         test.check(ItemStack.matches(note, copy) && HorrorActionBarChestNotes.isNote(copy), "it can be saved and loaded");
         test.check(note.getMaxStackSize() == 1, "notes do not stack");
      });
   }

   private static boolean opensBook(EmbeddedChannel channel, ServerPlayer player) {
      channel.outboundMessages().clear();
      player.gameMode.useItem(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
      channel.runPendingTasks();
      return channel.outboundMessages().stream().anyMatch(message -> message instanceof ClientboundOpenBookPacket);
   }

   @GameTest(template = "empty")
   public static void guestOfUninvitedSigns(GameTestHelper helper) {
      run(helper, test -> {
         ServerPlayer player = test.player("signed", "en_us");
         PhantomJoinGuest.name = Optional.empty();
         ItemStack unsigned = HorrorActionBarChestNotes.storyNote(player, 12, null, null, 0L, null);
         test.check(text(unsigned).endsWith("they will do fine here."), "without a guest there is no signature: " + text(unsigned));
         PhantomJoinGuest.name = Optional.of("Marlow_77");
         ItemStack signed = HorrorActionBarChestNotes.storyNote(player, 12, null, null, 0L, null);
         test.check(text(signed).endsWith("they will do fine here.\n\nMarlow_77"), "the guest signs: " + text(signed));
         test.check(!pages(signed).get(0).getString().contains("Marlow_77"), "only once, at the end");
         test.check(!text(HorrorActionBarChestNotes.oldNote(player)).contains("Marlow_77"), "the old note at the camp is from somebody else");
      });
   }

   // ------------------------------------------------------------------------------------------------ camp

   @GameTest(template = "empty")
   public static void campFitsTheGroundAndHoldsWhatTheNoteSays(GameTestHelper helper) {
      run(helper, test -> {
         ServerPlayer player = test.player("camper", "de_de");
         BlockPos spot = test.land(3000, 3000);
         BlockPos home = spot.offset(4, 0, 100);
         // One corner lies a block lower, and grass grows all over it.
         for (BlockPos pos : BlockPos.betweenClosed(spot.offset(-2, -1, -3), spot.offset(-1, -1, 0))) {
            test.level.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
            test.level.setBlock(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 18);
            test.level.setBlock(pos, Blocks.SHORT_GRASS.defaultBlockState(), 18);
         }
         Map<BlockPos, BlockState> before = test.snapshot(spot, 20);
         HorrorActionBarNoteData.Camp camp = HorrorActionBarCamp.build(test.level, player, spot, home, false);
         test.check(camp != null && camp.pos().equals(spot), "camp stands where it was asked for");
         if (camp == null) {
            return;
         }
         int fires = 0;
         for (BlockPos pos : before.keySet()) {
            BlockState now = test.level.getBlockState(pos);
            if (now != before.get(pos)) {
               test.check(
                  Math.abs(pos.getX() - spot.getX()) <= 2 && pos.getZ() - spot.getZ() >= -3 && pos.getZ() - spot.getZ() <= 5,
                  "nothing changes outside of the camp: " + pos
               );
               if (pos.getY() == GROUND && !now.isAir()) {
                  test.check(test.level.getBlockState(pos.below()).isSolidRender(test.level, pos.below()), "nothing floats: " + now + " at " + pos);
               }
            }
            if (now.is(Blocks.CAMPFIRE)) {
               fires++;
               test.check(!now.getValue(CampfireBlock.LIT), "the fire is out");
            }
         }
         test.check(fires == 1, "one fire");
         test.check(test.level.getBlockState(spot.offset(0, 0, 5)).is(BlockTags.STAIRS), "a seat towards the home");
         for (int z = 0; z <= 2; z++) {
            test.check(test.level.getBlockState(spot.offset(0, 0, z)).isAir() && test.level.getBlockState(spot.offset(0, 1, z)).isAir(), "one can walk in");
         }
         BarrelBlockEntity barrel = (BarrelBlockEntity) test.level.getBlockEntity(camp.barrel());
         test.check(barrel.countItem(Items.INK_SAC) == 1, "ink in the barrel");
         test.check(barrel.getItem(12).is(Items.PAPER) && barrel.getItem(12).getCount() == 12, "twelve sheets of paper");
         test.check(text(barrel.getItem(13)).equals("Du kommst hier schon zurecht."), "the note he found himself: " + text(barrel.getItem(13)));

         player.setRespawnPosition(Level.OVERWORLD, home, 0.0F, false, false);
         String last = text(HorrorActionBarChestNotes.storyNote(player, 12, null, null, 0L, camp.pos()));
         test.check(last.contains("x 3000, z 3000") && last.contains("100 Schritte bis zu deinem Bett"), "last note: " + last);
      });
   }

   @GameTest(template = "empty")
   public static void campKeepsAwayFromEverythingBuilt(GameTestHelper helper) {
      run(helper, test -> {
         ServerPlayer player = test.player("builder", "en_us");
         BlockPos spot = test.land(3400, 3000);
         noCamp(test, player, spot, "planks next to it", () -> test.level.setBlock(spot.offset(-6, 0, -7), Blocks.OAK_PLANKS.defaultBlockState(), 18));
         noCamp(test, player, spot, "torch", () -> test.level.setBlock(spot.offset(5, 0, 3), Blocks.TORCH.defaultBlockState(), 18));
         noCamp(test, player, spot, "chest further off", () -> test.level.setBlock(spot.offset(14, 0, 3), Blocks.CHEST.defaultBlockState(), 18));
         noCamp(test, player, spot, "something built below", () -> test.level.setBlock(spot.offset(1, -3, 1), Blocks.OAK_PLANKS.defaultBlockState(), 18));
         noCamp(test, player, spot, "flower in the way", () -> test.level.setBlock(spot.offset(0, 0, -1), Blocks.POPPY.defaultBlockState(), 18));
         noCamp(test, player, spot, "steep ground", () -> {
            for (BlockPos pos : BlockPos.betweenClosed(spot.offset(-2, 0, 2), spot.offset(2, 1, 5))) {
               test.level.setBlock(pos, Blocks.STONE.defaultBlockState(), 18);
            }
         });
         noCamp(test, player, spot, "water", () -> test.level.setBlock(spot.offset(1, -1, 1), Blocks.WATER.defaultBlockState(), 18));
         noCamp(test, player, spot, "nothing below", () -> {
            for (BlockPos pos : BlockPos.betweenClosed(spot.offset(-24, -4, -24), spot.offset(24, -1, 24))) {
               test.level.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
            }
         });
         player.setPos(Vec3.atBottomCenterOf(spot.offset(30, 0, 0)));
         test.check(HorrorActionBarCamp.build(test.level, player, spot, spot.north(100), true) == null, "not next to a player");
         player.setPos(Vec3.atBottomCenterOf(spot.offset(60, 0, 0)));
         player.setYRot(90.0F);
         player.setYHeadRot(90.0F);
         test.check(HorrorActionBarCamp.build(test.level, player, spot, spot.north(100), true) == null, "not while a player looks at it");

         int[] asked = {0};
         Consumer<BlockEvent.EntityPlaceEvent> claim = event -> {
            // Only one block of the camp is on somebody's land.
            asked[0]++;
            event.setCanceled(event.getPos().getX() == spot.getX() + 2);
         };
         NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent.class, claim);
         try {
            noCamp(test, player, spot, "protected land", () -> {
            });
         } finally {
            NeoForge.EVENT_BUS.unregister(claim);
         }
         test.check(asked[0] > 0, "land protection was asked");
         player.setYRot(-90.0F);
         player.setYHeadRot(-90.0F);
         test.check(HorrorActionBarCamp.build(test.level, player, spot, spot.north(100), true) != null, "cross-check: the same spot is fine without all that");
      });
   }

   private static void noCamp(TestRun test, ServerPlayer player, BlockPos spot, String why, Runnable setup) {
      Map<BlockPos, BlockState> clean = test.snapshot(spot, 26);
      setup.run();
      Map<BlockPos, BlockState> before = test.snapshot(spot, 26);
      test.check(HorrorActionBarCamp.build(test.level, player, spot, spot.offset(0, 0, 100), false) == null, "no camp with: " + why);
      test.check(before.equals(test.snapshot(spot, 26)), "not a single block changed with: " + why);
      clean.forEach((pos, state) -> test.level.setBlock(pos, state, 18));
      test.level.getEntitiesOfClass(ItemEntity.class, new AABB(spot).inflate(26.0)).forEach(ItemEntity::discard);
   }

   @GameTest(template = "empty", timeoutTicks = 2400)
   public static void lastNoteWaitsForTheCampAndNamesIt(GameTestHelper helper) {
      run(helper, test -> {
         ServerPlayer player = test.player("last", "en_us");
         BlockPos home = test.wideLand(5000, 5000, 12);
         player.setPos(Vec3.atBottomCenterOf(home));
         BlockPos pos = home.offset(1, 0, 0);
         test.level.setBlock(pos, Blocks.CHEST.defaultBlockState(), 18);
         HorrorActionBarNoteData.Progress progress = test.data.progress(player.getUUID());
         progress.found = 10;
         test.open(player, pos);
         test.day(8);
         test.check(number(test.open(player, pos)) == 11, "note 11");
         test.container(pos).clearContent();
         test.day(16);
         test.check(test.open(player, pos).isEmpty(), "the last note waits while there is no camp yet");
         test.check(progress.found == 11, "and the story does not move on");
         long time = test.level.getGameTime();
         for (int i = 1; i <= 200 && progress.camp == null; i++) {
            HorrorActionBarCamp.tick(test.level.getServer(), 100L * i);
         }
         test.check(progress.camp != null, "a camp was built in passing, tries: " + progress.campTries);
         if (progress.camp == null) {
            return;
         }
         double distance = Math.sqrt(HorrorActionBarCamp.horizontalDistanceSqr(progress.camp, pos));
         test.check(distance >= 58 && distance <= 162, "not too close, not too far: " + distance);
         test.day(26);
         ItemStack last = test.open(player, pos);
         test.check(number(last) == 12, "now the last note is there");
         test.check(text(last).contains("x " + progress.camp.getX() + ", z " + progress.camp.getZ()), "it names the camp: " + text(last));
         test.check(text(last).contains(Math.round(distance) + " steps to this chest"), "the steps are right: " + text(last));
         test.check(test.level.getBlockState(progress.camp.offset(0, 0, 0)).isAir(), "one stands in front of the tent there");
         test.container(pos).clearContent();
         test.day(60);
         test.check(test.open(player, pos).isEmpty(), "after the last note there is no other");

         ServerPlayer friend = test.player("friend", "en_us");
         friend.setPos(Vec3.atBottomCenterOf(home));
         HorrorActionBarNoteData.Progress second = test.data.progress(friend.getUUID());
         second.found = 11;
         second.lastChest = pos;
         BarrelBlockEntity barrel = (BarrelBlockEntity) test.level.getBlockEntity(test.data.camps().get(test.data.camps().size() - 1).barrel());
         barrel.clearContent();
         barrel.setItem(0, new ItemStack(Items.DIAMOND, 3));
         HorrorActionBarCamp.tick(test.level.getServer(), 100L);
         test.check(progress.camp.equals(second.camp), "somebody living in the same place is sent to the same camp");
         test.check(barrel.getItem(0).getCount() == 3 && barrel.countItem(Items.INK_SAC) == 1, "the barrel is filled again and nothing is taken");
         test.check(time == test.level.getGameTime() - 10 * DAY - 34 * DAY, "the clock was only moved by the test");
      });
   }

   @GameTest(template = "empty")
   public static void emptyWorldGetsAnEndingWithoutAPlace(GameTestHelper helper) {
      run(helper, test -> {
         ServerPlayer player = test.player("island", "en_us");
         BlockPos pos = test.chest(2, 2);
         HorrorActionBarNoteData.Progress progress = test.data.progress(player.getUUID());
         progress.found = 11;
         test.open(player, pos);
         test.day(8);
         test.check(test.open(player, pos).isEmpty(), "still looking for a spot");
         progress.campTries = HorrorActionBarCamp.MAX_TRIES;
         test.day(16);
         ItemStack last = test.open(player, pos);
         test.check(number(last) == 12 && text(last).contains("not far enough away to need numbers"), "ending without a place: " + text(last));
         test.check(!text(last).matches("(?s).*\\d.*"), "and without any number in it");

         ServerPlayer other = test.player("nocamp", "en_us");
         HorrorActionBarNoteData.Progress off = test.data.progress(other.getUUID());
         off.found = 11;
         test.open(other, pos);
         test.day(24);
         HorrorActionBarConfig.ABANDONED_CAMP_ENABLED.set(false);
         test.check(text(test.open(other, pos)).contains("not far enough away"), "abandonedCampEnabled = false ends the same way");
         HorrorActionBarCamp.tick(test.level.getServer(), 100L);
         test.check(off.camp == null && off.campTries == 0, "and nobody looks for a spot");
      });
   }

   @GameTest(template = "empty")
   public static void searchNeverLoadsChunks(GameTestHelper helper) {
      run(helper, test -> {
         ServerPlayer player = test.player("faraway", "en_us");
         HorrorActionBarNoteData.Progress progress = test.data.progress(player.getUUID());
         progress.found = 11;
         progress.lastChest = new BlockPos(-9000, 64, -9000);
         int loaded = test.level.getChunkSource().getLoadedChunksCount();
         for (int i = 1; i <= 200; i++) {
            HorrorActionBarCamp.tick(test.level.getServer(), 100L * i);
         }
         test.check(test.level.getChunkSource().getLoadedChunksCount() == loaded, "as many chunks as before");
         test.check(progress.camp == null && progress.campTries == 0, "places that are not loaded do not count as tries: " + progress.campTries);
         test.check(test.data.camps().isEmpty(), "no camp out there");

         // Moving a player loads the chunk he ends up in, so it is counted afterwards.
         player.setPos(Vec3.atBottomCenterOf(progress.lastChest));
         int loadedAtHome = test.level.getChunkSource().getLoadedChunksCount();
         for (int i = 1; i <= HorrorActionBarCamp.MAX_TRIES; i++) {
            HorrorActionBarCamp.tick(test.level.getServer(), 100L * i);
         }
         test.check(!HorrorActionBarCamp.isSearching(progress), "at home the search ends some time, also with a very short view distance");
         test.check(test.level.getChunkSource().getLoadedChunksCount() == loadedAtHome, "still without loading anything");
      });
   }

   @GameTest(template = "empty")
   public static void commandsPlayTheWholeStory(GameTestHelper helper) {
      run(helper, test -> {
         ServerPlayer player = test.player("operator", "en_us");
         BlockPos pos = test.chest(2, 2);
         test.command("horroractionbar story reset " + player.getGameProfile().getName());
         List<Integer> order = new ArrayList<>();
         for (int i = 0; i < 12; i++) {
            test.command("horroractionbar trigger note operator");
            order.add(number(test.open(player, pos)));
         }
         test.check(order.equals(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)), "twelve notes in order, one per chest opened: " + order);
         test.command("horroractionbar trigger note operator");
         test.check(test.open(player, pos).isEmpty(), "nothing after the last one");
         test.command("horroractionbar story set 3 operator");
         test.command("horroractionbar trigger note operator");
         test.check(number(test.open(player, pos)) == 4, "story set");
         test.command("horroractionbar story give 7 operator");
         test.check(player.getInventory().items.stream().anyMatch(stack -> number(stack) == 7), "story give");
         test.check(test.data.progress(player.getUUID()).found == 4, "giving a note does not move the story on");

         BlockPos land = test.wideLand(6500, 3000, 5);
         player.setPos(Vec3.atBottomCenterOf(land));
         test.command("horroractionbar trigger camp operator");
         BlockPos camp = test.data.progress(player.getUUID()).camp;
         test.check(camp != null && camp.closerThan(land, 52), "trigger camp builds one close by: " + camp);
         test.check(!player.createCommandSourceStack().withPermission(1).hasPermission(2), "permission check is meaningful");
         test.level.getServer().getCommands().performPrefixedCommand(
            player.createCommandSourceStack().withPermission(1).withSuppressedOutput(), "horroractionbar story set 9"
         );
         test.check(test.data.progress(player.getUUID()).found == 4, "only for operators");
      });
   }

   // ------------------------------------------------------------------------------------------------ helpers

   private static void run(GameTestHelper helper, Consumer<TestRun> body) {
      TestRun test = new TestRun(helper);
      try {
         body.accept(test);
      } finally {
         test.close();
      }
      if (test.errors.isEmpty()) {
         helper.succeed();
      } else {
         helper.fail(String.join(" | ", test.errors));
      }
   }

   private static int number(ItemStack stack) {
      return HorrorActionBarChestNotes.isNote(stack)
         ? stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getInt(HorrorActionBarChestNotes.NOTE_TAG)
         : -1;
   }

   private static List<Integer> numbers(Container container) {
      return copy(container).stream().map(HorrorActionBarNoteGameTests::number).filter(number -> number >= 0).toList();
   }

   private static List<Component> pages(ItemStack note) {
      return note.has(DataComponents.WRITTEN_BOOK_CONTENT) ? note.get(DataComponents.WRITTEN_BOOK_CONTENT).getPages(false) : List.of();
   }

   private static String text(ItemStack note) {
      return String.join("\n\n", pages(note).stream().map(Component::getString).toList());
   }

   private static List<ItemStack> copy(Container container) {
      List<ItemStack> items = new ArrayList<>();
      for (int slot = 0; slot < container.getContainerSize(); slot++) {
         items.add(container.getItem(slot).copy());
      }
      return items;
   }

   @SuppressWarnings("unchecked")
   private static Map<String, String> texts(String field) {
      try {
         Field texts = HorrorActionBarNoteTexts.class.getDeclaredField(field);
         texts.setAccessible(true);
         return (Map<String, String>) texts.get(null);
      } catch (ReflectiveOperationException e) {
         throw new IllegalStateException(e);
      }
   }

   /** How many lines a page needs in the book screen: 114 pixels wide, letters as in the default font. */
   private static int lines(String page) {
      int lines = 0;
      for (String paragraph : page.split("\n", -1)) {
         lines++;
         int width = 0;
         for (String word : paragraph.split(" ")) {
            int length = word.chars().map(HorrorActionBarNoteGameTests::letterWidth).sum();
            if (width > 0 && width + 4 + length > 114) {
               lines++;
               width = length;
            } else {
               width += (width > 0 ? 4 : 0) + length;
            }
         }
      }
      return lines;
   }

   private static int letterWidth(int letter) {
      if ("!',.:;i|".indexOf(letter) >= 0) {
         return 2;
      } else if ("`l".indexOf(letter) >= 0) {
         return 3;
      } else if (" \"()*I[]t{}".indexOf(letter) >= 0) {
         return 4;
      }
      return "<>fk".indexOf(letter) >= 0 ? 5 : 6;
   }

   private static final class TestRun {
      private final GameTestHelper helper;
      private final ServerLevel level;
      private final HorrorActionBarNoteData data;
      private final long realTime;
      private final long realDayTime;
      private final List<String> errors = new ArrayList<>();
      private final Map<ServerPlayer, EmbeddedChannel> channels = new HashMap<>();

      private TestRun(GameTestHelper helper) {
         this.helper = helper;
         this.level = helper.getLevel();
         this.realTime = this.level.getGameTime();
         this.realDayTime = this.level.getDayTime();
         this.data = HorrorActionBarNoteData.get(this.level.getServer());
         this.data.camps().clear();
         PhantomJoinGuest.name = Optional.empty();
         this.clear();
         this.day(0);
      }

      private void close() {
         for (ServerPlayer player : this.channels.keySet()) {
            player.closeContainer();
            this.data.reset(player.getUUID());
            this.level.getServer().getPlayerList().remove(player);
         }
         this.data.camps().clear();
         this.clear();
         HorrorActionBarConfig.ENABLED.set(true);
         HorrorActionBarConfig.CHEST_NOTES_ENABLED.set(true);
         HorrorActionBarConfig.NOTE_STORY_ENABLED.set(true);
         HorrorActionBarConfig.ABANDONED_CAMP_ENABLED.set(true);
         HorrorActionBarConfig.USE_PLAYER_NAME.set(true);
         PhantomJoinGuest.name = Optional.empty();
         this.level.getServer().getWorldData().overworldData().setGameTime(this.realTime);
         this.level.setDayTime(this.realDayTime);
      }

      private void check(boolean ok, String what) {
         if (!ok) {
            this.errors.add(what);
         }
      }

      private void day(double day) {
         this.level.getServer().getWorldData().overworldData().setGameTime(START + (long) (day * DAY));
      }

      private void command(String command) {
         this.level.getServer().getCommands().performPrefixedCommand(this.level.getServer().createCommandSourceStack(), command);
      }

      private BlockPos at(int x, int z) {
         return this.helper.absolutePos(new BlockPos(x, 2, z));
      }

      private BlockPos chest(int x, int z) {
         BlockPos pos = this.at(x, z);
         this.level.setBlock(pos, Blocks.CHEST.defaultBlockState(), 18);
         return pos;
      }

      private Container container(BlockPos pos) {
         return (Container) this.level.getBlockEntity(pos);
      }

      private void clear() {
         for (BlockPos pos : BlockPos.betweenClosed(this.helper.absolutePos(BlockPos.ZERO), this.helper.absolutePos(new BlockPos(4, 4, 4)))) {
            if (this.level.getBlockEntity(pos) instanceof Container container) {
               container.clearContent();
            }
            this.level.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
         }
         this.level.getEntitiesOfClass(MinecartHopper.class, new AABB(this.at(2, 2)).inflate(4.0))
            .forEach(MinecartHopper::discard);
      }

      private ServerPlayer player(String name, String language) {
         ClientInformation client = new ClientInformation(language, 10, ChatVisiblity.FULL, true, 0, HumanoidArm.RIGHT, false, false);
         CommonListenerCookie cookie = new CommonListenerCookie(new GameProfile(UUID.randomUUID(), name), 0, client, false);
         ServerPlayer player = new ServerPlayer(this.level.getServer(), this.level, cookie.gameProfile(), client);
         Connection connection = new Connection(PacketFlow.SERVERBOUND);
         EmbeddedChannel channel = new EmbeddedChannel(connection);
         NetworkRegistry.configureMockConnection(connection);
         this.level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
         player.setPos(Vec3.atBottomCenterOf(this.at(2, 1)));
         this.channels.put(player, channel);
         return player;
      }

      /** Right-clicks the chest like a real player and returns the note that was not in there before. */
      private ItemStack open(ServerPlayer player, BlockPos pos) {
         player.closeContainer();
         // Looking into a loot chest would fill it, so only what is in there afterwards can be compared.
         boolean loot = ((ChestBlockEntity) this.level.getBlockEntity(pos)).getLootTable() != null;
         Set<Integer> before = new HashSet<>();
         for (int slot = 0; !loot && slot < 27; slot++) {
            if (!this.container(pos).getItem(slot).isEmpty()) {
               before.add(System.identityHashCode(this.container(pos).getItem(slot)));
            }
         }
         player.gameMode.useItemOn(
            player, this.level, player.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false)
         );
         if (!(player.containerMenu instanceof ChestMenu)) {
            this.errors.add("the chest did not open");
            return ItemStack.EMPTY;
         }
         Container opened = ((ChestMenu) player.containerMenu).getContainer();
         ItemStack found = ItemStack.EMPTY;
         int notes = 0;
         for (int slot = 0; slot < opened.getContainerSize(); slot++) {
            ItemStack stack = opened.getItem(slot);
            if (HorrorActionBarChestNotes.isNote(stack) && !before.contains(System.identityHashCode(stack))) {
               found = stack;
               notes++;
            }
         }
         this.check(notes <= 1, "never more than one new note at once");
         player.closeContainer();
         return found;
      }

      private BlockPos land(int x, int z) {
         return this.wideLand(x, z, 3);
      }

      /** Untouched flat land away from the other tests. It stays loaded until the server stops. */
      private BlockPos wideLand(int x, int z, int chunks) {
         for (int cx = (x >> 4) - chunks; cx <= (x >> 4) + chunks; cx++) {
            for (int cz = (z >> 4) - chunks; cz <= (z >> 4) + chunks; cz++) {
               this.level.setChunkForced(cx, cz, true);
               this.level.getChunk(cx, cz);
            }
         }
         return new BlockPos(x, GROUND, z);
      }

      private Map<BlockPos, BlockState> snapshot(BlockPos center, int radius) {
         Map<BlockPos, BlockState> states = new HashMap<>();
         for (BlockPos pos : BlockPos.betweenClosed(center.offset(-radius, -4, -radius), center.offset(radius, 6, radius))) {
            states.put(pos.immutable(), this.level.getBlockState(pos));
         }
         return states;
      }
   }
}
