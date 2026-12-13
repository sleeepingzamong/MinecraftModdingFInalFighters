package com.example.examplemod.client;

import com.example.examplemod.registry.ModSounds;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

// 사이보그 레이저 반복음 (클라 ClientSkillFx가 빔마다 켬)
//  - LOOP: 쏘는 동안 "위이잉" — 사이보그 가슴 코어 위치에서, 32칸까지
//  - IMPACT: 빔 끝(벽·허공 끝)에서 "지직" — 빔 끝이 움직이면 따라감
// 빔이 사라지면(발사 끝·사망) 0.2초에 걸쳐 꺼짐. 꺼지는 "치익"은 서버가 따로 재생
public class LaserSound extends AbstractTickableSoundInstance {

    public enum Kind { LOOP, IMPACT }

    // 음량 1을 넘기면 소리 크기는 그대로고 들리는 거리만 늘어남 (16칸 × 음량): 반복음 32칸, 착탄음 24칸
    private static final float LOOP_VOLUME = 2.0F, IMPACT_VOLUME = 1.5F;

    private final Kind kind;
    private final int beamId;

    public LaserSound(Kind kind, int beamId, Vec3 pos) {
        super(kind == Kind.LOOP ? ModSounds.LASER_LOOP.get() : ModSounds.LASER_IMPACT.get(),
                SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
        this.kind = kind;
        this.beamId = beamId;
        this.looping = true;
        this.delay = 0;
        // 처음부터 제 음량으로 시작해야 함 (2026-12-13 수정). 마인크래프트는 "들리는 거리"를 소리를 트는 순간의 음량으로
        // 한 번만 정하고 그 뒤로는 안 바꿈. 예전엔 0.01로 시작해서 거리가 16칸으로 굳어 버렸음 → 16칸 넘게 떨어진 사람은
        // 발사음("쾅") 뒤에 반복음이 통째로 안 들렸고, 시전자도 빔이 16칸 넘게 뻗으면 착탄음("지직")이 끊겼음
        this.volume = kind == Kind.LOOP ? LOOP_VOLUME : IMPACT_VOLUME;
        this.x = pos.x;
        this.y = pos.y;
        this.z = pos.z;
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        Vec3 p = ClientSkillFx.laserSoundPos(beamId, kind == Kind.IMPACT);
        if (p == null) {
            volume -= 0.3F;
            if (volume <= 0.01F) {
                stop();
            }
            return;
        }
        x = p.x;
        y = p.y;
        z = p.z;
        volume = kind == Kind.LOOP ? LOOP_VOLUME : IMPACT_VOLUME;
    }
}
