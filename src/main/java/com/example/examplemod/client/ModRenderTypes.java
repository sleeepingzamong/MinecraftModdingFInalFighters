package com.example.examplemod.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

// 커스텀 렌더 타입 모음 (RenderType을 상속해야 protected 상태 조각에 접근 가능)
public class ModRenderTypes extends RenderType {

    private ModRenderTypes(String name, VertexFormat format, VertexFormat.Mode mode, int bufferSize,
                           boolean affectsCrumbling, boolean sortOnUpload, Runnable setup, Runnable clear) {
        super(name, format, mode, bufferSize, affectsCrumbling, sortOnUpload, setup, clear);
    }

    // 하늘 마스크: 색은 안 쓰고 깊이만 기록 → 이 픽셀 뒤의 지형/엔티티가 그려지지 않아
    // 하늘(먼저 그려진 것)만 남는다. 하늘 렌더 직후(AFTER_SKY)에 그려야 효과가 있음.
    public static final RenderType SKY_MASK = create("examplemod_sky_mask",
            DefaultVertexFormat.POSITION, VertexFormat.Mode.QUADS, 256, false, false,
            CompositeState.builder()
                    .setShaderState(POSITION_SHADER)
                    .setWriteMaskState(new WriteMaskStateShard(false, true))
                    .setCullState(NO_CULL)
                    .createCompositeState(false));

    // 가드 문양: entityTranslucent와 같되 깊이를 기록하지 않음 → 뒤에 있는 무기를 가리지 않고 비쳐 보임.
    // 엔티티·파티클을 다 그린 뒤(AFTER_PARTICLES)에 그려야 무기 위에 제대로 겹쳐짐
    public static final RenderType GUARD_EMBLEM = create("examplemod_guard_emblem",
            DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256, true, true,
            CompositeState.builder()
                    .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                    .setTextureState(new TextureStateShard(
                            new ResourceLocation("examplemod", "textures/misc/guard_emblem.png"), false, false))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setLightmapState(LIGHTMAP)
                    .setOverlayState(OVERLAY)
                    .setWriteMaskState(COLOR_WRITE)
                    .createCompositeState(true));

    // ===== 스킬 연출용 (ClientSkillFx 등) — 전부 AFTER_PARTICLES에서 그리고 바로 endBatch =====

    // 빛나는 선·면 (스턴 전기, 해머 노란 균열, 여의봉 충격파): 위치+색만, 더하기 혼합(번개와 같은 방식) → 빛나 보임.
    // 깊이는 검사만 하고 기록은 안 함 (겹친 빛끼리 서로 가리지 않음)
    public static final RenderType FX_GLOW = create("examplemod_fx_glow",
            DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 8192, false, false,
            CompositeState.builder()
                    .setShaderState(POSITION_COLOR_SHADER)
                    .setTransparencyState(LIGHTNING_TRANSPARENCY)
                    .setWriteMaskState(COLOR_WRITE)
                    .setCullState(NO_CULL)
                    .createCompositeState(false));

    // 어두운 반투명 선·면 (도적 순간이동 가로선, 해킹 글리치 조각): 일반 반투명 혼합 — 더하기 혼합으론 검정이 안 보여서 따로
    public static final RenderType FX_TINT = create("examplemod_fx_tint",
            DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 8192, false, true,
            CompositeState.builder()
                    .setShaderState(POSITION_COLOR_SHADER)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setWriteMaskState(COLOR_WRITE)
                    .setCullState(NO_CULL)
                    .createCompositeState(false));

    // 단단한 색 상자 (늘어나는 여의봉): 불투명 + 깊이 기록 → 제 몸끼리 제대로 가려짐
    public static final RenderType FX_SOLID = create("examplemod_fx_solid",
            DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 4096, false, false,
            CompositeState.builder()
                    .setShaderState(POSITION_COLOR_SHADER)
                    .setTransparencyState(NO_TRANSPARENCY)
                    .setWriteMaskState(COLOR_DEPTH_WRITE)
                    .setCullState(NO_CULL)
                    .createCompositeState(false));

    // 그림 한 장짜리 반투명 판 (손오공 광배·종, 사이보그 배터리): 가드 문양과 같은 방식(깊이 기록 없음), 그림만 바꿔 씀
    private static final java.util.Map<ResourceLocation, RenderType> DECALS = new java.util.HashMap<>();

    public static RenderType decal(ResourceLocation texture) {
        return DECALS.computeIfAbsent(texture, tex -> create("examplemod_decal",
                DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256, true, true,
                CompositeState.builder()
                        .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                        .setTextureState(new TextureStateShard(tex, false, false))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setLightmapState(LIGHTMAP)
                        .setOverlayState(OVERLAY)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false)));
    }

    // 빛나는 아이템 덧칠 (검사 궁 푸른 칼날, 2026-11-15): 손에 든 아이템 모델을 한 번 더 그리되
    // 조명 없이(발광) 색만 곱해서 더하기 혼합 → 칼날이 파랗게 빛남. 그림의 투명한 칸은 알파로 걸러져 안 더해짐
    public static final RenderType ITEM_GLOW = create("examplemod_item_glow",
            DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 1536, true, false,
            CompositeState.builder()
                    .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                    .setTextureState(new TextureStateShard(
                            net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS, false, false))
                    .setTransparencyState(LIGHTNING_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setOverlayState(OVERLAY)
                    .setWriteMaskState(COLOR_WRITE)
                    .createCompositeState(false));

    // 반투명 유령 몸 (도적 투명 페이드·근접 아지랑이·본인 F5, 해킹 RGB 잔상): 플레이어 스킨 그대로 + 깊이 기록 없음.
    // 깊이를 안 써서 몸 뒤쪽 면도 비쳐 보이는데, 흐릿한 유령이라 오히려 자연스러움
    private static final java.util.Map<ResourceLocation, RenderType> GHOSTS = new java.util.HashMap<>();

    public static RenderType ghost(ResourceLocation skin) {
        return GHOSTS.computeIfAbsent(skin, tex -> create("examplemod_ghost",
                DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256, true, true,
                CompositeState.builder()
                        .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                        .setTextureState(new TextureStateShard(tex, false, false))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setLightmapState(LIGHTMAP)
                        .setOverlayState(OVERLAY)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false)));   // 발광 테두리 계산엔 안 끼움
    }
}
