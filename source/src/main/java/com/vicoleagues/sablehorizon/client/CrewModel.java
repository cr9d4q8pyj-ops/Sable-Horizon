package com.vicoleagues.sablehorizon.client;

import com.vicoleagues.sablehorizon.crew.CrewAnimal;
import java.util.EnumSet;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;

/**
 * Two small articulated aircrew. Coordinates are in atlas pixels from the ground,
 * with -Z forward and -Y up. UV maps and the two hand-pixelled faces live in
 * tools/crew_skins.py. Each mob uses one cutout texture and one render pass.
 */
final class CrewModel extends HierarchicalModel<CrewAnimal> {
    private final ModelPart root, body, chest, head, eyes, earA, earB, scarf, foreA, foreB, hindA, hindB, tail, tip;
    private final ModelPart[] parts;

    CrewModel(ModelPart root) {
        this.root = root;
        parts = root.getAllParts().toArray(ModelPart[]::new);
        body = root.getChild("body");
        chest = root.getChild("chest");
        scarf = chest.getChild("scarf");
        head = root.getChild("head");
        eyes = head.getChild("eyes");
        earA = head.getChild("ear_a");
        earB = head.getChild("ear_b");
        foreA = root.getChild("fore_a");
        foreB = root.getChild("fore_b");
        hindA = root.getChild("hind_a");
        hindB = root.getChild("hind_b");
        tail = root.getChild("tail");
        tip = tail.getChild("tip");
    }

    @Override public ModelPart root() { return root; }

    static LayerDefinition mesh(boolean cat) {
        var mesh = new MeshDefinition();
        var root = mesh.getRoot();
        root.addOrReplaceChild("body", CubeListBuilder.create()
                .texOffs(60, 0).addBox(-5.5F, -5, -9, 11, 10, 18), PartPose.offset(0, -11, 0));
        var ruff = CubeListBuilder.create().texOffs(0, 26).addBox(-6, -5.5F, -6, 12, 11, 12);
        if (!cat) ruff.texOffs(66, 74).addBox(-6.5F, -4.7F, -6.4F, 13, 9, 10);
        var chest = root.addOrReplaceChild("chest", ruff, PartPose.offset(0, -11, -4));
        chest.addOrReplaceChild("scarf", CubeListBuilder.create()
                .texOffs(0, 50).addBox(-6, -1, -12, 12, 3, 12, new CubeDeformation(cat ? 0.13F : 0.79F, 0.13F, 0.13F))
                .texOffs(50, 50).addBox(2, 1, -12.35F, 4, 7, 2)
                .texOffs(65, 68).addBox(-3.5F, -1, -12.9F, 7, 3, 1), PartPose.offset(0, -1, 5.55F));

        var face = CubeListBuilder.create().texOffs(0, 0).addBox(-8, -6, -7, 16, 12, 12);
        for (int side : new int[]{-1, 1}) {
            face.texOffs(87, 52).addBox(side * 7.7F - 1, -2, -6.8F, 2, 7, 8);
            if (!cat) {
                face.texOffs(109, 51).addBox(side * 8.1F - 1.5F, 0, -5, 3, 4, 4)
                        .texOffs(109, 51).addBox(side * 7.5F - 1.5F, 1.45F, -1.4F, 3, 4, 4);
            }
        }
        if (cat) {
            face.texOffs(65, 28).addBox(-3, 2, -8.5F, 6, 3, 2)
                    .texOffs(90, 28).addBox(-1, 1.9F, -9, 2, 1, 1)
                    .texOffs(0, 72).addBox(-6.5F, -8, -5.8F, 13, 3, 11)
                    .texOffs(0, 87).addBox(-7, -5.4F, -9.1F, 14, 1, 4)
                    .texOffs(50, 80).addBox(-2, -7.9F, -6.8F, 4, 2, 1);
            for (int side : new int[]{-1, 1}) {
                face.texOffs(48, 73).addBox(side * 3.5F - 2.5F, -9.25F, -7.65F, 5, 4, 2);
            }
        } else {
            face.texOffs(65, 28).addBox(-4, 1, -9.8F, 8, 4, 3)
                    .texOffs(90, 28).addBox(-1.5F, 0.8F, -10.55F, 3, 2, 1);
        }
        var head = root.addOrReplaceChild("head", face, PartPose.offset(0, -19, -8));
        if (!cat) head.addOrReplaceChild("tongue", CubeListBuilder.create()
                .texOffs(101, 28).addBox(-1.5F, 0, -1.4F, 3, 2, 2), PartPose.offset(0, 4, -9.1F));
        head.addOrReplaceChild("eyes", CubeListBuilder.create()
                .texOffs(0, 66).addBox(-8, -3, -7.025F, 16, 5, 0, EnumSet.of(Direction.NORTH)), PartPose.ZERO);
        for (int side : new int[]{-1, 1}) {
            String suffix = side < 0 ? "_a" : "_b";
            head.addOrReplaceChild("ear" + suffix, CubeListBuilder.create()
                    .texOffs(49, 28).addBox(-2.5F, -4, -1.5F, 5, 4, 3, new CubeDeformation(cat ? 0 : 0.4F, 0, 0))
                    .texOffs(49, 36).addBox(-1.5F, -6, -1, 3, 2, 2),
                    PartPose.offset(side * (cat ? 6.1F : 5.4F), cat ? -4.7F : -3.8F, cat ? -1 : -2.8F));
            root.addOrReplaceChild("fore" + suffix, CubeListBuilder.create()
                    .texOffs(66, 38).addBox(-2, -1, -2, 4, 9, 4)
                    .texOffs(84, 38).addBox(-2.5F, 7, -3.5F, 5, 3, 6),
                    PartPose.offset(side * 3.05F, -10, -6));
            root.addOrReplaceChild("hind" + suffix, CubeListBuilder.create()
                    .texOffs(66, 52).addBox(-2.5F, -1, -2.5F, 5, 8, 5)
                    .texOffs(84, 38).addBox(-2.5F, 6, -3.7F, 5, 3, 6, new CubeDeformation(0.14F, 0, 0)),
                    PartPose.offset(side * 3.35F, -9, 6));
        }
        var tail = root.addOrReplaceChild("tail", cat
                ? CubeListBuilder.create().texOffs(0, 96).addBox(-1.5F, -1.5F, -1, 3, 3, 10)
                : CubeListBuilder.create().texOffs(0, 96).addBox(-3, -3, -1, 6, 6, 10, new CubeDeformation(0.2F, 0.35F, 1.2F)),
                PartPose.offset(0, -12, 8));
        var tip = tail.addOrReplaceChild("tip", cat
                ? CubeListBuilder.create().texOffs(33, 96).addBox(-1.5F, -1.5F, -1, 3, 3, 9)
                : CubeListBuilder.create().texOffs(33, 96).addBox(-3.5F, -3.5F, -2, 7, 7, 8, new CubeDeformation(0.3F, 0.2F, 0.8F)),
                PartPose.offset(0, 0, cat ? 8 : 9));
        if (!cat) tip.addOrReplaceChild("curl", CubeListBuilder.create()
                .texOffs(66, 96).addBox(-2.5F, -2.5F, -1, 5, 5, 5),
                PartPose.offsetAndRotation(0, 0, 6, 1.23F, 0, 0));
        return LayerDefinition.create(mesh, 128, 128);
    }

