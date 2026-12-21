package top.luotiany1.status;
public final class BorderBoundsTest {
 public static void main(String[] args){
  BorderBounds b=BorderBounds.blocks(5665,-2063,5725,-2012,.5);
  assert b.x==5695.5&&b.z==-2037&&b.size==62;
  assert b.contains(5665.227,-2062.946,.3);
  assert b.contains(5725.934,-2011.801,.3);
  assert b.contains(5687.5,-2022.5,.3);
  assert !b.contains(5727,-2037,0);
  BorderBounds reverse=BorderBounds.blocks(5725,-2012,5665,-2063,.5);
  assert reverse.x==b.x&&reverse.z==b.z&&reverse.size==b.size;
  System.out.println("Coordinate corners, player bounds and spawn are enclosed");
 }
}
