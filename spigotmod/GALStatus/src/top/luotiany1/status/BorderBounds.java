package top.luotiany1.status;
final class BorderBounds {
 final double x,z,size;
 private BorderBounds(double x,double z,double size){this.x=x;this.z=z;this.size=size;}
 static BorderBounds blocks(int x1,int z1,int x2,int z2,double padding){
  if(!Double.isFinite(padding)||padding<0||padding>16)throw new IllegalArgumentException("Border padding");
  for(int value:new int[]{x1,z1,x2,z2})if(Math.abs((long)value)>29999900)throw new IllegalArgumentException("Border coordinate");
  double minX=Math.min(x1,x2),maxX=(double)Math.max(x1,x2)+1,minZ=Math.min(z1,z2),maxZ=(double)Math.max(z1,z2)+1;
  return new BorderBounds((minX+maxX)/2,(minZ+maxZ)/2,Math.max(maxX-minX,maxZ-minZ)+2*padding);
 }
 boolean contains(double px,double pz,double margin){return Math.abs(px-x)+margin<=size/2&&Math.abs(pz-z)+margin<=size/2;}
}
