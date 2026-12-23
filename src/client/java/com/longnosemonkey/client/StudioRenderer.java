package com.longnosemonkey.client;

import com.longnosemonkey.CreatureRig;
import com.longnosemonkey.SpatialMotion;
import com.longnosemonkey.StudioMob;
import com.longnosemonkey.CreatureEngine.Playback;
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
    private final Identifier[] collars;
    static void init() {
        StudioMob.TYPES.forEach((type, spec) -> EntityRendererRegistry.register(type, ctx -> new StudioRenderer(ctx, spec)));
    }
    static class State extends LivingEntityRenderState { boolean sitting; int motion, collar; Playback playback; }
    private StudioRenderer(EntityRendererProvider.Context ctx, Spec s) {
        super(ctx, new Model(s, false), new Model(s, true), Math.min(4f, s.worldWidth()/2));
        texture = Identifier.fromNamespaceAndPath("studio", "textures/entity/" + s.id() + ".png");
        collars = s.hasCollar() ? new Identifier[16] : null;
        if (collars != null) for (int i = 0; i < collars.length; i++) {
            collars[i] = Identifier.fromNamespaceAndPath("studio", "textures/entity/" + s.id() + ".collar_" + i + ".png");
        }
    }
    @Override public Identifier getTextureLocation(State state) { return state.collar < 0 ? texture : collars[state.collar]; }
    @Override public State createRenderState() { return new State(); }
    @Override public void extractRenderState(StudioMob mob, State state, float delta) {
        super.extractRenderState(mob, state, delta);
        state.sitting = mob.isInSittingPose();
        state.collar = collars != null && mob.isTame() ? mob.collarColor().getId() : -1;
        state.motion = mob.spatialPose();
        state.walkAnimationSpeed = SpatialMotion.gaitSpeed(state.motion, state.walkAnimationSpeed);
        state.playback = mob.playback(delta, state.walkAnimationSpeed);
    }

    // Match surfaceOffsets in studio/src/model.ts without changing the pack format.
    private static boolean sharesFace(Part a, Part b) {
        boolean aligned = false;
        for (int i = 0; i < 3; i++) {
            float distance = Math.abs(a.at()[i] - b.at()[i]);
            if (distance >= (a.size()[i] + b.size()[i]) / 2f) return false;
            if (Math.abs(distance - Math.abs(a.size()[i] - b.size()[i]) / 2f) < .0001f) aligned = true;
        }
        return aligned;
    }

    private static ModelPart bake(Spec s, boolean baby, CreatureRig rig) {
        var mesh = new MeshDefinition();
        var parents = new HashMap<String, PartDefinition>();
        var pivots = new HashMap<String, float[]>();
        var offsets = new HashMap<Part, Float>();
        for (Part p : s.parts()) {
            float offset = 0;
            for (var entry : offsets.entrySet()) {
                if (sharesFace(p, entry.getKey())) offset = Math.max(offset, entry.getValue() + 1f/64);
            }
            offsets.put(p, offset);
            var a = rig.pivot(p.id());
            var center = p.at();
            var base = pivots.getOrDefault(p.parent(), new float[]{0,24,0});
            var d = p.size();
            var cube = CubeListBuilder.create().texOffs(0, 64*p.textureRow()).addBox(a[0]-center[0]-d[0]/2f, a[1]-center[1]-d[1]/2f, a[2]-center[2]-d[2]/2f,d[0],d[1],d[2], new CubeDeformation(offset));
            var pose = PartPose.offset(base[0]-a[0],base[1]-a[1],base[2]-a[2]);
            parents.put(p.id(), parents.getOrDefault(p.parent(), mesh.getRoot()).addOrReplaceChild(p.id(), cube, pose));
            pivots.put(p.id(), a);
        }
        var layer = LayerDefinition.create(mesh, 256, 512);
        float scale = s.modelScale() * (baby ? .55f : 1f);
        return (scale == 1 ? layer : layer.apply(MeshTransformer.scaling(scale))).bakeRoot();
    }
    static final class Model extends EntityModel<State> {
        final Spec spec;
        final Map<String, ModelPart> nodes = new HashMap<>();
        final CreatureRig rig;
        private record Binding(Part part, ModelPart node, Track track) {}
        private final Map<Clip, Binding[]> bindings = new IdentityHashMap<>();
        Model(Spec s, boolean baby) { this(baby, s.modelForAge(baby)); }
        private Model(boolean baby, Spec model) { this(model, baby, new CreatureRig(model)); }
        private Model(Spec s, boolean baby, CreatureRig rig) {
            super(bake(s, baby, rig));
            this.rig = rig;
            spec = s;
            for (Part p : s.parts()) nodes.put(p.id(), nodes.getOrDefault(p.parent(), root()).getChild(p.id()));
            bindings.put(null, bind(null));
            for (var clip : s.animations()) bindings.put(clip, bind(clip));
        }
        private Binding[] bind(Clip clip) {
            var active = new ArrayList<Binding>();
            for (Part p : spec.parts()) {
                var track = clip == null ? null : clip.track(p.id());
                if (track != null || ((clip == null || clip.overlay()) && !p.motion().equals("fixed")))
                    active.add(new Binding(p, nodes.get(p.id()), track));
            }
            return active.toArray(Binding[]::new);
        }
        @Override public void setupAnim(State state) {
            super.setupAnim(state);
            float t = state.ageInTicks * spec.tempo();
            var clip = state.playback.clip();
            float phase = clip == null ? 0 : state.playback.ticks() * spec.tempo() / (20 * clip.seconds());
            var gait = rig.gait(t, spec.swing(), state.sitting, spec.engine().hopOnly() ? 0 : state.walkAnimationSpeed);
            var body = nodes.get(spec.parts().getFirst().id());
            if (clip == null || clip.usesGaitHeight(spec)) body.y -= gait.height();
            else body.y -= clip.lift(phase);
            float wave = (float) Math.toRadians(spec.swing() * Math.sin(t*.35));
            for (var binding : bindings.get(clip)) {
                var p = binding.part();
                var node = binding.node();
                var track = binding.track();
                if (track != null) {
                    node.xRot = track.radians(phase, 0);
                    node.yRot = track.radians(phase, 1);
                    node.zRot = track.radians(phase, 2);
                    if (p.parent() == null) {
                        node.x -= track.offset(phase, 0);
                        node.y -= track.offset(phase, 1);
                        node.z -= track.offset(phase, 2);
                        float scale = track.scale(phase);
                        node.xScale *= scale;
                        node.yScale *= scale;
                        node.zScale *= scale;
                    }
                    continue;
                }
                switch (p.motion()) {
                    case "head" -> node.yRot = (float)Math.toRadians(state.yRot);
                    case "leg" -> node.xRot = rig.legAngle(p, gait);
                    case "tail" -> node.yRot = wave * (state.motion == SpatialMotion.SWIM ? 1 : .4f);
                    case "wing" -> node.zRot = wave * (state.motion == SpatialMotion.FLIGHT ? 1 : .25f) * Math.signum(p.at()[0]);
                }
            }
        }
    }
}
