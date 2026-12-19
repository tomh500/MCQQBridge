package top.luotiany1.mcqq.crossplay;

import java.io.*;
import java.util.*;

/** Declarative hierarchy of animated image buttons. No executable payload. */
public final class GalCanvas {
    public static final class Node {
        final int button, parent, x, y, size, period, color;
        public Node(int button,int parent,int x,int y,int size,int period,int color) {
            if (x < -4096 || x > 4096 || y < -4096 || y > 4096 || size < 1 || size > 512 || period < 0)
                throw new IllegalArgumentException("Invalid node dimensions");
            this.button=button; this.parent=parent; this.x=x; this.y=y;
            this.size=size; this.period=period; this.color=color;
        }
    }
    final int width,height,background;
    final List<Node> nodes;
    public GalCanvas(int width,int height,int background,List<Node> nodes) {
        int n=nodes.size();
        if (width<1 || height<1 || width>4096 || height>4096 || n<1 || n>16)
            throw new IllegalArgumentException("Invalid canvas");
        boolean[] seen=new boolean[n];
        for (int i=0;i<n;i++) {
            Node node=nodes.get(i);
            if (node.parent < -1 || node.parent>=i || node.button<0 || node.button>=n || seen[node.button])
                throw new IllegalArgumentException("Invalid node reference");
            seen[node.button]=true;
        }
        this.width=width; this.height=height; this.background=background;
        this.nodes=Collections.unmodifiableList(new ArrayList<>(nodes));
    }
    void write(DataOutputStream out) throws IOException {
        out.writeShort(width); out.writeShort(height); out.writeInt(background);
        for (Node a:nodes) {
            out.writeByte(a.button); out.writeByte(a.parent); out.writeShort(a.x); out.writeShort(a.y);
            out.writeShort(a.size); out.writeInt(a.period); out.writeInt(a.color);
        }
    }
    static GalCanvas read(DataInputStream in,int count) throws IOException {
        int w=in.readUnsignedShort(), h=in.readUnsignedShort(), bg=in.readInt();
        List<Node> nodes=new ArrayList<>();
        for (int i=0;i<count;i++) nodes.add(new Node(in.readUnsignedByte(),in.readByte(),
                in.readShort(),in.readShort(),in.readUnsignedShort(),in.readInt(),in.readInt()));
        return new GalCanvas(w,h,bg,nodes);
    }

    public interface Painter {
        void fill(int x,int y,int width,int height,int argb);
        void icon(int button,int x,int y,int size);
        void label(int button,int centerX,int y);
    }

