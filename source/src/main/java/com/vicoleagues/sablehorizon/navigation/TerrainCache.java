package com.vicoleagues.sablehorizon.navigation;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Server-thread ownership. No generation, region tickets or blocking future waits. */
public final class TerrainCache {
    private static final int CAP=1024, TTL=1200, RETRY=80;
    private static final Map<ServerLevel,TerrainCache> worlds=new IdentityHashMap<>();
    private static final class Tile {
        SimpleBitStorage heights;
        CompletableFuture<SimpleBitStorage> read;
        long expires, requested, refreshed;
        double priority;
    }
    private final LinkedHashMap<Long,Tile> tiles=new LinkedHashMap<>(128,.75f,true);
    private record Seen(java.lang.ref.WeakReference<LevelChunk> chunk,long tick){}
    private final Map<Long,Seen> recent=new HashMap<>();
    private final ArrayList<CompletableFuture<?>> outstanding=new ArrayList<>();
    private long reads, hits, misses, scans, time, invalidations, captures;
    private int peak;
    public static TerrainCache of(ServerLevel level){return worlds.computeIfAbsent(level,k->new TerrainCache());}
    public static void clear(Object level){worlds.remove(level);}
    public static void clearAll(){worlds.clear();}
    public void sample(long ns,int columns){scans++;time+=ns;peak=Math.max(peak,columns);}
    public String summary(){return "loads="+invalidations+" captures="+captures+" tiles="+tiles.size()+" reads="+reads+" pending="+outstanding.size()+" hits="+hits+" misses="+misses+" scans="+scans+" peak="+peak+" meanUs="+time/1000.0/Math.max(1,scans);}

    public static void loaded(ChunkEvent.Load e){
        if(e.getLevel() instanceof ServerLevel level && level.getServer().isSameThread()){
            var cache=worlds.get(level);
            if(cache!=null){
                long key=e.getChunk().getPos().toLong();
                if(cache.tiles.remove(key)!=null){cache.invalidations++;if(e.getChunk() instanceof LevelChunk c)cache.live(key,level.getGameTime(),c);}
            }
        }
    }
    public static void unloaded(ChunkEvent.Unload e){
        if(!(e.getLevel() instanceof ServerLevel level)||!level.getServer().isSameThread()||!(e.getChunk() instanceof LevelChunk chunk))return;
        var cache=worlds.get(level);
        if(cache==null)return;
        long key=chunk.getPos().toLong();
        boolean tracked=cache.tiles.remove(key)!=null;
        if(cache.recent.remove(key)==null&&!tracked)return;
        cache.capture(level,key,chunk);
    }
    private void capture(ServerLevel level,long key,LevelChunk chunk){
        var t=new Tile();
        var map=new SimpleBitStorage(Mth.ceillog2(level.getHeight()+1),256);
        for(int i=0;i<256;i++)map.set(i,chunk.getHeight(Heightmap.Types.MOTION_BLOCKING,i&15,i>>4)+1-level.getMinBuildHeight());
        t.heights=map;t.expires=level.getGameTime()+TTL;
        captures++;put(key,t);
    }
    private void put(long key,Tile tile){
        if(tiles.size()>=CAP)tiles.pollFirstEntry();
        tiles.put(key,tile);
    }
    void live(long key,long now,LevelChunk chunk){
        tiles.remove(key);
        var seen=recent.get(key);
        if(seen==null||seen.chunk.get()!=chunk||now-seen.tick>40){
            if(seen!=null||recent.size()<CAP)recent.put(key,new Seen(new java.lang.ref.WeakReference<>(chunk),now));
        }
    }
    SimpleBitStorage lookup(ServerLevel level,long key,long now,double priority){
        // A full chunk can leave getChunkNow before ChunkEvent.Unload. Use its last live
        // heightmap during this gap, never an older on-disk copy of an unsaved edit.
        var seen=recent.get(key);
        if(seen!=null && !tiles.containsKey(key)){
            var chunk=seen.chunk.get();
            if(chunk!=null)capture(level,key,chunk);
        }
        Tile t=tiles.get(key);
        if(t==null){t=new Tile();t.requested=now;t.priority=priority;put(key,t);}
        if(t.read!=null && t.read.isDone()){
            t.heights=t.read.getNow(null);t.read=null;
            t.expires=now+(t.heights==null?RETRY:TTL);
        }
        t.refreshed=now;
        if(t.heights!=null && now<t.expires){hits++;return t.heights;}
        if(t.heights!=null){t.heights=null;t.requested=now;t.priority=priority;}
        t.priority=Math.min(t.priority,priority);
        misses++;return null;
    }
    // Dispatch at end of tick after all dimensions have submitted their nearest unknown columns.
    public static void dispatch(ServerTickEvent.Post e){
        int busy=0;
        for(var cache:worlds.values()){
            cache.outstanding.removeIf(CompletableFuture::isDone);
            busy+=cache.outstanding.size();
        }
        for(int i=0;i<2 && busy+i<8;i++){
            ServerLevel best=null; Tile next=null;long key=0;double score=Double.POSITIVE_INFINITY;
            for(var entry:worlds.entrySet()){
                var level=entry.getKey();
                long now=level.getGameTime();
                var cache=entry.getValue();
                if(i==0 && now%100==0){
                    cache.recent.values().removeIf(last->now-last.tick>100);
                    cache.tiles.values().removeIf(t->now-Math.max(t.refreshed,t.expires)>TTL);
                }
                for(var kv:cache.tiles.entrySet()){
                    var t=kv.getValue();
                    if(t.read!=null||now-t.refreshed>8)continue;
                    if(t.heights==null?now<t.expires:now+120<t.expires)continue;
                    double rank=t.heights==null?t.priority-(now-t.requested)*.5:80+t.expires-now;
                    if(rank<score){best=level;score=rank;next=t;key=kv.getKey();}
                }
            }
            if(next==null)return;
            of(best).start(best,key,next);
        }
    }
    private void start(ServerLevel level,long key,Tile t){
        int bits=Mth.ceillog2(level.getHeight()+1);
        var pos=new ChunkPos(key);
        reads++;
        try{
            t.read=level.getChunkSource().chunkMap.read(pos).thenApply(data->{
                if(data.isEmpty())return null;
                var tag=data.get();
                if(!"minecraft:full".equals(tag.getString("Status")) || tag.getInt("xPos")!=pos.x || tag.getInt("zPos")!=pos.z)return null;
                long[] raw=tag.getCompound("Heightmaps").getLongArray("MOTION_BLOCKING");
                return raw.length==0?null:new SimpleBitStorage(bits,256,raw);
            }).exceptionally(error->null);
            outstanding.add(t.read);
        }catch(RuntimeException ex){t.expires=level.getGameTime()+RETRY;}
    }
}
