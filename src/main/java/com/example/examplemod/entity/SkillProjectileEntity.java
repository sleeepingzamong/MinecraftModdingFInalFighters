package com.example.examplemod.entity;

import com.example.examplemod.capability.PlayerCombatDataProvider;
import com.example.examplemod.combat.CharacterType;
import com.example.examplemod.combat.CombatSync;
import com.example.examplemod.combat.DojukMarkEvents;
import com.example.examplemod.combat.GamblerEvents;
import com.example.examplemod.combat.SkillType;
import com.example.examplemod.registry.ModEntities;
import com.example.examplemod.registry.ModItems;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.Entity;

public class SkillProjectileEntity extends ThrowableItemProjectile {

    private double maxDistanceSqr = -1.0;   // -1 = 제한 없음
    private Vec3 startPos;
    private float damage = 6.0F;            // 기본 데미지 (스킬1·2)
    // 복사 시스템: 이 투사체가 어느 캐릭터의 몇 번 스킬인지 (서버 전용)
    private CharacterType sourceCharacter = CharacterType.NONE;
    private SkillType sourceSlot = null;
    // 히트박스 배율 — 클라이언트까지 동기화해야 클라 박스도 같이 커짐
    private static final EntityDataAccessor<Float> DATA_HITBOX_SCALE =
            SynchedEntityData.defineId(SkillProjectileEntity.class, EntityDataSerializers.FLOAT);
    // 발사 시 찍은 시선 방향 (클라 렌더러가 이 방향으로 회전)
    private static final EntityDataAccessor<Float> DATA_LAUNCH_YAW =
            SynchedEntityData.defineId(SkillProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_LAUNCH_PITCH =
            SynchedEntityData.defineId(SkillProjectileEntity.class, EntityDataSerializers.FLOAT);

    public SkillProjectileEntity(EntityType<? extends ThrowableItemProjectile> type, Level level) {
        super(type, level);
    }

    public SkillProjectileEntity(Level level, LivingEntity shooter) {
        super(ModEntities.SKILL_PROJECTILE.get(), shooter, level);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_HITBOX_SCALE, 1.0F);
        this.entityData.define(DATA_LAUNCH_YAW, 0.0F);
        this.entityData.define(DATA_LAUNCH_PITCH, 0.0F);
    }

    @Override
    protected Item getDefaultItem() {
        return ModItems.RUYI_JINGU_BANG.get();   // ← 발사체가 보일 모습 (여의봉)
    }

    @Override
    protected float getGravity() {
        // 해머 투척만 포물선 낙하 (0.03 = 화살보다 완만), 나머지는 직선
        if (this.getItem().is(ModItems.HAMMER_THROWN.get())) {
            return 0.03F;
        }
        return 0.0F;
    }

    public void setMaxDistance(double distance) {
        // 0 이하 = 사거리 무제한 (그냥 제곱하면 -1이 +1이 되는 함정이 있어서 명시 처리)
        this.maxDistanceSqr = distance <= 0 ? -1.0 : distance * distance;
        this.startPos = position();   // 발사 지점 기억
    }

    public void setDamage(float damage) {
        this.damage = damage;
    }

    public void setSource(CharacterType character, SkillType slot) {
        this.sourceCharacter = character;
        this.sourceSlot = slot;
    }

    // 도박사: 카드 명중 → 부착 / 총알 명중 → 카드에 액면가 누적 (아이템 종류로 식별)
    private void recordGamblerCard(Entity victim) {
        if (!(victim instanceof LivingEntity living) || !(this.getOwner() instanceof ServerPlayer shooter)) {
            return;
        }
        if (this.getItem().is(ModItems.CARD.get())) {
            GamblerEvents.attachCard(shooter, living);
        } else if (this.getItem().is(ModItems.BULLET.get())) {
            GamblerEvents.onBulletHit(shooter, living, (int) this.damage);
        }
    }

