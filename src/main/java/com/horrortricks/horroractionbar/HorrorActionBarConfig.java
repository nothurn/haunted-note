package com.horrortricks.horroractionbar;

import com.mojang.logging.LogUtils;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.ModConfigSpec.BooleanValue;
import net.neoforged.neoforge.common.ModConfigSpec.Builder;
import net.neoforged.neoforge.common.ModConfigSpec.DoubleValue;
import net.neoforged.neoforge.common.ModConfigSpec.IntValue;

public final class HorrorActionBarConfig {
   private static final Builder BUILDER = new Builder();

   public static final IntValue CONFIG_SCHEMA_VERSION = BUILDER.comment(
         "Internal config schema version for one-time safe default migrations (do not lower)."
      )
      .defineInRange("configSchemaVersion", 1, 1, 100);

   public static final BooleanValue ENABLED = BUILDER.comment("Master switch for the horror action bar effect.").define("enabled", true);

   public static final IntValue MIN_INTERVAL_TICKS = BUILDER.comment(
         new String[]{"Minimum ticks (20 ticks/second) between messages.", "Default of 7200 is 6 minutes."}
      )
      .defineInRange("minIntervalTicks", 7200, 20, Integer.MAX_VALUE);

   public static final IntValue MAX_INTERVAL_TICKS = BUILDER.comment(
         new String[]{"Maximum ticks (20 ticks/second) between messages.", "Default of 15600 is 13 minutes."}
      )
      .defineInRange("maxIntervalTicks", 15600, 20, Integer.MAX_VALUE);

   public static final IntValue DISPLAY_TICKS = BUILDER.comment(
         new String[]{
            "How long (in ticks, 20/second) a message is kept visible in the action bar.",
            "Vanilla's own default is only 60 ticks (3 seconds, and only ~2 of those fully",
            "opaque before it starts fading) - this mod re-sends the same message every 40",
            "ticks for as long as needed to reach this duration, since each send resets",
            "vanilla's own fade timer. Default of 200 is 10 seconds."
         }
      )
      .defineInRange("displayTicks", 200, 60, Integer.MAX_VALUE);

   public static final BooleanValue BROADCAST_TO_ALL = BUILDER.comment(
         new String[]{
            "If true, one shared timer sends a single message visible to every online player.",
            "If false, each player has their own independent timer and only sees their own messages."
         }
      )
      .define("broadcastToAll", true);

   public static final BooleanValue USE_PLAYER_NAME = BUILDER.comment(
         new String[]{
            "If true, a line's optional {player} placeholder is filled with a real player name",
            "(the recipient's own name in per-player mode, or a random online player's name when",
            "broadcasting). If false, {player} is replaced with a neutral word instead."
         }
      )
      .define("usePlayerName", true);

   public static final BooleanValue RESPAWN_TRIGGER_ENABLED = BUILDER.comment(
         "If true, a short while after respawning from death, the player gets one note from a small dedicated respawn-only pool."
      )
      .define("respawnTriggerEnabled", true);

   public static final DoubleValue GLITCH_CHANCE = BUILDER.comment(
         new String[]{
            "Chance, per note shown (any trigger path), that its text first renders garbled or",
            "mirrored for a couple ticks before snapping to the real text for the normal display",
            "duration - purely visual, the underlying line is always the same either way."
         }
      )
      .defineInRange("glitchChance", 0.08, 0.0, 1.0);

   public static final BooleanValue TWO_BEAT_SLIP_ENABLED = BUILDER.comment(
         "If true, notes occasionally appear as a calm 1.4-second observation that quietly shifts into a darker correction."
      )
      .define("twoBeatSlipEnabled", true);

   public static final DoubleValue TWO_BEAT_SLIP_CHANCE = BUILDER.comment(
         "Probability (0.0-1.0) that a scheduled action bar note plays as a 2-beat correction slip."
      )
      .defineInRange("twoBeatSlipChance", 0.20, 0.0, 1.0);

   public static final BooleanValue CHEST_NOTES_ENABLED = BUILDER.comment(
         new String[]{
            "If true, a written note sometimes lies in a free slot of a chest the player has not opened for a while.",
            "Never in loot chests, chests with hoppers or comparators, or chests on land where the player may not build."
         }
      )
      .define("chestNotesEnabled", true);

   public static final BooleanValue NOTE_STORY_ENABLED = BUILDER.comment(
         new String[]{
            "If true, the notes in chests tell a story in twelve parts, in order and for every player on their own.",
            "If false, they are single lines that have nothing to do with each other."
         }
      )
      .define("noteStoryEnabled", true);

   public static final BooleanValue ABANDONED_CAMP_ENABLED = BUILDER.comment(
         new String[]{
            "If true, the last note of the story names a place, and an abandoned camp really stands there.",
            "It is only built on untouched land. Without a suitable spot, or if false, the story ends differently."
         }
      )
      .define("abandonedCampEnabled", true);

   public static final IntValue NOTE_MIN_DAYS = BUILDER.comment(
         "Minimum in-game days (20 minutes each) between two notes in chests, for every player on their own."
      )
      .defineInRange("noteMinDays", 3, 1, 365);

   public static final IntValue NOTE_MAX_DAYS = BUILDER.comment(
         "Maximum in-game days (20 minutes each) between two notes in chests."
      )
      .defineInRange("noteMaxDays", 6, 1, 365);

   public static final IntValue NOTE_CHEST_UNOPENED_DAYS = BUILDER.comment(
         "How many in-game days the player must have left a chest closed before a note can lie in it."
      )
      .defineInRange("noteChestUnopenedDays", 2, 0, 365);

   public static final ModConfigSpec SPEC = BUILDER.build();

   private HorrorActionBarConfig() {
   }

   public static void migrateLegacyDefaultsIfNeeded() {
      if (!SPEC.isLoaded()) {
         return;
      }
      int schema = CONFIG_SCHEMA_VERSION.get();
      if (schema < 2) {
         // Only the untouched pair. If one of them was changed, the other one was kept on purpose.
         if (MIN_INTERVAL_TICKS.get() == 12000 && MAX_INTERVAL_TICKS.get() == 24000) {
            MIN_INTERVAL_TICKS.set(7200);
            MAX_INTERVAL_TICKS.set(15600);
         }
         CONFIG_SCHEMA_VERSION.set(2);
         try {
            SPEC.save();
         } catch (RuntimeException e) {
            // A write-protected file must not stop the game. The new values apply anyway.
            LogUtils.getLogger().warn("Could not save the updated defaults", e);
         }
      }
   }
}
