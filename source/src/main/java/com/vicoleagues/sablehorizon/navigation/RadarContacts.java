package com.vicoleagues.sablehorizon.navigation;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.holding.GlobalSavedSubLevelPointer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;

/** Radar remembers native storage pointers even after a vehicle loses its flight binding. */
public final class RadarContacts extends SavedData {
    private static final Factory<RadarContacts> FACTORY=new Factory<>(RadarContacts::new,RadarContacts::load);
    public static final int LIMIT=1024;
    public final Map<UUID,Contact> contacts=new LinkedHashMap<>();
    public static final class Contact {
        public final UUID id;
        public final String dimension;
        public String name="";
        public UUID railRoot;
        public int cars;
        public double x,y,z;
        public GlobalSavedSubLevelPointer pointer;
        public ChunkPos holdingChunk;
        Contact(UUID id,String dimension){this.id=id;this.dimension=dimension;}
    }
    public static RadarContacts get(MinecraftServer server){
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY,"sablehorizon_radar");
    }
    public void remove(UUID id){if(contacts.remove(id)!=null)setDirty();}
    public void sample(ServerLevel level){
        for(var raw:SubLevelContainer.getContainer(level).getAllSubLevels())if(raw instanceof ServerSubLevel sub&&!sub.isRemoved())remember(sub);
    }
    /** Retain per-body recovery pointers. Grouping only affects the display. */
    void group(net.minecraft.server.level.ServerLevel level, java.util.List<com.vicoleagues.sablehorizon.compat.RailIntegration.FleetRow> fleet) {
        var live=new java.util.HashMap<UUID,com.vicoleagues.sablehorizon.compat.RailIntegration.FleetRow>();
        for(var train:fleet)for(var id:train.members())live.put(id,train);
        for(var raw:SubLevelContainer.getContainer(level).getAllSubLevels())if(raw instanceof ServerSubLevel body&&!body.isRemoved()){
            var c=contacts.get(body.getUniqueId());
            if(c==null)continue;
            var t=live.get(c.id);
            c.railRoot=t==null?null:t.root();
            c.cars=t==null?0:t.members().size();
        }
    }
    public void remember(ServerSubLevel sub){
            var level=sub.getLevel();
            var contact=contacts.get(sub.getUniqueId());
            if(contact==null){if(contacts.size()>=LIMIT)return;contact=new Contact(sub.getUniqueId(),level.dimension().location().toString());contacts.put(contact.id,contact);}
            contact.name=NavigationService.vehicleName(sub);
            var point=sub.logicalPose().position();contact.x=point.x();contact.y=point.y();contact.z=point.z();
            if(sub.getLastSerializationPointer()!=null)contact.pointer=sub.getLastSerializationPointer();
            setDirty();
    }
    public void unloaded(ServerSubLevel sub,ChunkPos chunk){remember(sub);var contact=contacts.get(sub.getUniqueId());if(contact!=null){contact.holdingChunk=chunk;setDirty();}}
    public void stored(ServerLevel level,UUID id,org.joml.Vector3dc point,GlobalSavedSubLevelPointer pointer){
        if(pointer==null)return;
        var contact=contacts.get(id);
        if(contact==null){if(contacts.size()>=LIMIT)return;contact=new Contact(id,level.dimension().location().toString());contact.name="载具 "+id.toString().substring(0,8);contacts.put(id,contact);}
        contact.pointer=pointer;contact.holdingChunk=pointer.chunkPos();contact.x=point.x();contact.y=point.y();contact.z=point.z();setDirty();
        var data=NavigationData.get(level);var binding=data.bindings.get(id);if(binding!=null){binding.pointer=pointer;data.setDirty();}
    }
    @Override public CompoundTag save(CompoundTag root,HolderLookup.Provider registries){
        var rows=new ListTag();
        for(var contact:contacts.values()){
            var row=new CompoundTag();row.putUUID("Id",contact.id);row.putString("Dimension",contact.dimension);row.putString("Name",contact.name);
            row.putDouble("X",contact.x);row.putDouble("Y",contact.y);row.putDouble("Z",contact.z);
            if(contact.railRoot!=null){row.putUUID("RailRoot",contact.railRoot);row.putInt("Cars",contact.cars);}
            if(contact.pointer!=null){row.putLong("Chunk",contact.pointer.chunkPos().toLong());row.putShort("Storage",contact.pointer.storageIndex());row.putShort("SubIndex",contact.pointer.subLevelIndex());}
            if(contact.holdingChunk!=null)row.putLong("HoldingChunk",contact.holdingChunk.toLong());
            rows.add(row);
        }
        root.put("Contacts",rows);return root;
    }
    private static RadarContacts load(CompoundTag root,HolderLookup.Provider registries){
        var data=new RadarContacts();var rows=root.getList("Contacts",Tag.TAG_COMPOUND);
        for(int i=0;i<Math.min(rows.size(),LIMIT);i++)try{
            var row=rows.getCompound(i);String dimension=row.getString("Dimension");
            if(net.minecraft.resources.ResourceLocation.tryParse(dimension)==null)continue;
            var contact=new Contact(row.getUUID("Id"),dimension);contact.name=row.getString("Name");
            contact.x=row.getDouble("X");contact.y=row.getDouble("Y");contact.z=row.getDouble("Z");
            if(!Double.isFinite(contact.x+contact.y+contact.z)||contact.name.length()>128)continue;
            if(row.hasUUID("RailRoot")){contact.railRoot=row.getUUID("RailRoot");contact.cars=Math.clamp(row.getInt("Cars"),1,32);}
            if(row.contains("Chunk"))contact.pointer=new GlobalSavedSubLevelPointer(new ChunkPos(row.getLong("Chunk")),row.getShort("Storage"),row.getShort("SubIndex"));
            if(row.contains("HoldingChunk"))contact.holdingChunk=new ChunkPos(row.getLong("HoldingChunk"));
            data.contacts.put(contact.id,contact);
        }catch(RuntimeException ignored){}
        return data;
    }
}
