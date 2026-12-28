package com.horrortricks.horroractionbar;

import com.mojang.logging.LogUtils;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.biome.Biome;
import org.slf4j.Logger;

final class HorrorActionBarLines {
   private static final String RESOURCE_PATH = "/horroractionbar/lines.txt";
   private static final String PLACEHOLDER = "{player}";
   private static final String BIOME_PLACEHOLDER = "{biome}";
   private static final String ITEM_PLACEHOLDER = "{item}";
   private static final String DEPTH_PLACEHOLDER = "{depth}";
   private static final String NEUTRAL_FALLBACK = "someone";
   private static final String EMPTY_HAND_FALLBACK = "empty hands";
   private static final String RESPAWN_FALLBACK_LINE = "Back again?";
   private static final String DEPTH_FALLBACK_PHRASE = "somewhere below the surface";
   private static final Logger LOGGER = LogUtils.getLogger();
   private static final Map<HorrorActionBarCategory, List<String>> LINES_BY_CATEGORY = load();

   private HorrorActionBarLines() {
   }

   static String selectLine(RandomSource random, EnumSet<HorrorActionBarCategory> matchedCategories) {
      HorrorActionBarCombo combo = selectCombo(random, matchedCategories);
      if (combo != null) {
         List<String> comboLines = LINES_BY_CATEGORY.get(combo.pool());
         return comboLines.get(random.nextInt(comboLines.size()));
      } else {
         HorrorActionBarCategory category = selectCategory(random, matchedCategories);
         List<String> lines = LINES_BY_CATEGORY.get(category);
         return lines.get(random.nextInt(lines.size()));
      }
   }

   static String selectLineFromCategory(RandomSource random, HorrorActionBarCategory category) {
      List<String> lines = LINES_BY_CATEGORY.get(category);
      if (lines == null || lines.isEmpty()) {
         lines = LINES_BY_CATEGORY.get(HorrorActionBarCategory.GENERAL);
      }

      return lines != null && !lines.isEmpty() ? lines.get(random.nextInt(lines.size())) : "Back again?";
   }

   static String selectRespawnLine(RandomSource random) {
      List<String> lines = LINES_BY_CATEGORY.get(HorrorActionBarCategory.RESPAWN);
      return lines != null && !lines.isEmpty() ? lines.get(random.nextInt(lines.size())) : "Back again?";
   }

   static String[] selectSlipPair(RandomSource random) {
      List<String> lines = LINES_BY_CATEGORY.get(HorrorActionBarCategory.SLIP);
      if (lines != null && !lines.isEmpty()) {
         String raw = lines.get(random.nextInt(lines.size()));
         int sep = raw.indexOf("||");
         if (sep > 0 && sep + 2 < raw.length()) {
            return new String[]{raw.substring(0, sep).trim(), raw.substring(sep + 2).trim()};
         }
      }
      return new String[]{
         "The silence in the {biome} settled cleanly.",
         "The silence in the {biome} wasn't empty."
      };
   }

   private static HorrorActionBarCombo selectCombo(RandomSource random, EnumSet<HorrorActionBarCategory> matchedCategories) {
      List<HorrorActionBarCombo> candidates = new ArrayList<>();
      int totalWeight = 0;

      for (HorrorActionBarCombo combo : HorrorActionBarCombo.values()) {
         if (combo.matches(matchedCategories)) {
            List<String> lines = LINES_BY_CATEGORY.get(combo.pool());
            if (lines != null && !lines.isEmpty()) {
               candidates.add(combo);
               totalWeight += combo.pool().weight();
            }
         }
      }

      if (!candidates.isEmpty() && totalWeight > 0) {
         int roll = random.nextInt(totalWeight);
         int accumulated = 0;

         for (HorrorActionBarCombo combo : candidates) {
            accumulated += combo.pool().weight();
            if (roll < accumulated) {
               return combo;
            }
         }

         return candidates.get(candidates.size() - 1);
      } else {
         return null;
      }
   }

   private static HorrorActionBarCategory selectCategory(RandomSource random, EnumSet<HorrorActionBarCategory> matchedCategories) {
      List<HorrorActionBarCategory> candidates = new ArrayList<>();
      int totalWeight = 0;

      for (HorrorActionBarCategory category : matchedCategories) {
         List<String> lines = LINES_BY_CATEGORY.get(category);
         if (lines != null && !lines.isEmpty()) {
            candidates.add(category);
            totalWeight += category.weight();
         }
      }

      if (!candidates.isEmpty() && totalWeight > 0) {
         int roll = random.nextInt(totalWeight);
         int accumulated = 0;

         for (HorrorActionBarCategory category : candidates) {
            accumulated += category.weight();
            if (roll < accumulated) {
               return category;
            }
         }

         return candidates.get(candidates.size() - 1);
      } else {
         return HorrorActionBarCategory.GENERAL;
      }
   }

