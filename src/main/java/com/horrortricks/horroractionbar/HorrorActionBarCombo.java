package com.horrortricks.horroractionbar;

import java.util.EnumSet;

enum HorrorActionBarCombo {
   MOUNTAIN_NIGHT(HorrorActionBarCategory.MOUNTAIN, HorrorActionBarCategory.NIGHT, HorrorActionBarCategory.MOUNTAIN_NIGHT),
   MOUNTAIN_ALONE(HorrorActionBarCategory.MOUNTAIN, HorrorActionBarCategory.ALONE, HorrorActionBarCategory.MOUNTAIN_ALONE),
   DEEP_MIDNIGHT(HorrorActionBarCategory.DEEP, HorrorActionBarCategory.DEEP_NIGHT, HorrorActionBarCategory.DEEP_MIDNIGHT),
   DEEP_ALONE(HorrorActionBarCategory.DEEP, HorrorActionBarCategory.ALONE, HorrorActionBarCategory.DEEP_ALONE);

   private final HorrorActionBarCategory first;
   private final HorrorActionBarCategory second;
   private final HorrorActionBarCategory pool;

   HorrorActionBarCombo(HorrorActionBarCategory first, HorrorActionBarCategory second, HorrorActionBarCategory pool) {
      this.first = first;
      this.second = second;
      this.pool = pool;
   }

   HorrorActionBarCategory pool() {
      return this.pool;
   }

   boolean matches(EnumSet<HorrorActionBarCategory> matchedCategories) {
      return matchedCategories.contains(this.first) && matchedCategories.contains(this.second);
   }
}
