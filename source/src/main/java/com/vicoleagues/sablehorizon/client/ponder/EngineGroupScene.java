package com.vicoleagues.sablehorizon.client.ponder;

import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** A static cutaway. Lamps and links are teaching aids, never actual engine commands. */
final class EngineGroupScene {
    private static final BlockPos CAB = new BlockPos(3,1,3);
    private static final int[] ENGINES = {1,2,4,5};
    private static final PonderPalette MARK = PonderPalette.FAST;

    static void group(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("engine_group", "Choosing engines for the cockpit");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(.9f);
        scene.showBasePlate();
        scene.idle(6);
        scene.world().showSection(util.select().position(CAB), Direction.DOWN);
        for (int offset : new int[]{1,2}) {
            scene.idle(5);
            scene.world().showSection(util.select().position(CAB.east(offset))
                    .add(util.select().position(CAB.west(offset))), Direction.DOWN);
        }
        scene.idle(14);
        var overlay = scene.overlay();
        var gun = new ItemStack(CockpitContent.LINKER.get());
        var left = CAB.east();
        var right = CAB.west();
        var pair = util.select().position(left).add(util.select().position(right));
        var aim = Vec3.atCenterOf(CAB).add(0,.92,0);

        links(scene, true, 398);
        overlay.showText(78).text("Each lit tile here represents an engine the cockpit can control.")
                .pointAt(lamp(5)).attachKeyFrame();
        scene.idle(82);
        scene.rotateCameraY(22);
        overlay.showControls(aim.add(1.7,.55,0), Pointing.DOWN, 66).withItem(gun).rightClick();
        overlay.showText(72).text("Right-click the air until the Orbit Linker shows purple: Selected only.").independent();
        scene.idle(76);

        // Hold the same outline key so Ponder interpolates from one corner to the other.
        var corner = new AABB(left).inflate(.045);
        overlay.chaseBoundingBoxOutline(PonderPalette.WHITE, "box", corner, 65);
        overlay.showControls(Vec3.atCenterOf(left).add(0,.92,0), Pointing.DOWN, 54)
                .withItem(gun).whileSneaking().rightClick();
        overlay.showText(60).text("Sneak and right-click the first corner.").independent().attachKeyFrame();
        scene.idle(62);
        overlay.chaseBoundingBoxOutline(PonderPalette.WHITE, "box", corner.minmax(new AABB(right).inflate(.045)), 60);
        overlay.showControls(Vec3.atCenterOf(right).add(0,.92,0), Pointing.DOWN, 54)
                .withItem(gun).whileSneaking().rightClick();
        overlay.showText(60).text("Keep sneaking and right-click the opposite corner.").independent();
        scene.idle(62);
        overlay.showOutline(MARK, "pair", pair, 62);
        overlay.showText(62).text("Two marked. All four are still enabled until you confirm.").independent();
        scene.idle(66);

        overlay.showControls(aim, Pointing.DOWN, 47).withItem(gun).rightClick();
        overlay.showText(52).text("Release sneak and right-click the cockpit to apply.").independent().attachKeyFrame();
        scene.idle(50);
        apply(scene, false);
        links(scene, false, 198);
        overlay.showText(72).text("Only the inner two are enabled. The outer engines stay in place.")
                .pointAt(lamp(1));
        scene.idle(76);

        var all = pair.copy().add(util.select().position(CAB.east(2))).add(util.select().position(CAB.west(2)));
        overlay.showControls(aim, Pointing.DOWN, 70).withItem(gun).whileSneaking().rightClick();
        overlay.showOutline(MARK, "all", all, 74);
        overlay.showText(74).text("To restore all four, sneak and right-click the cockpit to mark all.")
                .independent().attachKeyFrame();
        scene.idle(78);
        overlay.showControls(aim, Pointing.DOWN, 44).withItem(gun).rightClick();
        overlay.showText(54).text("Release sneak and right-click the cockpit again.").independent();
        scene.idle(44);
        apply(scene, true);
        scene.rotateCameraY(-22);
        links(scene, true, 68);
        scene.idle(14);
        overlay.showText(54).colored(PonderPalette.GREEN).text("All four engines are enabled again.").independent();
        scene.idle(56);
        scene.markAsFinished();
    }

    private static Vec3 lamp(int x) { return new Vec3(x+.5, 1.04, 2.5); }

    private static void links(SceneBuilder scene, boolean all, int ticks) {
        // Ponder keys each line by its start point. Give each indicator its own origin.
        for (int x : ENGINES) {
            if (!all && (x == 1 || x == 5)) continue;
            scene.overlay().showLine(PonderPalette.GREEN, lamp(x), new Vec3(3.5 + (x-3)*.16,1.28,2.96), ticks);
        }
    }

    private static void apply(SceneBuilder scene, boolean all) {
        for (int x : new int[]{1,5})
            scene.world().setBlock(new BlockPos(x,0,2),
                    (all ? Blocks.SEA_LANTERN : Blocks.DEEPSLATE_TILES).defaultBlockState(), false);
        var spark = new DustParticleOptions(new Vector3f(.75f,.45f,1f),.85f);
        for (int sign : new int[]{-1,1}) {
            var emitter = scene.effects().simpleParticleEmitter(spark, new Vec3(-.12*sign,.035,0));
            scene.effects().emitParticles(new Vec3(3.5+sign,1.65,2.85), emitter, 1, 8);
        }
        scene.effects().indicateSuccess(CAB);
    }
}
