package com.horrortricks.horroractionbar;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig.Type;
import org.slf4j.Logger;

@Mod("horroractionbar")
public class HorrorActionBarMod {
   public static final String MOD_ID = "horroractionbar";
   private static final Logger LOGGER = LogUtils.getLogger();

   public HorrorActionBarMod(IEventBus modEventBus, ModContainer modContainer) {
      modContainer.registerConfig(Type.COMMON, HorrorActionBarConfig.SPEC);
      LOGGER.info("Horror Action Bar initialized.");
   }
}
