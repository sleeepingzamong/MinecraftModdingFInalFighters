package com.example.examplemod.client;

import com.example.examplemod.registry.ModSounds;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;

// 손오공 Z/X 차징음 "우웅~" (sounds/skill/monkey_charge.ogg 반복). 차징할수록 높고 커지고,
// 차징이 끝나면(놓거나 끊김) 0.15초에 걸쳐 꺼짐. 소리는 그 플레이어를 따라다님
public class ChargeHumSound extends AbstractTickableSoundInstance {

    private final Entity entity;
    private final int entityId;

    public ChargeHumSound(Entity entity, int entityId) {
        super(ModSounds.MONKEY_CHARGE.get(), SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
        this.entity = entity;
        this.entityId = entityId;
        this.looping = true;
        this.delay = 0;
        this.volume = 0.2F;
        this.pitch = 0.75F;
        this.x = entity.getX();
        this.y = entity.getY() + 1.0;
        this.z = entity.getZ();
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        float p = ClientChargeStates.progress(entityId);
        if (p < 0F || entity.isRemoved()) {
            volume -= 0.12F;
            if (volume <= 0.01F) {
                stop();
            }
            return;
        }
        x = entity.getX();
        y = entity.getY() + 1.0;
        z = entity.getZ();
        volume = 0.25F + 0.45F * p;
        pitch = 0.75F + 0.55F * p;
    }
}