    // 지난 틱 위치~현재 위치 사이를 촘촘히 채움 → 빠르게 날아도 끊기지 않는 불꽃 선
    private void spawnFeatherTrail() {
        double dx = this.getX() - this.xo;
        double dy = this.getY() - this.yo;
        double dz = this.getZ() - this.zo;
        for (int i = 0; i < 4; i++) {
            double t = i / 4.0;
            this.level().addParticle(ParticleTypes.FLAME,
                    this.xo + dx * t, this.yo + dy * t, this.zo + dz * t, 0.0, 0.01, 0.0);
        }
        if (this.random.nextInt(3) == 0) {
            this.level().addParticle(ParticleTypes.SMALL_FLAME,
                    this.getX(), this.getY(), this.getZ(),
                    (this.random.nextDouble() - 0.5) * 0.04, 0.03, (this.random.nextDouble() - 0.5) * 0.04);
        }
    }

    // 불사조 깃털(Z): 명중 시 화상 (아이템 종류로 식별)
    private void recordPhoenixBurn(Entity victim) {
        if (this.getItem().is(ModItems.PHOENIX_FEATHER.get())
                && victim instanceof LivingEntity living
                && this.getOwner() instanceof ServerPlayer shooter) {
            com.example.examplemod.combat.PhoenixEvents.applyFeatherBurn(shooter, living);   // 불붙는 소리 + 화상
        }
    }

    // 리볼버 총알 헤드샷: 탄이 대상 눈높이 부근(머리)에 맞았으면 true
    private boolean isHeadshot(Entity victim) {
        if (!this.getItem().is(ModItems.BULLET.get())) {
            return false;   // 헤드샷은 총알만
        }
        if (!(victim instanceof LivingEntity living)) {
            return false;
        }
        return this.getY() >= living.getEyeY() - 0.1D;
    }

    private static final float HEADSHOT_BONUS = 1.0F;   // 헤드샷 추가 데미지

    // 헤드샷 데미지 계산 + 크리티컬 연출 (별 파티클 + 타격음)
    private float applyHeadshot(Entity victim) {
        float dealt = this.damage;
        if (isHeadshot(victim)) {
            dealt += HEADSHOT_BONUS;
            if (this.level() instanceof ServerLevel serverLevel && victim instanceof LivingEntity living) {
                serverLevel.sendParticles(ParticleTypes.CRIT,
                        living.getX(), living.getEyeY() + 0.2D, living.getZ(),
                        12, 0.3D, 0.2D, 0.3D, 0.25D);
                serverLevel.playSound(null, living.getX(), living.getEyeY(), living.getZ(),
                        SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 1.0F, 1.2F);
            }
        }
        return dealt;
    }

    // 궤적 빛점 1개 전송 — 기본 32칸 거리 제한을 넘겨서 멀리서도 보이게 플레이어별 강제 전송
    private void sendTrailParticle(ServerLevel level, double x, double y, double z) {
        for (ServerPlayer viewer : level.players()) {
            level.sendParticles(viewer, net.minecraft.core.particles.ParticleTypes.END_ROD, true,
                    x, y, z, 1, 0.02D, 0.02D, 0.02D, 0.0D);
        }
    }

    // 해머 투척(Z): 명중 시 스턴 + "땅!" 소리
    private void recordHammerStun(Entity victim) {
        if (!this.getItem().is(ModItems.HAMMER_THROWN.get())) {
            return;
        }
        if (victim instanceof LivingEntity living && this.level() instanceof ServerLevel serverLevel) {
            com.example.examplemod.combat.StunManager.stun(living, com.example.examplemod.combat.HammerSkills.THROW_STUN_TICKS);
            serverLevel.playSound(null, living.getX(), living.getY(), living.getZ(),
                    SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.7F, 1.6F);
            serverLevel.sendParticles(ParticleTypes.CRIT,
                    living.getX(), living.getEyeY() + 0.3D, living.getZ(),
                    10, 0.3D, 0.2D, 0.3D, 0.2D);
        }
    }

    // 도적 표창(X)이면: 던진 사람에게 표식 기록 + 맞은 대상 머리 위에 단검 표시
    private void recordDojukMark(Entity victim) {
        if (this.sourceCharacter != CharacterType.DOJUK || this.sourceSlot != SkillType.SKILL_2) {
            return;
        }
        if (victim instanceof LivingEntity living && this.getOwner() instanceof ServerPlayer shooter) {
            DojukMarkEvents.applyMark(shooter, living);
        }
    }

    public void setLaunchDirection(float yaw, float pitch) {
        this.entityData.set(DATA_LAUNCH_YAW, yaw);
        this.entityData.set(DATA_LAUNCH_PITCH, pitch);
    }

