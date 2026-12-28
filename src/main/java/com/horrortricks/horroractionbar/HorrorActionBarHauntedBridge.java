package com.horrortricks.horroractionbar;

import java.lang.reflect.Method;
import java.util.Optional;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.ModList;

final class HorrorActionBarHauntedBridge {
   private static volatile boolean initialized = false;
   private static Method isMasterEnabledMethod;
   private static Method getGlobalIntensityMethod;
   private static Method scaleIntervalTicksMethod;
   private static volatile boolean guestInitialized = false;
   private static Method guestNameMethod;

   private HorrorActionBarHauntedBridge() {
   }

   private static void ensureInit() {
      if (initialized) {
         return;
      }
      initialized = true;
      if (!ModList.get().isLoaded("hauntedcore")) {
         return;
      }
      try {
         Class<?> cfg = Class.forName("com.horrortricks.hauntedcore.HauntedCoreConfig");
         isMasterEnabledMethod = cfg.getMethod("isMasterEnabled");
         getGlobalIntensityMethod = cfg.getMethod("getGlobalIntensity");
         scaleIntervalTicksMethod = cfg.getMethod("scaleIntervalTicks", int.class);
      } catch (ReflectiveOperationException ignored) {
         isMasterEnabledMethod = null;
         getGlobalIntensityMethod = null;
         scaleIntervalTicksMethod = null;
      }
   }

   static boolean isAutoTriggerAllowed() {
      ensureInit();
      if (isMasterEnabledMethod == null || getGlobalIntensityMethod == null) {
         return true;
      }
      try {
         boolean enabled = (Boolean) isMasterEnabledMethod.invoke(null);
         double intensity = (Double) getGlobalIntensityMethod.invoke(null);
         return enabled && intensity > 0.0;
      } catch (ReflectiveOperationException ignored) {
         return true;
      }
   }

   /** The name of the regular guest from Uninvited, if that mod is installed and this world has one. */
   static Optional<String> guestName(MinecraftServer server) {
      if (!guestInitialized) {
         guestInitialized = true;
         try {
            guestNameMethod = Class.forName("com.horrortricks.phantomjoin.PhantomJoinGuest").getMethod("guestName", MinecraftServer.class);
         } catch (ReflectiveOperationException | LinkageError ignored) {
            guestNameMethod = null;
         }
      }
      if (guestNameMethod == null) {
         return Optional.empty();
      }
      try {
         return guestNameMethod.invoke(null, server) instanceof Optional<?> name
            ? name.map(Object::toString).filter(text -> !text.isBlank())
            : Optional.empty();
      } catch (ReflectiveOperationException ignored) {
         return Optional.empty();
      }
   }

   static int scaleIntervalTicks(int baseTicks) {
      ensureInit();
      if (scaleIntervalTicksMethod == null) {
         return Math.max(20, baseTicks);
      }
      try {
         return (Integer) scaleIntervalTicksMethod.invoke(null, baseTicks);
      } catch (ReflectiveOperationException ignored) {
         return Math.max(20, baseTicks);
      }
   }
}
