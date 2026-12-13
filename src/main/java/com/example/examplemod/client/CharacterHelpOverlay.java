package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.combat.CharacterStats;
import com.example.examplemod.combat.CharacterType;
import com.example.examplemod.combat.SkillType;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// [`] 키를 누르는 동안 지금 캐릭터 설명 창 (2026-11-21, 오버워치 영웅 정보처럼)
// 남색 반투명 바탕(40%) + 캐릭터 색 윗줄·테두리. 초상화·이름·체력·스태미나·무기 → 평타·패시브·Z·X·궁 줄
// (아이콘 + 키 + 이름 + 쿨타임 + 설명). 설명 글은 CharacterHelp, 체력·스태미나·쿨타임은 CharacterStats에서 자동
public final class CharacterHelpOverlay {

    // 폭 360 (GUI 크기 4 + 1080p면 화면 폭 480) — 설명이 대부분 1~2줄에 들어가게
    private static final int PANEL_W = 360, PAD = 8, ICON = 24, TEXT_X = 54, ROW_GAP = 3, HEADER_H = 44;
    private static final int BG = 0x660C121E;          // 남색 바탕, 불투명도 40% (사용자 결정)
    // 2026-11-21 "글씨를 읽기 어려워" → 설명 글씨를 더 하얗게, 줄 간격 +1, 글씨 부분에만 옅은 어두운 받침 (바탕 40%는 그대로)
    private static final int TEXT = 0xFFFFFF, DESC = 0xE8EEF6, DIM = 0xB8C8DA, FOOT = 0x9AA8B8;
    private static final int LINE_H = 11;              // 설명 줄 간격 (한글 8칸 + 그림자 + 여백 2)
    private static final int TEXT_BACK = 0x40000000;   // 줄마다 글씨 뒤에 까는 받침 (검정 25%)

    private CharacterHelpOverlay() {
    }

    public static final IGuiOverlay OVERLAY = (gui, g, partialTick, width, height) -> {
        if (!isShowing()) {
            return;
        }
        // 맨 앞 깊이에 그림 (2026-11-21: 채팅은 깊이 50, 스태미나·궁 바는 250에 그려져서 나중에 그려도 도움말을 가렸음)
        g.pose().pushPose();
        g.pose().translate(0, 0, 600);
        render(g, Minecraft.getInstance().font, character(), width, height);
        g.pose().popPose();
    };

