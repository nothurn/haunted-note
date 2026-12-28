package com.horrortricks.horroractionbar;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** How far every player is in the story, and where the camps stand. Saved with the world. */
final class HorrorActionBarNoteData extends SavedData {
   private static final String FILE_NAME = "horroractionbar_notes";
   private final Map<UUID, Progress> players = new HashMap<>();
   private final List<Camp> camps = new ArrayList<>();

   static HorrorActionBarNoteData get(MinecraftServer server) {
      return server.overworld().getDataStorage()
         .computeIfAbsent(new SavedData.Factory<>(HorrorActionBarNoteData::new, HorrorActionBarNoteData::load, null), FILE_NAME);
   }

   Progress progress(UUID id) {
      return this.players.computeIfAbsent(id, unused -> new Progress());
   }

   void reset(UUID id) {
      this.players.remove(id);
      this.setDirty();
   }

   List<Camp> camps() {
      return this.camps;
   }

   static HorrorActionBarNoteData load(CompoundTag tag, HolderLookup.Provider registries) {
      HorrorActionBarNoteData data = new HorrorActionBarNoteData();
      ListTag players = tag.getList("players", Tag.TAG_COMPOUND);
      for (int i = 0; i < players.size(); i++) {
         CompoundTag entry = players.getCompound(i);
         if (entry.hasUUID("id")) {
            data.players.put(entry.getUUID("id"), Progress.load(entry));
         }
      }
      ListTag camps = tag.getList("camps", Tag.TAG_COMPOUND);
      for (int i = 0; i < camps.size(); i++) {
         CompoundTag entry = camps.getCompound(i);
         data.camps.add(new Camp(BlockPos.of(entry.getLong("pos")), BlockPos.of(entry.getLong("barrel"))));
      }
      return data;
   }

   @Override
   public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
      ListTag players = new ListTag();
      for (Entry<UUID, Progress> entry : this.players.entrySet()) {
         CompoundTag player = entry.getValue().save();
         player.putUUID("id", entry.getKey());
         players.add(player);
      }
      tag.put("players", players);
      ListTag camps = new ListTag();
      for (Camp camp : this.camps) {
         CompoundTag entry = new CompoundTag();
         entry.putLong("pos", camp.pos().asLong());
         entry.putLong("barrel", camp.barrel().asLong());
         camps.add(entry);
      }
      tag.put("camps", camps);
      return tag;
   }

   record Camp(BlockPos pos, BlockPos barrel) {
   }

   static final class Progress {
      /** Story notes this player has already been given, 0 to 12. */
      int found;
      /** One bit for every single note already used while the story is switched off. */
      int looseUsed;
      /** Overworld game time from which on the next note may turn up, or -1 before it was rolled. */
      long nextNote = -1L;
      /** Overworld chest of the last note, stands in for the bed of somebody who never slept. */
      BlockPos lastChest;
      BlockPos camp;
      int campTries;

      private static Progress load(CompoundTag tag) {
         Progress progress = new Progress();
         progress.found = tag.getInt("found");
         progress.looseUsed = tag.getInt("looseUsed");
         progress.nextNote = tag.getLong("nextNote");
         progress.lastChest = tag.contains("lastChest") ? BlockPos.of(tag.getLong("lastChest")) : null;
         progress.camp = tag.contains("camp") ? BlockPos.of(tag.getLong("camp")) : null;
         progress.campTries = tag.getInt("campTries");
         return progress;
      }

      private CompoundTag save() {
         CompoundTag tag = new CompoundTag();
         tag.putInt("found", this.found);
         tag.putInt("looseUsed", this.looseUsed);
         tag.putLong("nextNote", this.nextNote);
         if (this.lastChest != null) {
            tag.putLong("lastChest", this.lastChest.asLong());
         }
         if (this.camp != null) {
            tag.putLong("camp", this.camp.asLong());
         }
         tag.putInt("campTries", this.campTries);
         return tag;
      }
   }
}