   static Component resolve(String rawLine, ServerPlayer contextPlayer, String playerName) {
      String result = rawLine;
      if (result.contains("{player}")) {
         String name = playerName != null ? playerName : "someone";
         result = result.replace("{player}", name);
      }

      if (result.contains("{biome}")) {
         result = result.replace("{biome}", resolveBiomeName(contextPlayer));
      }

      if (result.contains("{item}")) {
         result = result.replace("{item}", resolveHeldItemName(contextPlayer));
      }

      if (result.contains("{depth}")) {
         result = result.replace("{depth}", resolveDepthText(contextPlayer));
      }

      return Component.literal(result);
   }

   private static String resolveBiomeName(ServerPlayer contextPlayer) {
      if (contextPlayer == null) {
         return "someone";
      }

      Holder<Biome> biome = contextPlayer.level().getBiome(contextPlayer.blockPosition());
      return biome.unwrapKey().map(key -> titleCase(key.location().getPath())).orElse("someone");
   }

   private static String titleCase(String snakeCase) {
      String[] words = snakeCase.split("_");
      StringBuilder result = new StringBuilder();

      for (String word : words) {
         if (!word.isEmpty()) {
            if (!result.isEmpty()) {
               result.append(' ');
            }

            result.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
         }
      }

      return result.toString();
   }

   private static String resolveHeldItemName(ServerPlayer contextPlayer) {
      if (contextPlayer == null) {
         return "empty hands";
      }

      ItemStack held = contextPlayer.getMainHandItem();
      return held.isEmpty() ? "empty hands" : held.getHoverName().getString();
   }

   private static String resolveDepthText(ServerPlayer contextPlayer) {
      if (contextPlayer == null) {
         return "somewhere below the surface";
      }

      BlockPos pos = contextPlayer.blockPosition();
      HorrorActionBarCategory tier = HorrorActionBarSituations.depthTier(pos.getY());
      List<String> phrases = LINES_BY_CATEGORY.get(tier);
      return phrases != null && !phrases.isEmpty() ? phrases.get(contextPlayer.getRandom().nextInt(phrases.size())) : "somewhere below the surface";
   }

   private static Map<HorrorActionBarCategory, List<String>> load() {
      Map<HorrorActionBarCategory, List<String>> lines = new EnumMap<>(HorrorActionBarCategory.class);

      try (InputStream stream = HorrorActionBarLines.class.getResourceAsStream("/horroractionbar/lines.txt")) {
         if (stream == null) {
            LOGGER.error("Missing bundled resource {}, falling back to a single default line.", "/horroractionbar/lines.txt");
            return fallback();
         }

         HorrorActionBarCategory current = null;

         String line;
         try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            while ((line = reader.readLine()) != null) {
               String trimmed = line.trim();
               if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                  if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                     String key = trimmed.substring(1, trimmed.length() - 1).trim();
                     current = HorrorActionBarCategory.byKey(key);
                     if (current == null) {
                        LOGGER.error("Unrecognized {} category header '[{}]', its lines will be ignored.", "/horroractionbar/lines.txt", key);
                     }
                  } else if (current == null) {
                     LOGGER.error("Ignoring {} line found before any category header: {}", "/horroractionbar/lines.txt", trimmed);
                  } else {
                     lines.computeIfAbsent(current, unused -> new ArrayList<>()).add(trimmed);
                  }
               }
            }
         }
      } catch (IOException e) {
         LOGGER.error("Failed to read {}, falling back to a single default line.", "/horroractionbar/lines.txt", e);
         return fallback();
      }

      if (lines.getOrDefault(HorrorActionBarCategory.GENERAL, List.of()).isEmpty()) {
         LOGGER.error("{} has no usable [general] lines - it is the fallback category, so this should be fixed.", "/horroractionbar/lines.txt");
         return fallback();
      }

      for (HorrorActionBarCategory category : HorrorActionBarCategory.values()) {
         if (category.kind() == HorrorActionBarCategory.Kind.PHRASE && lines.getOrDefault(category, List.of()).isEmpty()) {
            LOGGER.error(
               "{} has no [{}] phrases - {{depth}} will read as \"{}\" at that depth tier until it does.",
               new Object[]{"/horroractionbar/lines.txt", category.key(), "somewhere below the surface"}
            );
         }
      }

      for (Entry<HorrorActionBarCategory, List<String>> entry : lines.entrySet()) {
         entry.setValue(Collections.unmodifiableList(entry.getValue()));
      }

      return Collections.unmodifiableMap(lines);
   }

   private static Map<HorrorActionBarCategory, List<String>> fallback() {
      Map<HorrorActionBarCategory, List<String>> fallback = new EnumMap<>(HorrorActionBarCategory.class);
      fallback.put(HorrorActionBarCategory.GENERAL, List.of("Something changed in the room just now."));
      return Collections.unmodifiableMap(fallback);
   }
}
