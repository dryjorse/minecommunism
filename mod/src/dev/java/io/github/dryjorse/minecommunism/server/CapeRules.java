package io.github.dryjorse.minecommunism.server;

import com.google.gson.JsonObject;
import io.github.dryjorse.minecommunism.MineCommunism;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;

/** Not part of the mod's jar. Whose cape a player wears. */
@GameTestHolder(MineCommunism.ID)
@PrefixGameTestTemplate(false)
public final class CapeRules {
    private static ListTag flag(int colour) {
        CompoundTag t = new CompoundTag(); t.putString("Pattern", "b"); t.putInt("Color", colour);
        ListTag l = new ListTag(); l.add(t);
        return l;
    }
    @GameTest(template = "empty") public static void capeOfTheColony(GameTestHelper h) {
        Core core = new Core(new Data());
        Capes capes = new Capes(core);
        for (String n : List.of("Ann", "Bob", "Cat")) core.meet(n);
        Data.User ann = core.byNick("Ann"), bob = core.byNick("Bob"), cat = core.byNick("Cat");
        capes.flag("w|1", flag(1)); capes.flag("w|2", flag(2));
        Data.Colony one = core.report("w|1", "Первая", "Bob", List.of("Bob", "Ann")), two = core.report("w|2", "Вторая", "Ann", List.of("Ann", "Bob"));
        h.assertTrue(capes.worn(ann) == two && capes.worn(bob) == one, "one's own colony comes first");
        h.assertTrue(capes.worn(cat) == null && capes.worn(null) == null, "a cape without a colony");
        capes.choose(ann, one.id);
        h.assertTrue(capes.worn(ann) == one, "the choice is not kept");
        try { capes.choose(cat, one.id); h.fail("somebody else's cape"); } catch (Core.Refuse e) { /* as it should be */ }
        h.assertTrue(capes.packs(Map.of("a", "Ann")).isEmpty(), "the cape is over the backpack unless asked otherwise");
        ann.pack = true;
        h.assertTrue(capes.packs(Map.of("a", "Ann", "b", "Bob", "x", "Stranger")).toString().equals("[\"a\"]"), "whose backpack is shown");
        capes.hood(ann, true);
        h.assertTrue(capes.hoods(Map.of("a", "Ann", "b", "Bob", "x", "Stranger")).toString().equals("[\"a\"]"), "who is under a hood");
        try { capes.hood(cat, true); h.fail("a hood without a cape"); } catch (Core.Refuse e) { /* as it should be */ }
        capes.choose(ann, "");
        h.assertTrue(capes.hoods(Map.of("a", "Ann")).isEmpty(), "no cape, but still a hood");
        h.assertTrue(capes.worn(ann) == null, "taken off, but still worn");
        JsonObject all = capes.all(Map.of("a", "Ann", "b", "Bob", "c", "Cat", "x", "Stranger"));
        h.assertTrue(all.toString().equals("{\"b\":[[\"b\",1]]}"), all.toString());
        String flag = java.util.Base64.getEncoder().encodeToString(new byte[Capes.DRAWING]);
        capes.draw(bob, one.id, flag);
        JsonObject more = new JsonObject();
        capes.drawn(Map.of("a", "Ann", "b", "Bob", "x", "Stranger"), more);
        h.assertTrue(more.getAsJsonObject("drawn").toString().equals("{\"b\":\"" + one.id + "\"}") && more.getAsJsonObject("drawings").size() == 1, "who wears the drawn flag");
        for (String[] no : new String[][]{{"Ann", one.id, flag}, {"Bob", one.id, "AAAA"}, {"Bob", one.id, "?"}, {"Bob", "nothing", flag}})
            try { capes.draw(core.byNick(no[0]), no[1], no[2]); h.fail("drew a flag: " + no[0]); } catch (Core.Refuse e) { /* as it should be */ }
        String seen = new Routes(core, capes).state(ann).toString();
        h.assertTrue(!seen.contains(flag), "the drawing goes to those who cannot change it");
        h.assertTrue(new Routes(core, capes).state(bob).toString().contains(flag), "the owner does not get their drawing");
        capes.draw(bob, one.id, "");
        h.assertTrue(one.drawing == null, "the drawing is not taken back");
        capes.choose(ann, one.id);
        core.report("w|1", "Первая", "Bob", List.of("Bob"));
        h.assertTrue(capes.worn(ann) == two, "left the chosen colony");
        core.unlink(two);
        h.assertTrue(capes.worn(ann) == null, "the colony is gone, the cape is not");
        MineCommunism.LOG.info("[capes] all right");
        h.succeed();
    }
}
