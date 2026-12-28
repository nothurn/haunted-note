package com.horrortricks.phantomjoin;

import java.util.Optional;
import net.minecraft.server.MinecraftServer;

/** Stands in for the class of the same name in Uninvited, which is not installed while these tests run. */
public final class PhantomJoinGuest {
   public static Optional<String> name = Optional.empty();

   private PhantomJoinGuest() {
   }

   public static Optional<String> guestName(MinecraftServer server) {
      return name;
   }
}
