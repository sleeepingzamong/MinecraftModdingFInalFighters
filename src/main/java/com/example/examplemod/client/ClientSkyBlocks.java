package com.example.examplemod.client;

import net.minecraft.core.BlockPos;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

// 클라이언트가 기억하는 "로드된 하늘 블록 위치" (SkyBlockEntity가 등록/해제)
public class ClientSkyBlocks {

    private static final Set<BlockPos> POSITIONS = ConcurrentHashMap.newKeySet();
    // 목록이 바뀔 때마다 올라가는 번호 — 렌더 쪽이 이 번호가 바뀌었을 때만 가림막을 다시 만듦 (2026-11-29 최적화)
    private static final AtomicInteger VERSION = new AtomicInteger();

    public static void add(BlockPos pos) {
        if (POSITIONS.add(pos.immutable())) {
            VERSION.incrementAndGet();
        }
    }

    public static void remove(BlockPos pos) {
        if (POSITIONS.remove(pos)) {
            VERSION.incrementAndGet();
        }
    }

    public static Set<BlockPos> all() {
        return POSITIONS;
    }

    public static int version() {
        return VERSION.get();
    }

    public static void clearAll() {
        POSITIONS.clear();
        VERSION.incrementAndGet();
    }
}