    // 지금 도움말이 떠 있는지 (키를 누르고 있고, 다른 화면이 안 열려 있고, F1로 HUD를 숨기지 않았을 때)
    public static boolean isShowing() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.screen == null && !mc.options.hideGui && ModKeyMappings.CHARACTER_HELP_KEY.isDown();
    }

    // 도움말을 보는 동안 채팅과 스태미나·궁극기 바(전투 HUD)는 잠깐 숨김 — 반투명 창 뒤로 비쳐 글씨를 방해하지 않게
    @net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = net.minecraftforge.api.distmarker.Dist.CLIENT)
    public static class HideBehind {
        private static final ResourceLocation COMBAT_HUD = new ResourceLocation(ExampleMod.MODID, "combat_hud");

        @net.minecraftforge.eventbus.api.SubscribeEvent
        public static void onOverlayPre(net.minecraftforge.client.event.RenderGuiOverlayEvent.Pre event) {
            if (!isShowing()) {
                return;
            }
            ResourceLocation id = event.getOverlay().id();
            if (id.equals(net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.CHAT_PANEL.id()) || id.equals(COMBAT_HUD)) {
                event.setCanceled(true);
            }
        }
    }

    private static CharacterType character() {
        try {
            return CharacterType.valueOf(ClientCombatData.getCharacter());
        } catch (IllegalArgumentException e) {
            return CharacterType.NONE;
        }
    }

    // 한 줄 (아이콘·배지·이름·오른쪽 글·설명 줄들)
    // custom: 따로 그리는 아이콘 (맵 안내용, null이면 icon → item → ★ 순서)
    private record Row(ResourceLocation icon, ItemStack item, String badge, String name, String right,
                       List<FormattedCharSequence> desc, @javax.annotation.Nullable MapHelp.Icon custom) {
        Row(ResourceLocation icon, ItemStack item, String badge, String name, String right, List<FormattedCharSequence> desc) {
            this(icon, item, badge, name, right, desc, null);
        }

        int height() {
            return Math.max(ICON + 4, 14 + desc.size() * LINE_H);
        }
    }

    private static void render(GuiGraphics g, Font font, CharacterType type, int width, int height) {
        int pw = Math.min(PANEL_W, width - 16);
        String footer = "[" + keyName(ModKeyMappings.CHARACTER_HELP_KEY) + "] 키를 떼면 닫혀요";
        CharacterHelp.Info info = CharacterHelp.get(type);
        if (info == null) {   // 캐릭터를 아직 안 고름 → 맵이 정해져 있으면 맵 안내, 아니면 한 줄 알림
            MapHelp.Info map = MapHelp.get(ClientMapData.get());
            if (map != null) {
                renderMap(g, font, map, pw, footer, width, height);
                return;
            }
            String msg = "아직 캐릭터를 고르지 않았어요";
            int w = Math.max(font.width(msg), font.width(footer)) + PAD * 2;
            int x = (width - w) / 2, y = height / 2 - 30;
            g.fill(x, y, x + w, y + 34, BG);
            g.drawString(font, msg, x + PAD, y + 8, TEXT, true);
            g.drawString(font, footer, x + PAD, y + 21, FOOT, true);
            return;
        }

        // ----- 줄 만들기 (높이 계산용으로 먼저) -----
        int descW = pw - TEXT_X - PAD;
        List<Row> rows = new ArrayList<>();
        rows.add(new Row(null, new ItemStack(info.weapon().get()), "평타", info.weaponName(), info.basicRight(),
                wrap(font, info.basicDesc(), descW)));
        for (CharacterHelp.Skill p : info.passives()) {
            rows.add(new Row(null, ItemStack.EMPTY, "패시브", p.name(), "", wrap(font, p.desc(), descW)));
        }
        String id = type.name().toLowerCase(Locale.ROOT);
        rows.add(skillRow(font, id + "_z", keyName(ModKeyMappings.SKILL_1_KEY), info.z(),
                cooldown(type, SkillType.SKILL_1, info.z()), descW));
        rows.add(skillRow(font, id + "_x", keyName(ModKeyMappings.SKILL_2_KEY), info.x(),
                cooldown(type, SkillType.SKILL_2, info.x()), descW));
        rows.add(skillRow(font, id + "_ult", keyName(ModKeyMappings.ULTIMATE_KEY), info.ult(),
                info.ult().cooldown() != null ? info.ult().cooldown() : "궁극기 게이지", descW));

        String stats = "체력 " + fmt(CharacterStats.getMaxHealth(type)) + "  ·  스태미나 " + CharacterStats.getMaxStamina(type)
                + "  ·  무기: " + info.weaponName();
        ResourceLocation portrait = new ResourceLocation(ExampleMod.MODID, "textures/gui/select/portrait_" + id + ".png");
        int charColor = info.color();
        drawPanel(g, font, width, height, pw, charColor, rows, footer, (px, py) -> {
            // 머리: 초상화 + 이름 + 체력·스태미나·무기
            g.blit(portrait, px + PAD + 1, py + 7, 0, 0, 32, 32, 32, 32);
            g.renderOutline(px + PAD, py + 6, 34, 34, 0xA0000000 | charColor);
            drawTitle(g, font, type.getDisplayName(), px + 50, py + 8);
            g.drawString(font, stats, px + 50, py + 30, DESC, true);
        });
    }

    // 맵 안내 (캐릭터를 안 골랐을 때): 머리에 맵 이름, 아래에 기믹 줄들 — 캐릭터 도움말과 같은 틀
    private static void renderMap(GuiGraphics g, Font font, MapHelp.Info map, int pw, String footer, int width, int height) {
        int descW = pw - TEXT_X - PAD;
        List<Row> rows = new ArrayList<>();
        for (MapHelp.Entry e : map.entries()) {
            rows.add(new Row(null, ItemStack.EMPTY, "", e.name(), "", wrap(font, e.desc(), descW), e.icon()));
        }
        drawPanel(g, font, width, height, pw, map.color(), rows, footer, (px, py) -> {
            g.fill(px + PAD + 1, py + 7, px + PAD + 33, py + 39, 0x50000000);
            g.renderOutline(px + PAD, py + 6, 34, 34, 0xA0000000 | map.color());
            g.pose().pushPose();   // 맵 아이콘 (아이템 그림 2배)
            g.pose().translate(px + PAD + 1, py + 7, 0);
            g.pose().scale(2F, 2F, 1F);
            g.renderItem(new ItemStack(map.icon()), 0, 0);
            g.pose().popPose();
            drawTitle(g, font, map.name(), px + 50, py + 8);
            g.drawString(font, "맵 안내  ·  캐릭터를 고르면 캐릭터 도움말로 바뀌어요", px + 50, py + 30, DESC, true);
        });
    }

    // 머리 부분 그리기 (창 왼쪽 위 좌표를 받아서)
    private interface Header {
        void draw(int px, int py);
    }

    private static void drawTitle(GuiGraphics g, Font font, String title, int x, int y) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(2F, 2F, 1F);
        g.drawString(font, title, 0, 0, TEXT, true);
        g.pose().popPose();
    }

    // 창 틀(바탕·테두리·머리·줄들·아랫글) — 캐릭터 도움말과 맵 안내가 같이 씀
    private static void drawPanel(GuiGraphics g, Font font, int width, int height, int pw, int color,
                                  List<Row> rows, String footer, Header header) {
        int headerH = HEADER_H, footerH = 14;
        int bodyH = 0;
        for (Row r : rows) {
            bodyH += r.height() + ROW_GAP;
        }
        int ph = headerH + 6 + bodyH + footerH;
        int px = (width - pw) / 2;
        int py = Math.max(4, (height - ph) / 2 - 6);

        // 화면보다 길면(GUI 크기가 크거나 창이 작을 때) 화면 가운데를 기준으로 통째로 줄여서 맞춤.
        // 글자 한 칸이 화면 픽셀 정수 배가 되는 배율로만 줄임 (예: GUI 4배 → 0.75 = 3배) — 소수 배율은 글씨가 뭉개짐
        float fit = Math.min(1F, (height - 8F) / ph);
        if (fit < 1F) {
            double gs = net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale();
            float crisp = (float) (Math.floor(fit * gs) / gs);
            fit = crisp > 0.4F ? crisp : fit;
        }
        g.pose().pushPose();
        if (fit < 1F) {
            g.pose().translate(width / 2F, height / 2F, 0);
            g.pose().scale(fit, fit, 1F);
            g.pose().translate(-width / 2F, -height / 2F, 0);
            py = (height - ph) / 2;
        }

        RenderSystem.enableBlend();
        // ----- 바탕·테두리 -----
        g.fill(px, py, px + pw, py + ph, BG);
        g.fill(px, py, px + pw, py + 2, 0xC8000000 | color);
        g.renderOutline(px, py, pw, ph, 0x5A000000 | color);

        // ----- 머리 -----
        header.draw(px, py);
        g.fill(px + PAD, py + headerH, px + pw - PAD, py + headerH + 1, 0x28FFFFFF);

        // ----- 줄들 -----
        int y = py + headerH + 6;
        for (Row r : rows) {
            // 글씨 뒤 옅은 받침 (밝은 하늘·풀밭 위에서도 글씨가 또렷하게)
            g.fill(px + 37, y - 1, px + pw - PAD + 2, y + r.height() - 2, TEXT_BACK);
            int ix = px + PAD + 2;
            g.fill(ix - 1, y - 1, ix + ICON + 1, y + ICON + 1, 0x50000000);
            g.renderOutline(ix - 1, y - 1, ICON + 2, ICON + 2, 0x32FFFFFF);
            if (r.custom() != null) {
                r.custom().draw(g, ix, y);
            } else if (r.icon() != null) {
                g.blit(r.icon(), ix, y, ICON, ICON, 0, 0, 128, 128, 128, 128);
            } else if (!r.item().isEmpty()) {
                g.renderItem(r.item(), ix + 4, y + 4);
            } else {   // 패시브: 아이콘 대신 별 표시
                g.drawString(font, "★", ix + 8, y + 8, 0xFF000000 | color, true);
            }
            int nx = px + 40;   // 배지(키·평타·패시브)가 없는 줄(맵 안내)은 이름이 바로 옴
            if (!r.badge().isEmpty()) {
                int bx = px + 40;
                int bw = Math.max(11, font.width(r.badge()) + 4);
                g.fill(bx, y + 1, bx + bw, y + 12, 0x96000000);
                g.renderOutline(bx, y + 1, bw, 11, 0x8CFFFFFF);
                g.drawString(font, r.badge(), bx + (bw - font.width(r.badge())) / 2 + 1, y + 3, TEXT, true);
                nx = Math.max(px + TEXT_X, bx + bw + 4);
            }
            g.drawString(font, r.name(), nx, y + 3, TEXT, true);
            if (!r.right().isEmpty()) {
                g.drawString(font, r.right(), px + pw - PAD - font.width(r.right()), y + 3, DIM, true);
            }
            int ly = y + 16;
            for (FormattedCharSequence line : r.desc()) {
                g.drawString(font, line, px + TEXT_X, ly, DESC, true);
                ly += LINE_H;
            }
            y += r.height() + ROW_GAP;
        }
        g.drawString(font, footer, px + pw - PAD - font.width(footer), py + ph - 11, FOOT, true);
        g.pose().popPose();
    }

    private static Row skillRow(Font font, String iconName, String key, CharacterHelp.Skill s, String right, int descW) {
        ResourceLocation icon = new ResourceLocation(ExampleMod.MODID, "textures/gui/skill/" + iconName + ".png");
        return new Row(icon, ItemStack.EMPTY, key, s.name(), right, wrap(font, s.desc(), descW));
    }

    // 쿨타임 글: 도움말에 따로 적혀 있으면 그걸, 아니면 CharacterStats 값(틱 → 초)
    private static String cooldown(CharacterType type, SkillType slot, CharacterHelp.Skill s) {
        if (s.cooldown() != null) {
            return s.cooldown();
        }
        int ticks = CharacterStats.getSkillCooldown(type, slot);
        return ticks <= 0 ? "" : "쿨 " + fmt(ticks / 20.0) + "초";
    }

    private static String fmt(double v) {
        return v == Math.floor(v) ? String.valueOf((int) v) : String.format(Locale.ROOT, "%.2f", v).replaceAll("0+$", "");
    }

    private static String keyName(net.minecraft.client.KeyMapping key) {
        return key.getTranslatedKeyMessage().getString().toUpperCase(Locale.ROOT);
    }

    private static List<FormattedCharSequence> wrap(Font font, String text, int w) {
        return text == null || text.isEmpty() ? List.of() : font.split(FormattedText.of(text), w);
    }
}