    public float getLaunchYaw() {
        return this.entityData.get(DATA_LAUNCH_YAW);
    }

    public float getLaunchPitch() {
        return this.entityData.get(DATA_LAUNCH_PITCH);
    }

    public void setHitboxScale(float scale) {
        this.entityData.set(DATA_HITBOX_SCALE, scale);
        this.refreshDimensions();
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return super.getDimensions(pose).scale(this.entityData.get(DATA_HITBOX_SCALE));
    }

    // 클라에서 배율 동기화 값이 도착하면(스폰 포함) 박스를 다시 계산
    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (DATA_HITBOX_SCALE.equals(key)) {
            this.refreshDimensions();
        }
    }

    @Override
public void tick() {
    super.tick();
    // 불사조 깃털(Z): 불꽃 꼬리는 각 클라가 직접 그림 (패킷 없음). 처음 2틱은 쏜 사람 눈앞이라 생략
    if (this.level().isClientSide && this.isAlive() && this.tickCount > 2
            && this.getItem().is(ModItems.PHOENIX_FEATHER.get())) {
        spawnFeatherTrail();
    }
    if (this.level().isClientSide || !this.isAlive()) {
        return;
    }

    // 해머 투척: 회전하는 "해머 머리"를 따라 빛점을 남김 → 궤적이 나선(뺑글뺑글)으로 그려짐
    // 회전 각도는 렌더러(SkillProjectileRenderer)의 틱당 -40도와 같은 공식으로 계산
    if (this.getItem().is(ModItems.HAMMER_THROWN.get()) && this.level() instanceof ServerLevel serverLevel) {
        // 연출용 과장 값 (B안): 실제 모델 회전(-40)보다 빠르게 돌려서 고리가 확실히 맺히게
        final double spinDegPerTick = -120.0;  // 궤적 회전 속도 (모델과 독립)
        final double headRadius = 1.5;         // 고리 반지름 (블록)
        final double centerYOffset = 0.4;      // 나선 중심 높이 보정
        final int samplesPerTick = 4;          // 틱당 샘플 수 — 고리가 매끈하게

        Vec3 vel = this.getDeltaMovement();
        Vec3 forward = new Vec3(vel.x, 0.0, vel.z);
        forward = forward.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : forward.normalize();

        for (int i = 0; i < samplesPerTick; i++) {
            double step = (double) i / samplesPerTick;
            double sampleTick = this.tickCount - step;
            double angle = Math.toRadians(sampleTick * spinDegPerTick);
            Vec3 base = this.position().subtract(vel.scale(step));
            sendTrailParticle(serverLevel,
                    base.x + forward.x * Math.sin(angle) * headRadius,
                    base.y + centerYOffset + Math.cos(angle) * headRadius,
                    base.z + forward.z * Math.sin(angle) * headRadius);
        }
    }

    // 원숭이 궁 "여래신장" 부처: 금빛 기운 — 노란 이펙트 여러 개가 주위를 감쌈
    if (this.getItem().is(ModItems.BUDDA.get()) && this.level() instanceof ServerLevel serverLevel) {
        final net.minecraft.core.particles.DustParticleOptions GOLD_DUST =
                new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(1.0F, 0.85F, 0.2F), 1.6F);

        // 1) 주위를 도는 금빛 점 3개 (공전 오라)
        for (int i = 0; i < 3; i++) {
            double angle = Math.toRadians(this.tickCount * 25.0 + i * 120.0);
            serverLevel.sendParticles(GOLD_DUST,
                    this.getX() + Math.cos(angle) * 0.9,
                    this.getY() + 0.4 + Math.sin(this.tickCount * 0.3 + i * 2.0) * 0.3,
                    this.getZ() + Math.sin(angle) * 0.9,
                    1, 0, 0, 0, 0);
        }
        // 2) 몸 주변에 퍼지는 노란 잔광
        serverLevel.sendParticles(GOLD_DUST,
                this.getX(), this.getY() + 0.4, this.getZ(), 4, 0.5, 0.5, 0.5, 0.02);
        // 3) 금빛 불꽃 반짝 (2틱마다)
        if (this.tickCount % 2 == 0) {
            serverLevel.sendParticles(net.minecraft.core.particles.ParticleTypes.FLAME,
                    this.getX(), this.getY() + 0.4, this.getZ(), 2, 0.3, 0.3, 0.3, 0.01);
        }
    }

    // 히트박스에 닿는 적 직접 판정 (직선 판정만으론 큰 박스가 반영 안 됨)
    // 2026-11-21: 모델 중심 기준 원기둥 + 지난 틱→이번 틱 사이를 촘촘히 훑음 → 쏘는 방향과 무관, 빠른 탄도 사이를 안 건너뜀
    double[] shape = this.hitShape();
    Vec3 from = new Vec3(this.xo, this.yo, this.zo);
    Vec3 to = this.position();
    AABB search = new AABB(from, to).inflate(shape[0] + 0.5, Math.max(-shape[1], shape[2]) + 0.5, shape[0] + 0.5);
    for (Entity e : this.level().getEntities(this, search, this::canHitEntity)) {
        if (e instanceof LivingEntity && sweptTouches(e.getBoundingBox(), from, to, shape)) {
            this.recordDojukMark(e);
            this.impactFxEntity(e);   // 총알 불꽃·부처 충격파 (데미지 전에 — 헤드샷 판정 위치가 그대로일 때)
            boolean ultDamage = this.sourceSlot == SkillType.ULTIMATE;   // 궁극기 투사체는 시전자 게이지 충전 없음
            if (ultDamage) {
                com.example.examplemod.combat.UltimateGaugeEvents.setUltimateDamage(true);
            }
            // 데미지 0짜리 연출용 투사체는 타격 처리 건너뜀
            if (this.damage > 0) {
                float dealt = this.applyHeadshot(e);
                com.example.examplemod.combat.FloatingDamageNumbers.bulletHeadshot =
                        this.getItem().is(ModItems.BULLET.get()) && this.isHeadshot(e);
                e.hurt(this.damageSources().thrown(this, this.getOwner()), dealt);
                com.example.examplemod.combat.FloatingDamageNumbers.bulletHeadshot = false;
            }
            if (ultDamage) {
                com.example.examplemod.combat.UltimateGaugeEvents.setUltimateDamage(false);
            }
            this.recordGamblerCard(e);   // 총알 데미지가 들어간 뒤 누적/폭발 판정
            this.recordHammerStun(e);
            this.recordPhoenixBurn(e);
            this.discard();
            return;
        }
    }

    // 거리/수명 소멸 (기존) — 부처는 금가루로 흩어지는 연출
    if (this.maxDistanceSqr >= 0 && this.startPos != null
            && this.position().distanceToSqr(this.startPos) >= this.maxDistanceSqr) {
        this.fadeFx();
        this.discard();
        return;
    }
    if (this.tickCount > 100) {
        this.fadeFx();
        this.discard();
    }
}

    // ===== 2026-11-15 연출 3차: 총알·부처 착탄 (클라 ClientImpactFx가 그림) =====

    // 사람·몹에 맞음: 총알 = 작은 불꽃 + 금빛 칩 + "틱"(헤드샷은 기존 크리티컬 소리), 부처 = 바닥 금빛 충격파 + 근처 화면 흔들림 + "쿵+징"
    private void impactFxEntity(Entity victim) {
        if (!(this.level() instanceof ServerLevel level)) {
            return;
        }
        Vec3 vel = this.getDeltaMovement();
        Vec3 dir = vel.lengthSqr() < 1.0E-6 ? Vec3.ZERO : vel.normalize();
        if (this.getItem().is(ModItems.BULLET.get())) {
            Vec3 p = this.position();
            sendFx(new com.example.examplemod.network.FxS2CPacket(com.example.examplemod.network.FxS2CPacket.BULLET_HIT,
                    victim.getId(), p.x, p.y, p.z, dir.x, dir.y, dir.z, 0, 0));
            if (!this.isHeadshot(victim)) {
                level.playSound(null, p.x, p.y, p.z, com.example.examplemod.registry.ModSounds.BULLET_HIT.get(),
                        SoundSource.PLAYERS, 0.9F, 0.9F + this.random.nextFloat() * 0.2F);
            }
        } else if (this.getItem().is(ModItems.BUDDA.get())) {
            Vec3 flat = new Vec3(dir.x, 0, dir.z);
            flat = flat.lengthSqr() < 1.0E-6 ? new Vec3(0, 0, 1) : flat.normalize();
            sendFx(new com.example.examplemod.network.FxS2CPacket(com.example.examplemod.network.FxS2CPacket.BUDDHA,
                    victim.getId(), victim.getX(), victim.getY(), victim.getZ(), flat.x, 0, flat.z, 0, 0));
            level.playSound(null, victim.getX(), victim.getY() + 1.0, victim.getZ(),
                    com.example.examplemod.registry.ModSounds.BUDDHA_IMPACT.get(), SoundSource.PLAYERS, 2.5F, 1.0F);
        }
    }

    // 블록에 맞음: 총알 = 돌가루·불꽃 + 블록 맞는 소리, 부처 = 돌가루 + 벽면 고리 + "쿵+징" (벽에 남는 자국은 사용자 요청으로 없음)
    private void impactFxBlock(net.minecraft.world.phys.BlockHitResult hit) {
        if (!(this.level() instanceof ServerLevel level)) {
            return;
        }
        Vec3 p = hit.getLocation();
        net.minecraft.core.Vec3i n = hit.getDirection().getNormal();
        if (this.getItem().is(ModItems.BULLET.get())) {
            sendFx(new com.example.examplemod.network.FxS2CPacket(com.example.examplemod.network.FxS2CPacket.BULLET_HIT,
                    -1, p.x, p.y, p.z, n.getX(), n.getY(), n.getZ(), 0, 1));
            net.minecraft.world.level.block.state.BlockState state = level.getBlockState(hit.getBlockPos());
            net.minecraft.world.level.block.SoundType st = state.getSoundType(level, hit.getBlockPos(), this);
            level.playSound(null, p.x, p.y, p.z, st.getHitSound(), SoundSource.BLOCKS, 0.7F, st.getPitch() * 1.25F);
        } else if (this.getItem().is(ModItems.BUDDA.get())) {
            sendFx(new com.example.examplemod.network.FxS2CPacket(com.example.examplemod.network.FxS2CPacket.BUDDHA,
                    -1, p.x, p.y, p.z, n.getX(), n.getY(), n.getZ(), 60, 1));
            level.playSound(null, p.x, p.y, p.z, com.example.examplemod.registry.ModSounds.BUDDHA_IMPACT.get(),
                    SoundSource.PLAYERS, 2.5F, 1.0F);
        }
    }

    // 사거리·수명 끝 (부처만): 금가루로 흩어져 위로 올라감 + 작은 종소리
    private void fadeFx() {
        if (!this.getItem().is(ModItems.BUDDA.get()) || !(this.level() instanceof ServerLevel level)) {
            return;
        }
        sendFx(new com.example.examplemod.network.FxS2CPacket(com.example.examplemod.network.FxS2CPacket.BUDDHA,
                -1, this.getX(), this.getY(), this.getZ(), 0, 0, 0, 0, 2));
        level.playSound(null, this.getX(), this.getY(), this.getZ(),
                com.example.examplemod.registry.ModSounds.BUDDHA_FADE.get(), SoundSource.PLAYERS, 1.2F, 1.0F);
    }

    private void sendFx(com.example.examplemod.network.FxS2CPacket packet) {
        com.example.examplemod.network.ModMessages.sendToTracking(packet, this);
    }
    // ===== 판정 모양 (2026-11-21 "보이는 것과 판정 일치") =====
    // 예전: 월드축 상자 X×1·Z×1.8 + 아래로 0.5·남쪽으로 0.3 밀기 → 쏘는 방향마다 폭이 달랐고(부처 남북 2.5칸/동서 4.5칸),
    //       모델보다 아래에 있어서 머리 위로 지나가도 맞았음.
    // 지금: 모델이 그려지는 엔티티 위치를 중심으로 수평 반지름 R의 원기둥, 위아래 [lo, hi] — {R, lo, hi}
    private double[] hitShape() {
        if (this.getItem().is(ModItems.BUDDA.get())) {
            return new double[]{1.85, -1.25, 3.5};   // budda.json 바닥 표시 ×4 → 폭 3.75칸, 높이 중심 아래 1.25~위 3.5
        }
        if (this.getItem().is(ModItems.HAMMER_THROWN.get())) {
            return new double[]{0.6, -1.0, 1.0};     // 손잡이를 축으로 도는 망치 — 머리 위 1칸 넘게 지나가면 안 맞음
        }
        double s = this.entityData.get(DATA_HITBOX_SCALE);
        return new double[]{0.35 * s, -0.35 * s, 0.35 * s};   // 총알·단검·카드·깃털: 작은 모델 + 조금 넉넉하게
    }

    // 지난 위치→지금 위치 사이를 0.4칸 간격으로 훑으며 원기둥이 몸 상자에 닿는지
    private static boolean sweptTouches(AABB box, Vec3 from, Vec3 to, double[] shape) {
        double len = from.distanceTo(to);
        int steps = Math.max(1, (int) Math.ceil(len / 0.4));
        for (int i = 0; i <= steps; i++) {
            Vec3 c = from.lerp(to, (double) i / steps);
            double dx = Math.max(Math.max(box.minX - c.x, 0), c.x - box.maxX);
            double dz = Math.max(Math.max(box.minZ - c.z, 0), c.z - box.maxZ);
            if (dx * dx + dz * dz <= shape[0] * shape[0] && box.maxY >= c.y + shape[1] && box.minY <= c.y + shape[2]) {
                return true;
            }
        }
        return false;
    }

    // 엔티티 상자도 같은 모양(을 감싸는 상자)으로 — 화면 밖 판정(그리기 생략)·주인 몸에서 빠져나갔는지 판단이 모델과 맞게
    @Override
    protected AABB makeBoundingBox() {
        double[] s = this.hitShape();
        return new AABB(this.getX() - s[0], this.getY() + s[1], this.getZ() - s[0],
                this.getX() + s[0], this.getY() + s[2], this.getZ() + s[0]);
    }

    // 같은 팀(스코어보드)은 명중 대상에서 제외 — 아군은 투사체가 그냥 통과 (스턴·표식·데미지 전부 안 붙음)
    @Override
    protected boolean canHitEntity(Entity entity) {
        if (this.getOwner() != null && entity.isAlliedTo(this.getOwner())) {
            return false;
        }
        return super.canHitEntity(entity);
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        if (!level().isClientSide) {
            this.recordDojukMark(result.getEntity());
            if (result.getEntity() instanceof LivingEntity) {
                this.impactFxEntity(result.getEntity());
            }
            boolean ultDamage = this.sourceSlot == SkillType.ULTIMATE;   // 궁극기 투사체는 시전자 게이지 충전 없음
            if (ultDamage) {
                com.example.examplemod.combat.UltimateGaugeEvents.setUltimateDamage(true);
            }
            // 데미지 0짜리 연출용 투사체(손오공 여의봉 등)는 타격 처리 자체를 건너뜀 (무적틱·경직도 없음)
            if (this.damage > 0) {
                float dealt = this.applyHeadshot(result.getEntity());
                // 팝업 색상용 헤드샷 플래그 (숫자 자체는 FloatingDamageNumbers가 전 피해 공통으로 띄움)
                com.example.examplemod.combat.FloatingDamageNumbers.bulletHeadshot =
                        this.getItem().is(ModItems.BULLET.get()) && this.isHeadshot(result.getEntity());
                result.getEntity().hurt(damageSources().thrown(this, getOwner()), dealt);
                com.example.examplemod.combat.FloatingDamageNumbers.bulletHeadshot = false;
            }
            if (ultDamage) {
                com.example.examplemod.combat.UltimateGaugeEvents.setUltimateDamage(false);
            }
            this.recordGamblerCard(result.getEntity());   // 총알 데미지가 들어간 뒤 누적/폭발 판정
            this.recordHammerStun(result.getEntity());
            this.recordPhoenixBurn(result.getEntity());
        }
    }

    @Override
    protected void onHit(HitResult result) {
        super.onHit(result);
        if (!level().isClientSide) {
            if (result.getType() == HitResult.Type.BLOCK && result instanceof net.minecraft.world.phys.BlockHitResult blockHit) {
                this.impactFxBlock(blockHit);   // 탄흔·손바닥 자국
            }
            discard();   // 부딪히면 사라짐
        }
    }
}
