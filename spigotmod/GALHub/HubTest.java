package top.luotiany1.galhub;

import java.util.*;

public final class HubTest {
    public static void main(String[] ignored) {
        assert Rules.lastPage(0)==0 && Rules.lastPage(10)==0 && Rules.lastPage(11)==1;
        assert Rules.lastPage(21)==2 && Rules.lastPage(30)==2;
        for (String name:Arrays.asList("A","Alex_333",".Bedrock_Player","Steve-123"))
            assert Rules.playerName(name);
        for (String name:Arrays.asList("","..","@p","name other","/me","x\ny","x§0","a;b"))
            assert !Rules.playerName(name);
        assert Rules.number("23") && !Rules.number("0") && !Rules.number("-1") && !Rules.number("1 person");
        assert Rules.visible(".Player",false,true,"PL");
        assert !Rules.visible(".Player",true,true,"");
        assert !Rules.visible(".Player",false,false,"");
        assert !Rules.message(" ") && !Rules.message("Hi\n/give") && !Rules.message("hello§k");
        assert !Rules.message(String.join("", Collections.nCopies(181,"A")));
        String body=String.join("",Collections.nCopies(22,"中"))+"🙂 hello!";
        assert Rules.message(body);
        List<String> parts=Rules.pages(body);
        assert parts.size()==2 && parts.get(0).endsWith("🙂") && String.join("",parts).equals(body);
        System.out.println("GALHub validation, visibility, pagination and Unicode preview tests passed");
    }
}
