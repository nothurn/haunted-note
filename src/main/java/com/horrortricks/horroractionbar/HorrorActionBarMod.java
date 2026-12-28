package com.horrortricks.horroractionbar;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig.Type;
import net.neoforged.fml.event.config.ModConfigEvent;
import org.slf4j.Logger;

@Mod("horroractionbar")
public class HorrorActionBarMod {
   public static final String MOD_ID = "horroractionbar";
   private static final Logger LOGGER = LogUtils.getLogger();

   public HorrorActionBarMod(IEventBus modEventBus, ModContainer modContainer) {
      modEventBus.addListener(HorrorActionBarMod::onConfigLoad);
      modContainer.registerConfig(Type.COMMON, HorrorActionBarConfig.SPEC);
      LOGGER.info("Horror Action Bar initialized.");
   }

   private static void onConfigLoad(ModConfigEvent.Loading event) {
      if (event.getConfig().getSpec() == HorrorActionBarConfig.SPEC) {
         HorrorActionBarConfig.migrateLegacyDefaultsIfNeeded();
      }
   }
}
