package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;
import java.util.List;

// [`] 도움말 — 캐릭터를 아직 안 골랐을 때 보여 주는 "맵 안내" 글 (2026-12-13)
// 맵 번호는 맵 쪽 명령어가 쓰는 스코어보드 값(score map map): 1 신전 / 2 지옥 / 3 설원 / 4 콜로세움
// (서버가 MapHelpSync로 읽어 MapS2CPacket으로 알려 줌 → ClientMapData)
// 맵 기믹을 바꾸면 여기 글도 같이 고칠 것
public final class MapHelp {

    // 줄 아이콘 그리기 — (x, y)는 24x24 아이콘 칸의 왼쪽 위
    public interface Icon {
        void draw(GuiGraphics g, int x, int y);
    }

    public record Entry(Icon icon, String name, String desc) {
    }

    public record Info(int color, Item icon, String name, List<Entry> entries) {
    }

    private static final Info TEMPLE = new Info(0xF0C850, Items.BEACON, "신전", List.of(
            new Entry(texture("blessing_icon"), "가호", "30초마다 신전 한가운데에 가호가 생겨요 · 얻으면 보호막이 생겨요"),
            new Entry(item(Items.WHITE_BANNER), "점령지", "점령지를 차지하면 가호 효과가 더 강해져요")));

    private static final Info HELL = new Info(0xE0522E, Items.NETHERRACK, "지옥", List.of(
            new Entry(MapHelp::jumpPad, "점프대", "맵 곳곳에 점프대가 놓여 있어요"),
            new Entry(item(Items.GOLDEN_APPLE), "요새 상자", "위쪽 요새의 상자 2개에 각각 황금 사과가 들어 있어요"),
            new Entry(item(Items.NETHER_BRICKS), "요새 다리", "다리에 여러 명이 올라가면 무너져요")));

    private static final Info SNOW = new Info(0x9AD8F0, Items.SNOW_BLOCK, "설원", List.of(
            new Entry(item(Items.CHEST), "상자", "맵 곳곳의 상자에 아이템이 무작위로 들어 있어요"),
            new Entry(MapHelp::snowLoot, "나오는 아이템", "황금 사과 · 밀치기 검 · 스턴 눈덩이 · 저항 물약")));

    private static final Info COLOSSEUM = new Info(0xD8B070, Items.IRON_SWORD, "콜로세움", List.of(
            new Entry(item(Items.IRON_SWORD), "기믹 없음", "그저 싸우십시오")));

    private MapHelp() {
    }

    // ===== 아이콘 종류 =====

    // 아이템 하나 (칸 가운데, 16칸 크기)
    private static Icon item(Item item) {
        ItemStack stack = new ItemStack(item);
        return (g, x, y) -> g.renderItem(stack, x + 4, y + 4);
    }

    // 그림 파일 (textures/gui/<이름>.png, 128x128) — 칸을 꽉 채움
    private static Icon texture(String name) {
        ResourceLocation tex = new ResourceLocation(ExampleMod.MODID, "textures/gui/" + name + ".png");
        return (g, x, y) -> g.blit(tex, x, y, 24, 24, 0, 0, 128, 128, 128, 128);
    }

    // 점프대: 슬라임 블록 위에 보라색 양탄자를 깐 모습
    //  아이템 그림에서 블록 한 칸 높이는 화면으로 8.66칸(= 16 x 0.625 x cos30°) → 양탄자를 그만큼 올려서 윗면에 얹음
    private static final ItemStack SLIME = new ItemStack(Items.SLIME_BLOCK);
    private static final ItemStack PURPLE_CARPET = new ItemStack(Items.PURPLE_CARPET);

    private static void jumpPad(GuiGraphics g, int x, int y) {
        g.renderItem(SLIME, x + 4, y + 5);
        g.pose().pushPose();
        g.pose().translate(0F, -8.66F, 24F);   // 위로 한 칸 + 슬라임 블록보다 앞에 그려지게
        g.renderItem(PURPLE_CARPET, x + 4, y + 5);
        g.pose().popPose();
    }

    // 설원 상자에서 나오는 아이템 4개를 옆으로 조금씩 겹쳐서 (황금 사과 · 나무 검 · 눈덩이 · 저항 물약)
    //  칸 폭 24에 맞추려고 아이템을 10칸 크기로 줄이고 4.67칸씩 옆으로 밀어 놓음 (오른쪽 것이 위에 옴)
    private static final ItemStack[] SNOW_LOOT = {
            new ItemStack(Items.GOLDEN_APPLE), new ItemStack(Items.WOODEN_SWORD),
            new ItemStack(Items.SNOWBALL), resistancePotion()};

    private static ItemStack resistancePotion() {
        ItemStack potion = new ItemStack(Items.POTION);
        potion.getOrCreateTag().putInt("CustomPotionColor", 0x99453A);   // 저항 효과 색 (바닐라엔 저항만 든 물약이 없어 색만 입힘)
        return potion;
    }

    private static void snowLoot(GuiGraphics g, int x, int y) {
        float size = 10F, step = (24F - size) / (SNOW_LOOT.length - 1);
        for (int i = 0; i < SNOW_LOOT.length; i++) {
            g.pose().pushPose();
            g.pose().translate(x + step * i, y + (24F - size) / 2F, i * 20F);
            g.pose().scale(size / 16F, size / 16F, 1F);
            g.renderItem(SNOW_LOOT[i], 0, 0);
            g.pose().popPose();
        }
    }

    @Nullable
    public static Info get(int map) {
        return switch (map) {
            case 1 -> TEMPLE;
            case 2 -> HELL;
            case 3 -> SNOW;
            case 4 -> COLOSSEUM;
            default -> null;   // 맵이 안 정해졌으면 안내 없음
        };
    }
}
