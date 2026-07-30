package com.horrortricks.horroractionbar;

import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.ModConfigSpec.BooleanValue;
import net.neoforged.neoforge.common.ModConfigSpec.Builder;
import net.neoforged.neoforge.common.ModConfigSpec.DoubleValue;
import net.neoforged.neoforge.common.ModConfigSpec.IntValue;

public final class HorrorActionBarConfig {
   private static final Builder BUILDER = new Builder();
   public static final BooleanValue ENABLED = BUILDER.comment("Master switch for the horror action bar effect.").define("enabled", true);
   public static final IntValue MIN_INTERVAL_TICKS = BUILDER.comment(
         new String[]{"Minimum ticks (20 ticks/second) between messages.", "Default of 12000 is 10 minutes."}
      )
      .defineInRange("minIntervalTicks", 12000, 20, Integer.MAX_VALUE);
   public static final IntValue MAX_INTERVAL_TICKS = BUILDER.comment(
         new String[]{"Maximum ticks (20 ticks/second) between messages.", "Default of 24000 is 20 minutes."}
      )
      .defineInRange("maxIntervalTicks", 24000, 20, Integer.MAX_VALUE);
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
   public static final ModConfigSpec SPEC = BUILDER.build();

   private HorrorActionBarConfig() {
   }

   static {
      BUILDER.push("general");
      BUILDER.pop();
   }
}
