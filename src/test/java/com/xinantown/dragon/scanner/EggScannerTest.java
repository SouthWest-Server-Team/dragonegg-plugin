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
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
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

    @Test void offlineScanPreservesTheActualFileAndOwnerAcrossReload(@TempDir Path dir) throws Exception {
        var plugin = mock(DragonEggGuard.class);
        when(plugin.getDataFolder()).thenReturn(dir.toFile());
        var writer = new DragonEggTracker(plugin);
        var expected = new PlayerInventoryLocation(id);
        writer.set(expected);
        var file = dir.resolve("data.yml");
        byte[] before = Files.readAllBytes(file);
        new EggScanner(writer, Logger.getAnonymousLogger()).run();
        assertArrayEquals(before, Files.readAllBytes(file));
        var reader = new DragonEggTracker(plugin);
        reader.load();
        assertEquals(expected, reader.getCurrent());
    }

    @Test void legacyLocationsWithoutUuidSurviveRoundTripAndUnloadedScan(@TempDir Path dir) throws Exception {
        var plugin = mock(DragonEggGuard.class);
        when(plugin.getDataFolder()).thenReturn(dir.toFile());
        for (var type : List.of("ITEM_FRAME", "ITEM_ENTITY")) {
            Files.writeString(dir.resolve("data.yml"), "egg:\n  type: " + type + "\n  world: test\n  x: 2\n  y: 64\n  z: 4\n");
            var writer = new DragonEggTracker(plugin);
            writer.load();
            EggLocation expected = type.equals("ITEM_FRAME") ? new ItemFrameLocation("test", 2, 64, 4, null)
                    : new ItemEntityLocation("test", 2, 64, 4, null);
            assertEquals(expected, writer.getCurrent());
            new EggScanner(writer, Logger.getAnonymousLogger()).run();
            writer.save();
            var reader = new DragonEggTracker(plugin);
            reader.load();
            assertEquals(expected, reader.getCurrent());
        }
    }

    @Test void eggInOffhandIsPresentAndCursorInTransitDoesNotClearOwner() {
        var owner = mock(Player.class);
        var inventory = mock(PlayerInventory.class);
        var egg = mock(ItemStack.class);
        var air = mock(ItemStack.class);
        var reporter = mock(CommandSender.class);
        tracked(new PlayerInventoryLocation(id));
        bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(owner);
        when(owner.isOnline()).thenReturn(true);
        when(owner.getInventory()).thenReturn(inventory);
        when(egg.getType()).thenReturn(Material.DRAGON_EGG);
        when(air.getType()).thenReturn(Material.AIR);
        when(inventory.getItemInOffHand()).thenReturn(egg, air);
        scanner.scanNow(reporter);
        verify(reporter).sendMessage(contains("仍在追踪位置"));
        when(owner.getItemOnCursor()).thenReturn(egg);
        scanner.scanNow(reporter);
        verify(reporter).sendMessage(contains("保留原记录"));
        assertNoReconciliation();
    }

    @Test void fullScanLeavesTheOldRecordUntilAnEggOnTheCursorReachesAnOffhand() {
        var previous = mock(Player.class);
        var previousBag = mock(PlayerInventory.class);
        var recipient = mock(Player.class);
        var bag = mock(PlayerInventory.class);
        var egg = mock(ItemStack.class);
        var nextId = new UUID(0, 18);
        tracked(new PlayerInventoryLocation(id));
        bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(previous);
        bukkit.when(Bukkit::getOnlinePlayers).thenReturn(List.of(previous, recipient));
        when(previous.isOnline()).thenReturn(true);
        when(previous.getInventory()).thenReturn(previousBag);
        when(previousBag.getContents()).thenReturn(new ItemStack[0]);
        when(recipient.getUniqueId()).thenReturn(nextId);
        when(recipient.getInventory()).thenReturn(bag);
        when(egg.getType()).thenReturn(Material.DRAGON_EGG);
        when(recipient.getItemOnCursor()).thenReturn(egg);
        when(bag.getContents()).thenReturn(new ItemStack[0]);
        scanner.run();
        verify(tracker, never()).clear();
        verify(tracker, never()).set(any());

        ItemStack[] contents = new ItemStack[41];
        contents[40] = egg;
        when(recipient.getItemOnCursor()).thenReturn(null);
        when(bag.getContents()).thenReturn(contents);
        scanner.run();
        verify(tracker).set(new PlayerInventoryLocation(nextId));
        verify(tracker, never()).clear();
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
