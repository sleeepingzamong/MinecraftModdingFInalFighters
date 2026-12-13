package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.FxS2CPacket;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.kosmx.playerAnim.api.layered.AnimationStack;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.core.data.KeyframeAnimation;
import dev.kosmx.playerAnim.core.util.Pair;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.WalkAnimationState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

// 해커 Z 롤백 도착 자리 홀로그램 (2026-11-21, 에코 궁처럼) — 모두에게 보임, Z를 쓸 수 있을 때만
// 서버(HackerEvents)가 "지금 Z를 쓰면 돌아갈 자리(약 3초 전)"를 0.1초마다 보내 줌 → 그 자리에 그 해커의 몸을
// 초록 반투명으로 한 번 더 그리고 발밑에 초록 원. 약 3초 늦게 해커를 따라다니는 모습이 됨
// (몸이 현재 자리와 거의 겹치면 흐려짐, Z를 쓰거나 쿨타임이 되면 서서히 사라짐)
// 방향(머리·몸)도 그때 것, 팔다리도 그때 동작 (같은 날 추가):
//   - 다리: 홀로그램 자신이 움직인 거리로 걷는 모션을 계산 (바닐라와 같은 식) → 홀로그램이 움직일 때만 걸음
//   - 웅크리기·팔 휘두르기·Better Combat 공격/자세·스킬 모션: 클라가 모든 플레이어의 몸 상태를 매 틱 기록해 두고
//     서버가 알려 준 "몇 틱 전"과 같은 때의 기록을 꺼내, 그리는 순간에만 잠깐 그 상태로 바꿔 그림 (바로 되돌림 — 화면용 값만)
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class ClientRollbackGhost {

    private static final class Ghost {
        Vec3 prev, cur;
        float prevYaw, curYaw, prevPitch, curPitch;   // 그때(약 3초 전) 바라보던 방향
        int updatedAt;
        int age = 60;             // 받은 자리가 몇 틱 전 것인지 (서버 기록 길이)
        boolean visible;
        float alpha;    // 나타남/사라짐 (0~1)
        float alphaO;
        Vec3 lastStep;            // 걷는 모션 계산용 — 지난 틱의 홀로그램 자리
        float walkPos, walkSpeed, walkSpeedO;
    }

    // 그때의 몸 상태 한 틱치 (layers = 재생 중이던 애니메이션 층: 우선순위·모션·몇 번째 틱)
    private record LayerRec(int priority, KeyframeAnimation data, int tick) {
    }

    private record Pose(float bodyOffset, boolean crouch, float attackAnim, float oAttackAnim,
                        @Nullable InteractionHand arm, List<LayerRec> layers) {
    }

    private static final int POSE_KEEP = 80;   // 4초치 (서버 롤백 60틱 + 여유)
    // 화면 밖 홀로그램을 건너뛸 때 쓰는 상자 (홀로그램 발밑 기준) — 몸(팔다리를 뻗거나 누운 자세 포함)과 발밑 원을 넉넉히 덮음
    private static final double CULL_SIDE = 2.5, CULL_DOWN = 1.0, CULL_UP = 3.0;

    private static final Map<Integer, Ghost> GHOSTS = new HashMap<>();
    private static final Map<Integer, ArrayDeque<Pose>> POSES = new HashMap<>();   // 플레이어 id → 최근 몸 상태
    private static ClientLevel lastLevel;

    private static Field layersField;
    private static boolean layersBroken;   // 애니메이션 라이브러리 구조가 바뀌어 못 읽으면 층 재생은 포기 (나머지는 그대로)

    // 홀로그램을 그리는 동안만: 렌더러가 정한 웅크림을 그때 값으로 바꿈 (RenderPlayerEvent.Pre)
    private static Entity posingPlayer;
    private static boolean posingCrouch;

    public static void handle(FxS2CPacket p) {
        Ghost g = GHOSTS.computeIfAbsent(p.entityId, id -> new Ghost());
        if (p.seed == 1) {
            Vec3 pos = new Vec3(p.x, p.y, p.z);
            // 크게 튀면(순간이동 직후 등) 미끄러지듯 따라가지 않고 바로 그 자리
            boolean jump = g.cur == null || !g.visible || g.cur.distanceToSqr(pos) > 16;
            g.prev = jump ? pos : g.cur;
            g.prevYaw = jump ? p.a : g.curYaw;
            g.prevPitch = jump ? p.b : g.curPitch;
            g.cur = pos;
            g.curYaw = p.a;
            g.curPitch = p.b;
            g.updatedAt = ClientSkillFx.now();
            g.age = p.duration > 0 ? p.duration : 60;
            g.visible = true;
            if (jump) {
                g.lastStep = null;   // 튄 거리를 걸음으로 치지 않음
            }
        } else {
            g.visible = false;
        }
    }

    // 0.1초마다 오는 자리 사이를 부드럽게 이은 홀로그램 자리 (time = 틱 + partialTick)
    private static Vec3 posAt(Ghost g, float time) {
        float k = Mth.clamp((time - g.updatedAt) / 2F, 0F, 1F);
        return g.prev.lerp(g.cur, k);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            GHOSTS.clear();
            POSES.clear();
        }
        if (mc.level == null || mc.isPaused()) {
            return;
        }
        recordPoses(mc);
        int now = ClientSkillFx.now();
        Iterator<Map.Entry<Integer, Ghost>> it = GHOSTS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Ghost> e = it.next();
            Ghost g = e.getValue();
            if (g.visible && now - g.updatedAt > 10) {
                g.visible = false;   // 갱신이 끊기면(멀어짐·접속 종료) 사라짐
            }
            g.alphaO = g.alpha;
            g.alpha = Mth.clamp(g.alpha + (g.visible ? 0.2F : -0.2F), 0F, 1F);   // 0.25초에 걸쳐 나타남/사라짐
            if ((!g.visible && g.alpha <= 0F) || mc.level.getEntity(e.getKey()) == null) {
                it.remove();
                continue;
            }
            if (g.cur != null) {
                // 걷는 모션: 바닐라 LivingEntity와 같은 식 (한 틱 움직인 수평 거리 ×4, 최대 1 → 40%씩 따라감)
                Vec3 p = posAt(g, now);
                float target = 0F;
                if (g.lastStep != null) {
                    double dx = p.x - g.lastStep.x, dz = p.z - g.lastStep.z;
                    target = Math.min((float) Math.sqrt(dx * dx + dz * dz) * 4F, 1F);
                }
                g.walkSpeedO = g.walkSpeed;
                g.walkSpeed += (target - g.walkSpeed) * 0.4F;
                g.walkPos += g.walkSpeed;
                g.lastStep = p;
            }
        }
    }

    // 모든 플레이어의 지금 몸 상태를 기록 (누가 해커인지 클라는 모르고, Z가 준비되기 전 동작도 필요해서 전부)
    private static void recordPoses(Minecraft mc) {
        Set<Integer> seen = new HashSet<>();
        for (AbstractClientPlayer pl : mc.level.players()) {
            seen.add(pl.getId());
            ArrayDeque<Pose> q = POSES.computeIfAbsent(pl.getId(), id -> new ArrayDeque<>());
            q.addLast(new Pose(Mth.wrapDegrees(pl.yBodyRot - pl.yHeadRot), pl.isCrouching(),
                    pl.attackAnim, pl.oAttackAnim, pl.swingingArm, readLayers(pl)));
            while (q.size() > POSE_KEEP) {
                q.removeFirst();
            }
        }
        POSES.keySet().retainAll(seen);
    }

    // ago틱 전 몸 상태 (기록이 아직 짧으면 가장 오래된 것, 없으면 null)
    @Nullable
    private static Pose poseAgo(int playerId, int ago) {
        ArrayDeque<Pose> q = POSES.get(playerId);
        if (q == null || q.isEmpty()) {
            return null;
        }
        int idx = Math.max(0, q.size() - 1 - ago);
        Iterator<Pose> it = q.iterator();
        for (int i = 0; i < idx; i++) {
            it.next();
        }
        return it.next();
    }

    private static List<LayerRec> readLayers(AbstractClientPlayer pl) {
        List<Pair<Integer, IAnimation>> layers = layersOf(pl);
        if (layers == null || layers.isEmpty()) {
            return List.of();
        }
        List<LayerRec> out = null;
        for (Pair<Integer, IAnimation> pair : layers) {
            KeyframeAnimationPlayer kp = unwrap(pair.getRight());
            if (kp != null && kp.isActive()) {
                if (out == null) {
                    out = new ArrayList<>(2);
                }
                out.add(new LayerRec(pair.getLeft(), kp.getData(), kp.getTick()));
            }
        }
        return out == null ? List.of() : out;
    }

    // 플레이어 애니메이션 쌓기의 층 목록 (ClientSwingInfo와 같은 방법 — private 필드라 리플렉션)
    @SuppressWarnings("unchecked")
    @Nullable
    private static List<Pair<Integer, IAnimation>> layersOf(AbstractClientPlayer pl) {
        if (layersBroken) {
            return null;
        }
        try {
            AnimationStack stack = PlayerAnimationAccess.getPlayerAnimLayer(pl);
            if (layersField == null) {
                layersField = AnimationStack.class.getDeclaredField("layers");
                layersField.setAccessible(true);
            }
            return (List<Pair<Integer, IAnimation>>) layersField.get(stack);
        } catch (Throwable t) {
            layersBroken = true;
            return null;
        }
    }

    // 층 안쪽까지 풀어서 실제 모션 재생기
    @Nullable
    private static KeyframeAnimationPlayer unwrap(IAnimation anim) {
        for (int depth = 0; depth < 4 && anim != null; depth++) {
            if (anim instanceof KeyframeAnimationPlayer kp) {
                return kp;
            }
            if (anim instanceof ModifierLayer<?> layer) {
                anim = layer.getAnimation();
                continue;
            }
            return null;
        }
        return null;
    }

    // 걷는 모션 상태를 (speedOld, speed, position) 그대로 맞춤 — WalkAnimationState엔 값을 직접 넣는 방법이 없어서
    // setSpeed·update 두 번으로 만듦 (update = speedOld ← speed, speed 갱신, position += speed 순서)
    private static void setWalk(WalkAnimationState wa, float speedO, float speed, float pos) {
        wa.setSpeed(pos - speed - wa.position());
        wa.update(0F, 0F);       // position = pos - speed
        wa.setSpeed(speedO);
        wa.update(speed, 1F);    // speedOld = speedO, speed = speed, position = pos
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        GHOSTS.clear();
        POSES.clear();
        lastLevel = null;
    }

    // 홀로그램을 그리는 중이면 웅크림을 그때 값으로 (렌더러가 지금 값으로 정한 직후, 모델 자세 계산 직전에 불림)
    @SubscribeEvent
    public static void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
        if (posingPlayer != null && event.getEntity() == posingPlayer && GhostRender.isRendering()) {
            event.getRenderer().getModel().crouching = posingCrouch;
        }
    }

    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || GHOSTS.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        float pt = event.getPartialTick();
        int now = ClientSkillFx.now();
        PoseStack ps = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        Frustum frustum = null;   // 그릴 홀로그램이 있을 때만 만듦

        for (Map.Entry<Integer, Ghost> e : GHOSTS.entrySet()) {
            Ghost g = e.getValue();
            float alpha = Mth.lerp(pt, g.alphaO, g.alpha);
            if (alpha <= 0.01F || g.cur == null
                    || !(mc.level.getEntity(e.getKey()) instanceof AbstractClientPlayer player) || player.isInvisible()) {
                continue;
            }
            // 0.1초마다 오는 자리·방향 사이를 부드럽게 이어 줌
            float k = Mth.clamp((now - g.updatedAt + pt) / 2F, 0F, 1F);
            Vec3 pos = g.prev.lerp(g.cur, k);
            // 화면 밖 홀로그램은 그리지 않음 (2026-12-13 최적화) — 홀로그램 하나는 플레이어를 통째로 한 번 더 그리는 거라
            // 무거운데, 해커 본인 1인칭에선 3초 전 자리가 대개 등 뒤라 안 보임 (어차피 화면 밖이라 결과는 같음).
            // 나타남/사라짐·걷는 모션은 틱에서 따로 갱신되므로, 다시 화면에 들어오면 끊김 없이 이어짐
            if (frustum == null) {
                frustum = FxDraw.viewFrustum(event);
            }
            if (!frustum.isVisible(new AABB(pos.x - CULL_SIDE, pos.y - CULL_DOWN, pos.z - CULL_SIDE,
                    pos.x + CULL_SIDE, pos.y + CULL_UP, pos.z + CULL_SIDE))) {
                continue;
            }
            float yaw = Mth.rotLerp(k, g.prevYaw, g.curYaw);
            float pitch = Mth.lerp(k, g.prevPitch, g.curPitch);
            // 지금 몸과 거의 겹치면(3초 동안 가만히 있었으면) 흐리게 — 몸 안에 유령이 겹쳐 보이지 않게
            double gap = pos.distanceTo(player.getPosition(pt));
            float near = (float) Mth.clamp((gap - 0.4) / 0.8, 0.0, 1.0);
            if (near <= 0.01F) {
                continue;
            }
            float flicker = 0.85F + 0.15F * Mth.sin((now + pt) * 0.9F + e.getKey());
            float a = 0.38F * alpha * near * flicker;
            Pose pose = poseAgo(player.getId(), g.age);
            boolean crouch = pose != null && pose.crouch();

            // 초록 반투명 몸 (그 해커 모습, 그때 바라보던 방향·그때 동작으로)
            // 그리는 동안만 방향·걷는 모션·휘두르기·애니메이션 층을 그때 값으로 바꿨다가 바로 되돌림 (클라 화면용 값이라 서버·조작과 무관)
            EntityRenderer<? super AbstractClientPlayer> renderer = mc.getEntityRenderDispatcher().getRenderer(player);
            if (renderer instanceof PlayerRenderer playerRenderer) {
                ResourceLocation skin = playerRenderer.getTextureLocation(player);
                float yRot = player.getYRot(), yRotO = player.yRotO, xRot = player.getXRot(), xRotO = player.xRotO;
                float body = player.yBodyRot, bodyO = player.yBodyRotO, head = player.yHeadRot, headO = player.yHeadRotO;
                WalkAnimationState wa = player.walkAnimation;
                float waSpeedO = wa.speed(0F), waSpeed = wa.speed(), waPos = wa.position();
                float atk = player.attackAnim, atkO = player.oAttackAnim;
                InteractionHand arm = player.swingingArm;
                List<Pair<Integer, IAnimation>> layers = layersOf(player);
                List<Pair<Integer, IAnimation>> savedLayers = layers == null ? null : new ArrayList<>(layers);
                ps.pushPose();
                try {
                    float bodyYaw = yaw + (pose != null ? pose.bodyOffset() : 0F);
                    player.setYRot(yaw);
                    player.yRotO = yaw;
                    player.setXRot(pitch);
                    player.xRotO = pitch;
                    player.yBodyRot = bodyYaw;
                    player.yBodyRotO = bodyYaw;
                    player.yHeadRot = yaw;
                    player.yHeadRotO = yaw;
                    setWalk(wa, g.walkSpeedO, g.walkSpeed, g.walkPos);
                    player.attackAnim = pose != null ? pose.attackAnim() : 0F;
                    player.oAttackAnim = pose != null ? pose.oAttackAnim() : 0F;
                    if (pose != null && pose.arm() != null) {
                        player.swingingArm = pose.arm();
                    }
                    if (layers != null) {
                        // 지금 재생 중인 모션(공격·자세)은 빼고, 그때 재생 중이던 모션을 그때 틱부터 다시 세워 넣음
                        layers.clear();
                        if (pose != null) {
                            for (LayerRec r : pose.layers()) {
                                try {
                                    layers.add(new Pair<>(r.priority(), new KeyframeAnimationPlayer(r.data(), r.tick())));
                                } catch (RuntimeException ignored) {
                                    // 이상한 모션 데이터 하나는 건너뜀
                                }
                            }
                        }
                    }
                    posingPlayer = player;
                    posingCrouch = crouch;
                    // 웅크리면 바닐라처럼 1/8칸 내려 그림 (유령 렌더는 렌더러를 직접 불러서 이 보정이 자동으로 안 들어감)
                    ps.translate(pos.x - cam.x, pos.y - cam.y - (crouch ? 0.125 : 0.0), pos.z - cam.z);
                    GhostRender.renderWith(playerRenderer, player, pt, ps,
                            GhostRender.skinOnly(buffers, skin, 0.3F, 1.0F, 0.55F, a), LightTexture.FULL_BRIGHT, 0, 0, 0);
                } finally {
                    posingPlayer = null;
                    if (layers != null) {
                        layers.clear();
                        layers.addAll(savedLayers);
                    }
                    setWalk(wa, waSpeedO, waSpeed, waPos);
                    player.attackAnim = atk;
                    player.oAttackAnim = atkO;
                    player.swingingArm = arm;
                    player.setYRot(yRot);
                    player.yRotO = yRotO;
                    player.setXRot(xRot);
                    player.xRotO = xRotO;
                    player.yBodyRot = body;
                    player.yBodyRotO = bodyO;
                    player.yHeadRot = head;
                    player.yHeadRotO = headO;
                    ps.popPose();
                }
                buffers.endBatch(ModRenderTypes.ghost(skin));
            }

            // 발밑 초록 원 (살짝 숨 쉬듯)
            FxDraw.begin(ps, cam);
            VertexConsumer vc = buffers.getBuffer(ModRenderTypes.FX_GLOW);
            Vec3 feet = pos.add(0, 0.05, 0);
            double r = 0.48 + 0.05 * Mth.sin((now + pt) * 0.25F);
            FxDraw.ring(vc, feet, new Vec3(0, 1, 0), r, 0.06, 40, 0.25F, 1.0F, 0.45F, 0.8F * alpha * near);
            FxDraw.disk(vc, feet, new Vec3(0, 1, 0), r, 24, 0.2F, 1.0F, 0.45F, 0.18F * alpha * near);
            buffers.endBatch(ModRenderTypes.FX_GLOW);
        }
    }

    // 다른 코드가 "이 엔티티가 지금 홀로그램을 띄우는 중인지" 물을 때 (지금은 안 씀, 확장용)
    static boolean hasGhost(Entity e) {
        Ghost g = GHOSTS.get(e.getId());
        return g != null && g.visible;
    }
}
