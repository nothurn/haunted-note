package com.horrortricks.horroractionbar;

import java.util.Locale;

enum HorrorActionBarCategory {
   GENERAL("general", 0, HorrorActionBarCategory.Kind.FALLBACK),
   NIGHT("night", 2, HorrorActionBarCategory.Kind.SITUATIONAL),
   LONG_SESSION("long_session", 3, HorrorActionBarCategory.Kind.SITUATIONAL),
   STILL("still", 3, HorrorActionBarCategory.Kind.SITUATIONAL),
   UNDERGROUND("underground", 4, HorrorActionBarCategory.Kind.SITUATIONAL),
   ALONE("alone", 5, HorrorActionBarCategory.Kind.SITUATIONAL),
   LOW_HEALTH("low_health", 6, HorrorActionBarCategory.Kind.SITUATIONAL),
   DEEP("deep", 5, HorrorActionBarCategory.Kind.SITUATIONAL),
   DEEP_NIGHT("deep_night", 4, HorrorActionBarCategory.Kind.SITUATIONAL),
   MOUNTAIN("mountain", 5, HorrorActionBarCategory.Kind.SITUATIONAL),
   VOID_EDGE("void_edge", 6, HorrorActionBarCategory.Kind.SITUATIONAL),
   CONTAINER_NIGHT("container_night", 7, HorrorActionBarCategory.Kind.SITUATIONAL),
   POST_WAKE("post_wake", 7, HorrorActionBarCategory.Kind.SITUATIONAL),
   MOUNTAIN_NIGHT("mountain_night", 6, HorrorActionBarCategory.Kind.COMBO),
   MOUNTAIN_ALONE("mountain_alone", 6, HorrorActionBarCategory.Kind.COMBO),
   DEEP_MIDNIGHT("deep_midnight", 7, HorrorActionBarCategory.Kind.COMBO),
   DEEP_ALONE("deep_alone", 6, HorrorActionBarCategory.Kind.COMBO),
   DEPTH_SHALLOW("depth_shallow", 0, HorrorActionBarCategory.Kind.PHRASE),
   DEPTH_BURIED("depth_buried", 0, HorrorActionBarCategory.Kind.PHRASE),
   DEPTH_DEEP("depth_deep", 0, HorrorActionBarCategory.Kind.PHRASE),
   DEPTH_ABYSSAL("depth_abyssal", 0, HorrorActionBarCategory.Kind.PHRASE),
   RESPAWN("respawn", 0, HorrorActionBarCategory.Kind.TRIGGERED),
   SLIP("slip", 0, HorrorActionBarCategory.Kind.TRIGGERED);

   private final String key;
   private final int weight;
   private final HorrorActionBarCategory.Kind kind;

   HorrorActionBarCategory(String key, int weight, HorrorActionBarCategory.Kind kind) {
      this.key = key;
      this.weight = weight;
      this.kind = kind;
   }

   String key() {
      return this.key;
   }

   int weight() {
      return this.weight;
   }

   HorrorActionBarCategory.Kind kind() {
      return this.kind;
   }

   boolean debugSelectable() {
      return this.kind == HorrorActionBarCategory.Kind.SITUATIONAL
         || this.kind == HorrorActionBarCategory.Kind.FALLBACK
         || this.kind == HorrorActionBarCategory.Kind.COMBO;
   }

   static HorrorActionBarCategory byKey(String key) {
      if (key == null) {
         return null;
      }

      String normalized = key.trim().toLowerCase(Locale.ROOT);

      for (HorrorActionBarCategory category : values()) {
         if (category.key.equals(normalized)) {
            return category;
         }
      }

      return null;
   }

   enum Kind {
      SITUATIONAL,
      FALLBACK,
      TRIGGERED,
      COMBO,
      PHRASE;
   }
}
