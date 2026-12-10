package com.xinantown.dragon.scanner;

import com.xinantown.dragon.*;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.entity.ItemFrame;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EggScannerTest {
    private final DragonEggTracker tracker = mock(DragonEggTracker.class);
    private final EggScanner scanner = new EggScanner(tracker, Logger.getAnonymousLogger());
    private final UUID id = new UUID(0, 17);
    private MockedStatic<Bukkit> bukkit;

    @BeforeEach void setUp() {
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(Bukkit::getWorlds).thenReturn(List.of());
        when(tracker.isTracked()).thenReturn(true);
    }

    @AfterEach void tearDown() {
        bukkit.close();
    }

    private void tracked(EggLocation location) {
        when(tracker.getCurrent()).thenReturn(location);
    }

    private void assertNoReconciliation() {
        verify(tracker, never()).clear();
        verify(tracker, never()).set(any());
        bukkit.verify(Bukkit::getWorlds, never());
    }

    @Test void offlineOwnerIsRecheckedAfterLogin() {
        tracked(new PlayerInventoryLocation(id));
        var reporter = mock(CommandSender.class);
        scanner.scanNow(reporter);
        verify(reporter).sendMessage(contains("保留原记录"));
        assertNoReconciliation();

        var owner = mock(Player.class);
        var inventory = mock(PlayerInventory.class);
        bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(owner);
        when(owner.isOnline()).thenReturn(true);
        when(owner.getInventory()).thenReturn(inventory);
        when(inventory.contains(Material.DRAGON_EGG)).thenReturn(true);
        scanner.scanNow(reporter);
        verify(reporter).sendMessage(contains("仍在追踪位置"));
        assertNoReconciliation();
    }

    @Test void missingWorldDefersRecordedBlock() {
        tracked(new BlockLocation("world", -1, 64, 17));
        scanner.run();
        assertNoReconciliation();
    }

    @Test void unloadedChunkIsNotReadOrForceLoaded() {
        var world = mock(World.class);
        bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
        tracked(new BlockLocation("world", -1, 64, 17));
        scanner.run();
        tracked(new ContainerLocation("world", -1, 64, 17, "CHEST"));
        scanner.run();
        verify(world, times(2)).isChunkLoaded(-1, 1);
        verify(world, never()).getBlockAt(anyInt(), anyInt(), anyInt());
        assertNoReconciliation();
    }

    @Test void unobservableEntityDoesNotUseHistoricalCoordinatesAsProofOfLoss() {
        tracked(new ItemEntityLocation("world", 0, 64, 0, id));
        scanner.run();
        tracked(new ItemFrameLocation("world", 0, 64, 0, id));
        scanner.run();
        assertNoReconciliation();
    }

    @Test void legacyFrameCanStillBeConfirmedWithoutTreatingAnEmptyAreaAsLoss() {
        var world = mock(World.class);
        var frame = mock(ItemFrame.class);
        var egg = mock(ItemStack.class);
        var reporter = mock(CommandSender.class);
        tracked(new ItemFrameLocation("world", 10, 64, 10, null));
        bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        when(frame.getItem()).thenReturn(egg);
        when(egg.getType()).thenReturn(Material.DRAGON_EGG);
        when(world.getNearbyEntities(any(), eq(2d), eq(2d), eq(2d)))
                .thenReturn(List.of(frame)).thenReturn(List.of());
        scanner.scanNow(reporter);
        verify(reporter).sendMessage(contains("仍在追踪位置"));
        scanner.scanNow(reporter);
        verify(reporter).sendMessage(contains("保留原记录"));
        assertNoReconciliation();
    }

    @Test void lookupErrorKeepsTracking() {
        tracked(new PlayerInventoryLocation(id));
        bukkit.when(() -> Bukkit.getPlayer(id)).thenThrow(new IllegalStateException("temporarily unavailable"));
        scanner.run();
        assertNoReconciliation();
    }

    @Test void observableEmptyInventoryStillTriggersNormalSearch() {
        tracked(new PlayerInventoryLocation(id));
        var owner = mock(Player.class);
        bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(owner);
        when(owner.isOnline()).thenReturn(true);
        var inventory = mock(PlayerInventory.class);
        when(owner.getInventory()).thenReturn(inventory);
        scanner.run();
        bukkit.verify(Bukkit::getWorlds);
        verify(tracker).clear();
    }
}
