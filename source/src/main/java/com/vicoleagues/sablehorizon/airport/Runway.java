package com.vicoleagues.sablehorizon.airport;

import java.util.List;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.AABB;

/** A station owns one runway. Each side has a taxi circuit and one stand.
 * An aircraft follows a single circuit in its own local coordinates (layout 0).
 * Positive transverse coordinates are right of the takeoff heading. */
public record Runway(BlockPos start, BlockPos end, int stand, int lane, int back, int orbit,
                     int width, int layout, List<Guide> guides) {
    public record Guide(int s,int offset) {}
    public static final int MAX_GUIDES=4;
    public static final int SINGLE=0, PARALLEL=1, RECIPROCAL=2;

    public Runway {
        start=start.immutable();
        end=end.immutable();
        long dx=(long)end.getX()-start.getX(), dz=(long)end.getZ()-start.getZ();
        long length=Math.abs(dx)+Math.abs(dz);
        if(start.getY()!=end.getY() || dx!=0&&dz!=0 || length<224 || length>512)
            throw new IllegalArgumentException("跑道两端须同高、正南北或东西方向，间距 224–512 格");
        if(Math.abs((long)lane)<56 || Math.abs((long)lane)>96 || lane%2!=0)
            throw new IllegalArgumentException("平行滑行道左右间距须为 56–96 的偶数，左侧填负数");
        if(width<15 || width>63 || width%2==0 || width+8>Math.abs(lane))
            throw new IllegalArgumentException("宽度须为 15–63 的奇数，滑行道间距至少比宽度大 8 格");
        int entry=Math.abs(lane)/2+width/2+1;
        if(length-2*entry<104)throw new IllegalArgumentException("滑跑段不足 104 格，请延长跑道或减小滑行道间距");
        if(stand<entry+24 || stand>length-entry-24)
            throw new IllegalArgumentException("等待位须在滑行道直段内，距两弯各至少 24 格");
        if(back<250 || back>768 || Math.abs((long)orbit)<124 || Math.abs((long)orbit)>320)
            throw new IllegalArgumentException("五边长度 250–768 格，盘旋半径 124–320 格，左侧填负数");
        if(layout<0 || layout>2 || guides.size()>MAX_GUIDES)
            throw new IllegalArgumentException("请选择有效机位布局，最多 4 个引导点");
        guides=List.copyOf(guides);
        int before=entry,offset=0;
        for(var guide:guides){
            if(guide.s<=before || guide.s>=length-entry || guide.offset< -24 || guide.offset>24
                    || Math.abs(lane)+guide.offset<width+8)
                throw new IllegalArgumentException("引导点纵距须递增并在两弯之间，偏移限 ±24 格且不可侵入跑道");
            if(before<stand && guide.s>=stand){
                validateSpan(stand-before,offset);
                before=stand;offset=0;
            }
            validateSpan(guide.s-before,guide.offset-offset);
            before=guide.s;offset=guide.offset;
        }
        if(!guides.isEmpty())validateSpan((before<stand?stand:(int)length-entry)-before,offset);
    }
    private static void validateSpan(int length,int change){
        if(length<16 || Math.abs(change)*3>length)
            throw new IllegalArgumentException("引导点之间及距弯道、机位需至少 16 格，纵距至少为偏移变化的 3 倍");
    }
    public Runway(BlockPos start,BlockPos end,int stand,int lane,int back,int orbit){
        this(start,end,stand,lane,back,orbit,23,SINGLE,List.of());
    }
    public Runway(BlockPos start,BlockPos end){this(start,end,84,64,280,144);}
    public Runway primary(){return layout==SINGLE?this:new Runway(start,end,stand,lane,back,orbit,width,SINGLE,guides);}
    public Runway alternate(){
        return switch(layout){
            case PARALLEL -> new Runway(start,end,stand,-lane,back,orbit,width,SINGLE,guides);
            case RECIPROCAL -> new Runway(end,start,stand,lane,back,orbit,width,SINGLE,guides);
            default -> null;
        };
    }
    /** Check a persisted or live circuit without constructing another runway per tick. */
    public int side(Runway arm){
        if(arm==null || stand!=arm.stand || back!=arm.back || orbit!=arm.orbit
                || width!=arm.width || !guides.equals(arm.guides))return -1;
        if(start.equals(arm.start) && end.equals(arm.end)){
            if(lane==arm.lane)return 0;
            if(layout==PARALLEL && lane==-arm.lane)return 1;
        }
        return layout==RECIPROCAL && lane==arm.lane && start.equals(arm.end) && end.equals(arm.start)?1:-1;
    }
    public int length(){return start.distManhattan(end);}
    public Direction direction(){return Direction.fromDelta(Integer.signum(end.getX()-start.getX()),0,Integer.signum(end.getZ()-start.getZ()));}
    public int dx(){return Integer.signum(end.getX()-start.getX());}
    public int dz(){return Integer.signum(end.getZ()-start.getZ());}
    public int floor(){return start.getY()+1;}
    public int margin(){return width/2;}
    public int radius(){return Math.abs(lane)/2;}
    public int entry(){return radius()+margin()+1;}
    public int exit(){return length()-entry();}
    public int hand(){return Integer.signum(lane);}
    public double bearing(){return Math.atan2(dx(),-dz());}
    public double along(double x,double z){return dx()*(x-start.getX()-.5)+dz()*(z-start.getZ()-.5);}
    public double right(double x,double z){return dx()*(z-start.getZ()-.5)-dz()*(x-start.getX()-.5);}
    public BlockPos point(int s,int t){return start.offset(dx()*s-dz()*t,0,dz()*s+dx()*t);}
    public BlockPos pad(){return point(stand,lane);}
    public BlockPos centre(){return point(-back,orbit);}
    public String designator(){
        int n=switch(direction()){case NORTH -> 36;case SOUTH -> 18;case EAST -> 9;default -> 27;};
        return n==9?"09":String.valueOf(n);
    }
    /** Zero transverse slope at the stand and arc tangencies, including every editable point. */
    public double taxi(double s){
        if(guides.isEmpty() || s<=entry() || s>=exit())return lane;
        int a=s<stand?entry():stand,b=s<stand?stand:exit(),left=0,right=0;
        for(int i=0;i<guides.size();i++){
            var g=guides.get(i);
            if(g.s<=a)continue;
            if(g.s>=b)break;
            if(g.s<=s){a=g.s;left=g.offset;}
            else {b=g.s;right=g.offset;break;}
        }
        double k=(s-a)/(b-a);
        return lane+hand()*(left+(right-left)*k*k*(3-2*k));
    }
    private int span(){
        int extra=0;
        for(var g:guides)extra=Math.max(extra,g.offset);
        return Math.abs(lane)+extra;
    }
    public int minRight(){return -(layout!=SINGLE||lane<0?span():0)-margin();}
    public int maxRight(){return (layout!=SINGLE||lane>0?span():0)+margin();}
    public AABB bounds(){
        return AABB.encapsulatingFullBlocks(point(0,minRight()),point(length(),maxRight()).above(9));
    }
    public boolean pavement(int s,int t){
        if(s<0 || s>length())return false;
        if(Math.abs((long)t)<=margin())return true;
        if((long)t*hand()<0){
            if(layout==SINGLE)return false;
            if(layout==RECIPROCAL)s=length()-s;
            t=-t;
        }
        if(s>=entry()&&s<=exit())return Math.abs(t-Math.round(taxi(s)))<=margin();
        double distance=Math.hypot(s<entry()?entry()-s:s-exit(),t-lane*.5);
        return Math.abs(distance-radius())<=margin();
    }
    public String encode(){
        var out=new StringBuilder(stand+","+lane+","+back+","+orbit+","+width+","+layout);
        for(var g:guides)out.append(',').append(g.s).append(',').append(g.offset);
        return out.toString();
    }
    public static Runway parse(BlockPos start,BlockPos end,String text){
        String[] parts=text.split(",",-1);
        if(parts.length<4 || parts.length%2!=0 || parts.length>6+2*MAX_GUIDES)
            throw new IllegalArgumentException("跑道参数不完整或引导点过多");
        int[] values=new int[parts.length];
        try{
            for(int i=0;i<parts.length;i++)values[i]=Integer.parseInt(parts[i].strip());
        }catch(NumberFormatException invalid){throw new IllegalArgumentException("跑道参数请填写整数");}
        var guides=new ArrayList<Guide>();
        for(int i=6;i<values.length;i+=2)guides.add(new Guide(values[i],values[i+1]));
        return new Runway(start,end,values[0],values[1],values[2],values[3],values.length>4?values[4]:23,
                values.length>4?values[5]:0,guides);
    }
    public CompoundTag save(){
        var t=new CompoundTag();
        t.putLong("Start",start.asLong());t.putLong("End",end.asLong());
        t.putInt("Stand",stand);t.putInt("Lane",lane);t.putInt("Back",back);t.putInt("Orbit",orbit);
        t.putInt("Width",width);t.putInt("Layout",layout);
        if(!guides.isEmpty()){
            int[] list=new int[2*guides.size()];
            for(int i=0;i<guides.size();i++){list[2*i]=guides.get(i).s;list[2*i+1]=guides.get(i).offset;}
            t.putIntArray("TaxiGuides",list);
        }
        return t;
    }
    public static Runway load(CompoundTag t){
        int[] list=t.getIntArray("TaxiGuides");
        if(list.length>2*MAX_GUIDES || list.length%2!=0)throw new IllegalArgumentException("引导点数据损坏");
        var guides=new ArrayList<Guide>(list.length/2);
        for(int i=0;i<list.length;i+=2)guides.add(new Guide(list[i],list[i+1]));
        return new Runway(BlockPos.of(t.getLong("Start")),BlockPos.of(t.getLong("End")),t.getInt("Stand"),
                t.getInt("Lane"),t.getInt("Back"),t.getInt("Orbit"),t.contains("Width",Tag.TAG_INT)?t.getInt("Width"):23,
                t.getInt("Layout"),guides);
    }
}
