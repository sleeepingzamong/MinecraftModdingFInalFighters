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

    private final Kind kind;
    private final int beamId;

    public LaserSound(Kind kind, int beamId, Vec3 pos) {
        super(kind == Kind.LOOP ? ModSounds.LASER_LOOP.get() : ModSounds.LASER_IMPACT.get(),
                SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
        this.kind = kind;
        this.beamId = beamId;
        this.looping = true;
        this.delay = 0;
        this.volume = 0.01F;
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
        // 음량 1을 넘기면 소리 크기는 그대로고 들리는 거리만 늘어남 (16칸 × 음량)
        volume = kind == Kind.LOOP ? 2.0F : 1.5F;
    }
}
