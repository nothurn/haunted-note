package com.horrortricks.horroractionbar;

import com.mojang.logging.LogUtils;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;

/**
 * The texts of the notes in chests. The server writes them out in the language of the player who finds the
 * note, so they can be read without this mod on the client.
 */
final class HorrorActionBarNoteTexts {
   static final int STORY_LENGTH = 12;
   private static final String PAGE_BREAK = "\n...\n";
   private static final long MAX_WALK_DISTANCE = 400L;
   private static final Logger LOGGER = LogUtils.getLogger();
   private static final Map<String, String> ENGLISH = load("/horroractionbar/notes_en.txt");
   private static final Map<String, String> GERMAN = load("/horroractionbar/notes_de.txt");

   private HorrorActionBarNoteTexts() {
   }

   static String name(ServerPlayer player) {
      return text(player, "name");
   }

   static String oldNoteName(ServerPlayer player) {
      return text(player, "old.name");
   }

   static String oldNote(ServerPlayer player) {
      return text(player, "old");
   }

   /** The pages of one story note, 1 to 12. The chest may be null when a note is handed out by command. */
   static List<Component> story(ServerPlayer player, int number, Container chest, BlockPos chestPos, long daysUnopened, BlockPos camp) {
      return switch (number) {
         case 9 -> pages(text(player, "9").replace("{came}", came(player)).replace("{nights}", nights(player)), null);
         case 10 -> pages(deaths(player), null);
         case 11 -> pages(
            text(player, "11").replace("{unopened}", counted(player, "unopened", daysUnopened)).replace("{contents}", contents(player, chest)),
            mostCommonItem(chest)
         );
         case 12 -> pages(ending(player, chestPos, camp), null);
         default -> pages(text(player, Integer.toString(number)), null);
      };
   }

   static int looseCount() {
      return ENGLISH.getOrDefault("loose", "").split("\n").length;
   }

   /** A single note without a story. Returns null if this one would not be true right now. */
   static List<Component> loose(ServerPlayer player, int index, long daysUnopened) {
      String[] lines = text(player, "loose").split("\n");
      if (index >= lines.length || lines[index].contains("{n}") && daysUnopened < 2) {
         return null;
      }
      return pages(lines[index].replace("{n}", Long.toString(daysUnopened)), null);
   }

   private static String came(ServerPlayer player) {
      return HorrorActionBarConfig.USE_PLAYER_NAME.get()
         ? text(player, "came.named").replace("{player}", player.getGameProfile().getName())
         : text(player, "came");
   }

   private static String nights(ServerPlayer player) {
      return counted(player, "nights", player.getStats().getValue(Stats.CUSTOM.get(Stats.SLEEP_IN_BED)));
   }

   private static String deaths(ServerPlayer player) {
      int deaths = player.getStats().getValue(Stats.CUSTOM.get(Stats.DEATHS));
      if (deaths <= 0) {
         return text(player, "10.alive");
      }
      GlobalPos last = player.getLastDeathLocation().orElse(null);
      String grave = text(player, "grave.far");
      if (last != null && last.dimension() == Level.OVERWORLD && last.pos().getY() >= player.getServer().overworld().getMinBuildHeight()) {
         grave = position(text(player, "grave"), last.pos());
      }
      return text(player, "10").replace("{deaths}", counted(player, "deaths", deaths)).replace("{grave}", grave);
   }

   private static String contents(ServerPlayer player, Container chest) {
      int total = 0;
      if (chest != null) {
         for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            total += chest.getItem(slot).getCount();
         }
      }
      if (total <= 1) {
         return text(player, total == 0 ? "contents.none" : "contents.one");
      }
      String key = mostCommonItem(chest) == null ? "contents.mixed" : "contents.mostly";
      return text(player, key).replace("{n}", Integer.toString(total));
   }

   /** The kind of item that makes up more than half of the chest, or null. */
   private static Component mostCommonItem(Container chest) {
      if (chest == null) {
         return null;
      }
      Map<Item, Integer> counts = new HashMap<>();
      ItemStack most = ItemStack.EMPTY;
      int total = 0;
      for (int slot = 0; slot < chest.getContainerSize(); slot++) {
         ItemStack stack = chest.getItem(slot);
         if (!stack.isEmpty()) {
            total += stack.getCount();
            int count = counts.merge(stack.getItem(), stack.getCount(), Integer::sum);
            if (most.isEmpty() || count > counts.get(most.getItem())) {
               most = stack;
            }
         }
      }
      return !most.isEmpty() && counts.get(most.getItem()) * 2 > total ? most.getItem().getName(most) : null;
   }

   private static String ending(ServerPlayer player, BlockPos chestPos, BlockPos camp) {
      if (camp == null) {
         return text(player, "12.nowhere");
      }
      BlockPos bed = HorrorActionBarCamp.bed(player);
      String steps = text(player, "steps.far");
      if (bed != null && distance(camp, bed) <= MAX_WALK_DISTANCE) {
         steps = text(player, "steps.bed").replace("{n}", Long.toString(distance(camp, bed)));
      } else if (chestPos != null && distance(camp, chestPos) <= MAX_WALK_DISTANCE) {
         steps = text(player, "steps.chest").replace("{n}", Long.toString(distance(camp, chestPos)));
      }
      return position(text(player, "12.camp"), camp).replace("{steps}", steps);
   }

   private static long distance(BlockPos a, BlockPos b) {
      return Math.round(Math.sqrt(HorrorActionBarCamp.horizontalDistanceSqr(a, b)));
   }

   private static String position(String text, BlockPos pos) {
      return text.replace("{x}", Integer.toString(pos.getX())).replace("{z}", Integer.toString(pos.getZ()));
   }

   private static String counted(ServerPlayer player, String key, long count) {
      String ending = count <= 0 ? ".none" : count == 1 ? ".one" : ".many";
      return text(player, key + ending).replace("{n}", Long.toString(count));
   }

   private static List<Component> pages(String text, Component item) {
      List<Component> pages = new ArrayList<>();
      for (String page : text.split(Pattern.quote(PAGE_BREAK))) {
         int place = page.indexOf("{item}");
         if (place < 0 || item == null) {
            pages.add(Component.literal(page));
         } else {
            // The game itself knows the name of the item in every language.
            MutableComponent filled = Component.literal(page.substring(0, place)).append(item);
            pages.add(filled.append(page.substring(place + "{item}".length())));
         }
      }
      return pages;
   }

   private static String text(ServerPlayer player, String key) {
      Map<String, String> texts = player.clientInformation().language().startsWith("de_") ? GERMAN : ENGLISH;
      return texts.getOrDefault(key, "");
   }

   private static Map<String, String> load(String path) {
      Map<String, String> texts = new HashMap<>();
      try (InputStream stream = HorrorActionBarNoteTexts.class.getResourceAsStream(path)) {
         if (stream == null) {
            LOGGER.error("Missing bundled resource {}.", path);
            return Map.of();
         }
         try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String key = null;
            StringBuilder text = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
               if (line.startsWith("#")) {
                  continue;
               }
               String trimmed = line.trim();
               if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                  if (key != null) {
                     texts.put(key, text.toString().trim());
                  }
                  key = trimmed.substring(1, trimmed.length() - 1).trim();
                  text.setLength(0);
               } else {
                  text.append(trimmed).append('\n');
               }
            }
            if (key != null) {
               texts.put(key, text.toString().trim());
            }
         }
      } catch (IOException e) {
         LOGGER.error("Failed to read {}.", path, e);
      }
      return Collections.unmodifiableMap(texts);
   }
}
