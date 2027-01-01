package com.vicoleagues.sablehorizon.client;

/** Map coordinates and window-pixel marker sizing (including Retina displays), independent of Minecraft GUI scale. */
public record MapProjection(double cameraX,double cameraZ,double scale,double pixelsPerGui,int width,int height) {
    public MapProjection {
        if(!Double.isFinite(cameraX+cameraZ+scale+pixelsPerGui)||scale<=0||pixelsPerGui<=0||width<=0||height<=0)
            throw new IllegalArgumentException("Invalid map projection");
    }
    public double x(double worldX){return width*.5+(worldX-cameraX)*scale;}
    public double y(double worldZ){return height*.5+(worldZ-cameraZ)*scale;}
    public double size(double worldSize,double minimumPixels,double maximumPixels){
        return Math.clamp(worldSize*scale*pixelsPerGui,minimumPixels,maximumPixels)/pixelsPerGui;
    }
    public boolean visible(double x,double y,double radius){return x+radius>=0&&x-radius<=width&&y+radius>=0&&y-radius<=height;}
    /** Liang-Barsky clipping against the whole map, including the top and bottom edges. */
    public double[] clip(double x,double y,double dx,double dy){
        return clip(x,y,dx,dy,width,height);
    }
    public static double[] clip(double x,double y,double dx,double dy,double width,double height){
        if(!Double.isFinite(x+y+dx+dy))return null;
        double[] range={0,1};
        return bound(-dx,x,range)&&bound(dx,width-x,range)&&bound(-dy,y,range)&&bound(dy,height-y,range)?range:null;
    }
    private static boolean bound(double p,double q,double[] range){
        if(p==0)return q>=0;double r=q/p;
        if(p<0){if(r>range[1])return false;range[0]=Math.max(range[0],r);}
        else{if(r<range[0])return false;range[1]=Math.min(range[1],r);}return true;
    }
}
