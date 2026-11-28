package com.example.examplemod.client;

import dev.kosmx.playerAnim.api.layered.AnimationStack;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.core.util.Pair;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationAccess;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.Entity;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Locale;

// 지금 이 플레이어가 "어떻게 휘두르는 중인지" (2026-11-21) — 평타 이펙트를 실제 칼 궤적에 맞추려고 씀
// Better Combat은 공격 모션을 플레이어 애니메이션 쌓기(우선순위 2000 층)에 넣고 재생함.
// 그 모션의 이름(예: two_handed_slash_vertical_left = "왼쪽 위에서 내려 베기")을 읽어 모양으로 바꿈.
// 남의 화면에서도 BC가 같은 모션을 재생하므로 누구 화면에서나 같은 결과. 못 읽으면 null (호출 쪽이 기본 모양 사용)
public final class ClientSwingInfo {

    public enum Kind { HORIZONTAL, VERTICAL, SPIN, THRUST }

    // side: +1 = 오른쪽(가로)·오른쪽 위(세로)에서 시작, -1 = 왼쪽에서 시작, 0 = 정면(내려찍기)
    public record Swing(Kind kind, int side) {
    }

    private static final int BC_ATTACK_LAYER = 2000;   // Better Combat 공격 모션 층 우선순위
    private static Field layersField;
    private static boolean broken;                     // 한 번 실패하면 더는 시도 안 함 (라이브러리 구조가 바뀐 경우)

    private ClientSwingInfo() {
    }

    @Nullable
    public static Swing current(@Nullable Entity entity) {
        if (broken || !(entity instanceof AbstractClientPlayer player)) {
            return null;
        }
        try {
            AnimationStack stack = PlayerAnimationAccess.getPlayerAnimLayer(player);
            if (layersField == null) {
                layersField = AnimationStack.class.getDeclaredField("layers");
                layersField.setAccessible(true);
            }
            for (Object o : (List<?>) layersField.get(stack)) {
                if (o instanceof Pair<?, ?> pair && Integer.valueOf(BC_ATTACK_LAYER).equals(pair.getLeft())
                        && pair.getRight() instanceof IAnimation anim) {
                    String name = activeName(anim);
                    if (name != null) {
                        return parse(name);
                    }
                }
            }
        } catch (Throwable t) {
            broken = true;
        }
        return null;
    }

    // 층 안쪽까지 풀어서 재생 중인 모션의 이름 (끝난 모션이면 null)
    @Nullable
    private static String activeName(IAnimation anim) {
        for (int depth = 0; depth < 4 && anim != null; depth++) {
            if (anim instanceof KeyframeAnimationPlayer player) {
                Object name = player.getData().extraData.get("name");
                return player.isActive() && name instanceof String s ? s : null;
            }
            if (anim instanceof ModifierLayer<?> layer) {
                anim = layer.getAnimation();
                continue;
            }
            return null;
        }
        return null;
    }

    static Swing parse(String raw) {
        String n = raw.toLowerCase(Locale.ROOT);
        int side = n.endsWith("_left") || n.contains("_left_") ? -1 : (n.endsWith("_right") || n.contains("_right_") ? 1 : 0);
        if (n.contains("spin")) {
            return new Swing(Kind.SPIN, 1);
        }
        if (n.contains("stab") || n.contains("punch")) {
            return new Swing(Kind.THRUST, 0);
        }
        if (n.contains("vertical") || n.contains("slam") || n.contains("uppercut")) {
            return new Swing(Kind.VERTICAL, side);
        }
        return new Swing(Kind.HORIZONTAL, side == 0 ? 1 : side);
    }
}