    // Smooth attack and release, with a hold in the middle of a gesture.
    private static float envelope(float progress, float ramp) {
        float t = Mth.clamp(Math.min(progress, 1 - progress) / ramp, 0, 1);
        return t * t * (3 - 2 * t);
    }

    @Override public void setupAnim(CrewAnimal pet, float stride, float speed, float age, float yaw, float pitch) {
        // The renderer shares this instance among all animals of one type.
        for (ModelPart part : parts) part.resetPose();
        boolean cat = pet.isCaptain();
        root.y = 24;
        root.xScale = root.yScale = root.zScale = cat ? 0.49F : 0.59F;
        float time = age + (pet.getId() & 255) * 13.2F;
        float phase = pet.gestureProgress(Mth.clamp(age - pet.tickCount, 0, 1));
        float action = envelope(phase, 0.22F);
        float pulse = Mth.sin(phase * Mth.TWO_PI * 3);
        float hello = pet.gesture() == CrewAnimal.GREET ? action : 0;
        float play = pet.gesture() == CrewAnimal.PLAY ? action : 0;
        float sleep = pet.gesture() == CrewAnimal.NAP ? action : 0;
        float eat = pet.gesture() == CrewAnimal.TREAT ? action : 0;
        float bow = cat ? 0 : play * (0.86F + 0.14F * pulse);
        float low = Math.max(bow, sleep);
        float sit = pet.isResting() || riding ? 1 - low : 0;
        float breath = Mth.sin(time * 0.105F);
        float walk = Mth.cos(stride * 0.79F) * Math.min(1, speed * 1.4F) * (1 - sit) * (1 - low);

        // A sitting animal folds its hind legs beside the chest. Drop only the
        // shoulders in the Samoyed's play bow, both ends during a nap.
        body.xRot = -0.58F * sit + 0.34F * bow;
        body.y += 1.1F * sit + 5.75F * sleep + 2.3F * bow;
        body.z += 0.9F * sit;
        chest.y += 5.3F * low + 0.18F * breath;
        chest.z += 1.6F * sit;
        scarf.xRot = 0.03F * breath + 0.08F * walk - 0.12F * low;
        foreA.xRot = walk - low * 1.51F;
        foreB.xRot = -walk - low * 1.51F;
        foreA.y = foreB.y = -10 + 7 * low;
        foreA.z = foreB.z = -6 + 1.2F * sit;
        hindA.xRot = -walk - 1.43F * sit - 1.5F * sleep;
        hindB.xRot = walk - 1.43F * sit - 1.5F * sleep;
        hindA.y = hindB.y = -9 + 5.25F * sit + 5.8F * sleep;
        hindA.x -= 1.52F * sit;
        hindB.x += 1.52F * sit;
        hindA.z = hindB.z = 6 + 2.2F * sit;

        head.y += 0.2F * breath + 0.35F * walk * walk + 10.15F * sleep + 7.5F * bow;
        head.z += 2.5F * sit - 2.35F * low;
        head.yRot = (1 - sleep) * Mth.clamp(yaw, -60, 60) * Mth.DEG_TO_RAD;
        head.xRot = (1 - sleep) * Mth.clamp(pitch, -35, 32) * Mth.DEG_TO_RAD;
        head.xRot += 0.025F * breath - 0.12F * hello + eat * (0.29F + 0.15F * pulse);
        head.zRot = 0.025F * Mth.sin(time * 0.057F) + 0.19F * sleep + 0.21F * hello;
        head.y += eat * (0.65F + 0.45F * pulse);
        float blink = time % 89;
        eyes.visible = blink >= 3.2F && sleep < 0.45F && eat < 0.80F;
        float flick = Mth.sin(time * 0.94F) * Math.max(0, Mth.sin(time * 0.192F) - 0.73F);
        earA.zRot = -0.18F - 0.55F * sleep + flick;
        earB.zRot = 0.18F + 0.55F * sleep + 0.4F * play - 0.32F * flick;
        earA.xRot = earB.xRot = 0.06F * walk - 0.2F * hello;

        if (cat) {
            // One paw waves. The other comes up to wash an ear.
            foreA.xRot -= hello * (2.12F + 0.2F * pulse);
            foreA.x -= hello * 2.9F;
            foreA.zRot -= hello * (0.48F + 0.2F * pulse);
            foreB.xRot -= play * (2.57F + 0.18F * pulse);
            foreB.zRot += play * 0.45F;
            foreB.z -= 2.8F * play;
            foreB.x += 1.1F * play;
            head.zRot += play * (0.24F + 0.08F * pulse);
            head.xRot += 0.2F * play;
            float curl = sit + sleep;
            tail.y += 8.6F * curl;
            tail.x += 2.3F * curl;
            tail.yRot = 1.57F * curl + 0.16F * Mth.sin(time * 0.096F);
            tail.xRot = 1.05F - 1.21F * curl;
            tip.xRot = 0.43F * (1 - curl);
            tip.yRot = 1.46F * curl + (0.29F + 0.32F * hello) * Mth.sin(time * 0.158F);
        } else {
            // Paw shake, eager head tilt, pant and a plumed tail curled over the back.
            foreA.xRot -= hello * (1.28F + 0.1F * pulse);
            head.yRot += 0.14F * pulse * play;
            head.xRot -= 0.18F * bow;
            ModelPart tongue = head.getChild("tongue");
            tongue.visible = sleep < 0.3F;
            tongue.yScale = 1.10F + 0.13F * Mth.sin(time * 0.53F) + 0.23F * play;
            tongue.xRot = 0.10F * Mth.sin(time * 0.53F) - 0.5F * eat;
            tail.y += 2.4F * sit + 4.2F * sleep;
            tail.z -= 0.75F * sit;
            tail.xRot = 1.28F + 0.11F * walk;
            tail.zRot = (1 - 0.91F * sleep) * (0.22F + 0.38F * hello + 0.34F * play + 0.26F * eat)
                    * Mth.sin(time * 0.44F);
            tip.xRot = 1.69F;
            tip.yRot = 0.13F * Mth.sin(time * 0.35F);
        }
    }
}
