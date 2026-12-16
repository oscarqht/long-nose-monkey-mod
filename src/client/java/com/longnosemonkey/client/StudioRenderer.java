package com.longnosemonkey.client;

import com.longnosemonkey.StudioMob;
import com.longnosemonkey.CreaturePack.*;
import java.util.*;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.*;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.resources.Identifier;

final class StudioRenderer extends AgeableMobRenderer<StudioMob, StudioRenderer.State, StudioRenderer.Model> {
    private final Identifier texture;
    static void init() {
        StudioMob.TYPES.forEach((type, spec) -> EntityRendererRegistry.register(type, ctx -> new StudioRenderer(ctx, spec)));
    }
    static class State extends LivingEntityRenderState { boolean sitting; }
    private StudioRenderer(EntityRendererProvider.Context ctx, Spec s) {
        super(ctx, new Model(s, false), new Model(s, true), s.width()/2);
        texture = Identifier.fromNamespaceAndPath("studio", "textures/entity/" + s.id() + ".png");
    }
    @Override public Identifier getTextureLocation(State state) { return texture; }
    @Override public State createRenderState() { return new State(); }
    @Override public void extractRenderState(StudioMob mob, State state, float delta) {
        super.extractRenderState(mob, state, delta);
        state.sitting = mob.isInSittingPose();
    }

    private static ModelPart bake(Spec s, boolean baby) {
        var mesh = new MeshDefinition();
        var parents = new HashMap<String, PartDefinition>();
        var centers = new HashMap<String, float[]>();
        for (Part p : s.parts()) {
            var a = p.at();
            var base = centers.getOrDefault(p.parent(), new float[]{0,24,0});
            var d = p.size();
            var cube = CubeListBuilder.create().texOffs(0, 64*p.color()).addBox(-d[0]/2f,-d[1]/2f,-d[2]/2f,d[0],d[1],d[2]);
            var pose = PartPose.offset(base[0]-a[0],base[1]-a[1],base[2]-a[2]);
            parents.put(p.id(), parents.getOrDefault(p.parent(), mesh.getRoot()).addOrReplaceChild(p.id(), cube, pose));
            centers.put(p.id(), a);
        }
        var layer = LayerDefinition.create(mesh, 256, 512);
        return (baby ? layer.apply(MeshTransformer.scaling(.55f)) : layer).bakeRoot();
    }
    static final class Model extends EntityModel<State> {
        final Spec spec;
        final Map<String, ModelPart> nodes = new HashMap<>();
        Model(Spec s, boolean baby) {
            super(bake(s, baby));
            spec = s;
            for (Part p : s.parts()) nodes.put(p.id(), nodes.getOrDefault(p.parent(), root()).getChild(p.id()));
        }
        @Override public void setupAnim(State state) {
            super.setupAnim(state);
            float t = state.ageInTicks * spec.tempo();
            var clip = spec.clip(state.sitting, state.walkAnimationSpeed > .02f);
            if (clip != null) {
                float phase = t / (20 * clip.seconds());
                for (var track : clip.tracks()) {
                    var node = nodes.get(track.part());
                    node.xRot = track.radians(phase, 0);
                    node.yRot = track.radians(phase, 1);
                    node.zRot = track.radians(phase, 2);
                }
                return;
            }
            float wave = (float) Math.toRadians(spec.swing() * Math.sin(t*.35));
            for (Part p : spec.parts()) {
                var node = nodes.get(p.id());
                switch (p.motion()) {
                    case "head" -> node.yRot = (float)Math.toRadians(state.yRot);
                    case "leg" -> node.xRot = state.sitting ? 1.2f : wave * state.walkAnimationSpeed * Math.signum(p.at()[0]*p.at()[2]);
                    case "tail" -> node.yRot = wave * .4f;
                    case "wing" -> node.zRot = wave * .25f * Math.signum(p.at()[0]);
                }
            }
        }
    }
}