    public static final class View {
        private static final double TILT=Math.cos(Math.toRadians(55));
        private final GalCanvas scene;
        private final long start=System.nanoTime();
        private final double[] px,py;
        private final int[] sizes;
        private double zoom=1, dx,dy,lastX,lastY,cx,cy;
        private int width, height, side,row,selected=-1,pressed=-1;
        private boolean down,dragged,focused;
        public View(GalCanvas canvas) {
            scene=canvas;
            int n=scene.nodes.size();
            px=new double[n]; py=new double[n]; sizes=new int[n];
        }
        private boolean visible(int i) {
            int parent=scene.nodes.get(i).parent;
            if (parent<0 || scene.nodes.get(parent).parent<0) return true;
            for (int j=selected;j>=0;j=scene.nodes.get(j).parent) {
                if (j==parent) return focused || j!=selected;
            }
            return false;
        }
        private int hit(double x,double y) {
            if (x<0 || y<0 || x>=width || y>=height) return -1;
            if (y<22) return x>=width-100 && selected>=0 ? -2 : -1;
            if (x<side) {
                int i=(int)((y-22)/row);
                return i<scene.nodes.size() ? i : -1;
            }
            int result=-1;
            double distance=Double.MAX_VALUE;
            for (int i=0;i<px.length;i++) {
                if (!visible(i)) continue;
                double d=Math.hypot(px[i]-x,py[i]-y);
                if (d<distance && d<=Math.max(5,sizes[i]*.65)) { result=i; distance=d; }
            }
            return result;
        }
        public void press(double x,double y) {
            down=true; dragged=false; pressed=hit(x,y); lastX=x; lastY=y;
        }
        public void drag(double x,double y) {
            if (!down || (!dragged && Math.hypot(x-lastX,y-lastY)<3)) return;
            dragged=true;
            dx+=x-lastX; dy+=y-lastY; lastX=x; lastY=y;
        }
        public int release(double x,double y) {
            if (!down) return -1;
            drag(x,y);
            down=false;
            if (dragged || pressed!=hit(x,y)) return -1;
            if (pressed==-2) return scene.nodes.get(selected).button;
            focused=pressed>=0 && pressed==selected;
            selected=pressed;
            dx=dy=0; zoom=focused ? 4 : 1;
            return -1;
        }
        public void scroll(double x,double y,double dyWheel) {
            if (!Double.isFinite(dyWheel)) return;
            double next=Math.max(.2,Math.min(13,zoom+dyWheel*(zoom+1)/10));
            dx+=(x-cx-dx)*(1-next/zoom); dy+=(y-cy-dy)*(1-next/zoom); zoom=next;
        }
        private void ellipse(Painter p,double x,double y,double r,int color) {
            if (r<2 || color==0) return;
            // Sample the visible spans only, including when zoomed past the viewport.
            for(int u=Math.max(side,(int)(x-r));u<=Math.min(width-1,x+r);u++) {
                double b=TILT*Math.sqrt(Math.max(0,r*r-(u-x)*(u-x)));
                p.fill(u,(int)(y-b),1,1,color); p.fill(u,(int)(y+b),1,1,color);
            }
            for(int v=Math.max(22,(int)(y-r*TILT));v<=Math.min(height-1,y+r*TILT);v++) {
                double q=(v-y)/TILT, b=Math.sqrt(Math.max(0,r*r-q*q));
                p.fill((int)(x-b),v,1,1,color); p.fill((int)(x+b),v,1,1,color);
            }
        }
        public void render(int w,int h,int mx,int my,Painter p) {
            width=w; height=h; side=Math.min(100,w/4); row=Math.max(10,Math.min(17,(h-24)/px.length));
            cx=(w+side)*.5; cy=(h+22)*.5;
            double scale=zoom*Math.min((w-side)/(double)scene.width,(h-22)/(double)scene.height);
            double ticks=(System.nanoTime()-start)/50000000.0;
            p.fill(0,0,w,h,scene.background);
            for(int i=0;i<px.length;i++) {
                Node n=scene.nodes.get(i);
                double a=n.period==0?0:2*Math.PI*ticks/n.period;
                px[i]=(n.parent<0?0:px[n.parent])+scale*(n.x*Math.cos(a)-n.y*Math.sin(a));
                py[i]=(n.parent<0?0:py[n.parent])+scale*TILT*(n.x*Math.sin(a)+n.y*Math.cos(a));
                sizes[i]=(int)Math.max(6,Math.min(64,n.size*scale));
            }
            double ox=cx+dx-(focused?px[selected]:0), oy=cy+dy-(focused?py[selected]:0);
            for(int i=0;i<px.length;i++) {
                Node n=scene.nodes.get(i);
                px[i]+=ox; py[i]+=oy;
                if (!visible(i)) continue;
                ellipse(p,n.parent<0?ox:px[n.parent],n.parent<0?oy:py[n.parent],
                        scale*Math.hypot(n.x,n.y),n.color);
            }
            int hover=hit(mx,my);
            for(int i=0;i<px.length;i++) {
                if (!visible(i)) continue;
                Node n=scene.nodes.get(i);
                int x=(int)px[i],y=(int)py[i],s=sizes[i];
                if(x+s<side || x-s>w || y+s<22 || y-s>h) continue;
                if(i==selected || i==hover) {
                    int color=i==selected?0xffffdf51:0xff6aefff;
                    int a=x-s/2-3,b=y-s/2-3;
                    p.fill(a,b,s+6,1,color); p.fill(a,b+s+5,s+6,1,color);
                    p.fill(a,b,1,s+6,color); p.fill(a+s+5,b,1,s+6,color);
                }
                p.icon(n.button,x-s/2,y-s/2,s);
            }
            p.fill(0,22,side,h-22,0xff010912);
            p.fill(0,0,w,22,0xff03192b);
            p.fill(0,20,w,1,0xff0c78af);
            p.label(-1,side/2,6);
            p.label(-2,(side+w-100)/2,6);
            if(selected>=0) {
                p.fill(w-98,2,96,16,hover==-2?0xff228165:0xff0b5741);
                p.label(scene.nodes.get(selected).button,w-50,6);
            }
            for(int i=0;i<px.length;i++) {
                int y=22+i*row;
                p.fill(1,y,side-2,row-1,i==selected?0xff735f00:i==hover?0xff064275:0xff031523);
                p.fill(1,y,2,row-1,i==selected?0xffffdf51:0xff08719d);
                p.label(scene.nodes.get(i).button,side/2,y+(row-8)/2);
            }
        }
    }
}
