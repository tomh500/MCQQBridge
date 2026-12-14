package top.luotiany1.touchcombat;
import static top.luotiany1.touchcombat.CombatRules.*;

public class CombatTest {
    public static void main(String[] args) {
        assert !enabled(false,false) && !enabled(false,true);
        assert enabled(true,false) && !enabled(true,true);
        int tier = 0;
        for (String material : new String[]{"WOODEN","STONE","IRON","DIAMOND","NETHERITE"}) {
            assert bedrockDamage(material+"_SWORD") == tier+5;
            assert bedrockDamage(material+"_AXE") == tier+4;
            assert bedrockDamage(material+"_PICKAXE") == tier+3;
            assert bedrockDamage(material+"_HOE") == tier+3;
            assert bedrockDamage(material+"_SHOVEL") == tier+2;
            tier++;
        }
        assert bedrockDamage("GOLDEN_SWORD")==5 && bedrockDamage("COPPER_AXE")==5;
        assert bedrockDamage("TRIDENT")==9 && bedrockDamage("MACE")==6;
        assert bedrockDamage("STICK")==0 && bedrockDamage("WOODEN_SPEAR")==0;
        assert adjusted(9,9,5,0,false)==5;
        assert adjusted(9+3,9,5,0,false)==8;
        assert adjusted(7*1.5+3,7,8,5,true)==(8+6.25)*1.5;
        assert adjusted(7+3,7,8,5,false)==14.25;
        assert adjusted(5,1,2,0,false)==6;
        assert adjusted(0,1,7,0,false)==0;
        assert adjusted(8,1,7,10,false)==8;
        assert adjusted(7*1.5+12.5,7,8,0,true,5,5)==(8+12.5)*1.5;
        assert adjusted(9,9,9,0,false,0,5)==21.5;
        assert adjusted(21.5,9,9,0,false,5,0)==9;
        assert adjusted(9,9,9,0,false,0,6)==9;
        System.out.println("Combat rules passed");
    }
}
