package com.xinantown.dragon.listener;

import com.xinantown.dragon.ContainerLocation;
import com.xinantown.dragon.DragonEggGuard;
import com.xinantown.dragon.DragonEggTracker;
import com.xinantown.dragon.PlayerInventoryLocation;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.data.type.Chest;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.mockito.Mockito.*;

class DragonEggInventoryHandoffTest {
    private final DragonEggTracker tracker = mock(DragonEggTracker.class);
    private final DragonEggListener listener = new DragonEggListener(tracker, Logger.getAnonymousLogger());
    private final InventoryView view = mock(InventoryView.class);
    private final Inventory top = mock(Inventory.class);
    private final Container chest = mock(Container.class);
    private final Player player = mock(Player.class);
    private final PlayerInventory bag = mock(PlayerInventory.class);
    private final ItemStack egg = mock(ItemStack.class);
    private final UUID id = new UUID(0, 93);
    private final ContainerLocation source = new ContainerLocation("test", 0, 0, 0, "CHEST");
    private final BukkitScheduler scheduler = mock(BukkitScheduler.class);
    private final DragonEggGuard plugin = mock(DragonEggGuard.class);
    // Exactly one inert token; this is a snapshot of which holder the fixture can observe.
    private enum At { CONTAINER, PLAYER, OFFHAND, CURSOR, UNOBSERVED }
    private At at = At.CONTAINER;
    private MockedStatic<Bukkit> bukkit;
    private MockedStatic<JavaPlugin> plugins;

    @BeforeEach void openRecordedContainer() {
        bukkit = mockStatic(Bukkit.class);
        plugins = mockStatic(JavaPlugin.class);
        bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
        plugins.when(() -> JavaPlugin.getPlugin(DragonEggGuard.class)).thenReturn(plugin);
        when(chest.isPlaced()).thenReturn(true);
        var world = mock(World.class);
        when(chest.getWorld()).thenReturn(world);
        when(world.getName()).thenReturn("test");
        bukkit.when(() -> Bukkit.getWorld("test")).thenReturn(world);
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        var block = mock(Block.class);
        when(world.getBlockAt(0, 0, 0)).thenReturn(block);
        when(block.getState()).thenReturn(chest);
        when(chest.getInventory()).thenReturn(top);
        when(chest.getType()).thenReturn(Material.CHEST);
        when(view.getTopInventory()).thenReturn(top);
        when(view.getBottomInventory()).thenReturn(bag);
        when(view.getPlayer()).thenReturn(player);
        when(top.getHolder()).thenReturn(chest);
        when(top.getSize()).thenReturn(27);
        when(top.getContents()).thenAnswer(call -> at == At.CONTAINER ? new ItemStack[]{egg} : new ItemStack[0]);
        when(top.contains(Material.DRAGON_EGG)).thenAnswer(call -> at == At.CONTAINER);
        when(bag.contains(Material.DRAGON_EGG)).thenAnswer(call -> at == At.PLAYER);
        when(bag.getHolder()).thenReturn(player);
        when(player.getInventory()).thenReturn(bag);
        when(player.isOnline()).thenReturn(true);
        when(player.isConnected()).thenReturn(true);
        when(player.getUniqueId()).thenReturn(id);
        when(egg.getType()).thenReturn(Material.DRAGON_EGG);
        when(tracker.getCurrent()).thenReturn(source);
    }

    @AfterEach void closeMocks() {
        plugins.close();
        bukkit.close();
    }

    // Enter through the real click/drag handlers and run any deferred observation.
    private void click(InventoryAction action, int rawSlot, boolean onCursor) {
        var event = mock(InventoryClickEvent.class);
        when(event.getView()).thenReturn(view);
        when(event.getInventory()).thenReturn(top);
        when(event.getWhoClicked()).thenReturn(player);
        when(event.getRawSlot()).thenReturn(rawSlot);
        when(event.getAction()).thenReturn(action);
        when(event.getHotbarButton()).thenReturn(action == InventoryAction.HOTBAR_SWAP ? 0 : -1);
        if (onCursor) when(event.getCursor()).thenReturn(egg);
        else when(event.getCurrentItem()).thenReturn(egg);
        listener.onInventoryClick(event);
    }

    private void drag() {
        var event = mock(InventoryDragEvent.class);
        when(event.getView()).thenReturn(view);
        when(event.getInventory()).thenReturn(top);
        when(event.getNewItems()).thenReturn(Map.of(28, egg));
        listener.onInventoryDrag(event);
    }

    private void tickWith(At observed) {
        verify(tracker, never()).set(any());
        at = observed;
        var tick = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler, atMostOnce()).runTask(eq(plugin), tick.capture());
        for (var callback : tick.getAllValues()) callback.run();
    }

    private void unchanged() {
        verify(tracker, never()).set(any());
        verify(tracker, never()).clear();
    }

    @ParameterizedTest @EnumSource(value = InventoryAction.class, names = {"MOVE_TO_OTHER_INVENTORY", "HOTBAR_SWAP"})
    void followsDirectWithdrawalOnlyAfterTheBagHoldsTheEgg(InventoryAction action) {
        click(action, 0, false);
        tickWith(At.PLAYER);
        verify(tracker).set(new PlayerInventoryLocation(id));
        verify(tracker, never()).clear();
    }

    @Test void destinationDidNotReceiveItAndSourceStillOwnsIt() {
        click(InventoryAction.MOVE_TO_OTHER_INVENTORY, 0, false);
        tickWith(At.CONTAINER);
        unchanged();
    }

    @Test void noObservableDestinationDoesNotRetireTheSource() {
        click(InventoryAction.MOVE_TO_OTHER_INVENTORY, 0, false);
        tickWith(At.UNOBSERVED);
        unchanged();
    }

    @Test void withdrawalDoesNotReadAnUnloadedSource() {
        click(InventoryAction.MOVE_TO_OTHER_INVENTORY, 0, false);
        var world = chest.getWorld();
        when(world.isChunkLoaded(0, 0)).thenReturn(false);
        tickWith(At.PLAYER);
        verify(world, never()).getBlockAt(anyInt(), anyInt(), anyInt());
        unchanged();
    }

    @Test void withdrawalDoesNotTrustAWorldWithTheSameName() {
        click(InventoryAction.MOVE_TO_OTHER_INVENTORY, 0, false);
        var replacement = mock(World.class);
        when(replacement.getName()).thenReturn("test");
        bukkit.when(() -> Bukkit.getWorld("test")).thenReturn(replacement);
        tickWith(At.PLAYER);
        unchanged();
    }

    @Test void hotbarSwapDoesNotTrustAReplacementInventoryAtTheSamePosition() {
        click(InventoryAction.HOTBAR_SWAP, 0, false);
        when(chest.getInventory()).thenReturn(mock(Inventory.class));
        tickWith(At.PLAYER);
        unchanged();
    }

    @Test void withdrawalDoesNotTreatOneHalfOfADoubleChestAsTheOldSingleChest() {
        click(InventoryAction.MOVE_TO_OTHER_INVENTORY, 0, false);
        var paired = mock(Chest.class);
        when(paired.getType()).thenReturn(Chest.Type.LEFT);
        when(chest.getBlockData()).thenReturn(paired);
        tickWith(At.PLAYER);
        unchanged();
    }

    @Test void withdrawalDoesNotInferTheDestinationAfterDisconnect() {
        click(InventoryAction.HOTBAR_SWAP, 0, false);
        when(player.isOnline()).thenReturn(false);
        when(player.isConnected()).thenReturn(false);
        tickWith(At.PLAYER);
        unchanged();
    }

    @Test void aReconnectedPlayerDoesNotOwnTheOldConnectionCallback() {
        click(InventoryAction.HOTBAR_SWAP, 0, false);
        when(player.isOnline()).thenReturn(true);
        when(player.isConnected()).thenReturn(false);
        tickWith(At.PLAYER);
        unchanged();
    }

    @Test void anOlderViewCallbackCannotSupersedeAFreshObservationEvenAtTheSamePlace() {
        click(InventoryAction.MOVE_TO_OTHER_INVENTORY, 0, false);
        when(tracker.getCurrent()).thenReturn(new ContainerLocation("test", 0, 0, 0, "CHEST"));
        tickWith(At.PLAYER);
        unchanged();
    }

    @Test void unrelatedViewDoesNotAssignItsPlayerTheTrackedRecord() {
        when(tracker.getCurrent()).thenReturn(new ContainerLocation("another", 0, 0, 0, "CHEST"));
        click(InventoryAction.MOVE_TO_OTHER_INVENTORY, 0, false);
        tickWith(At.PLAYER);
        unchanged();
    }

    @Test void aContainerWithoutAWorldPositionIsNotEvidenceOfAHandoff() {
        when(chest.isPlaced()).thenReturn(false);
        click(InventoryAction.MOVE_TO_OTHER_INVENTORY, 0, false);
        tickWith(At.PLAYER);
        verify(chest, never()).getWorld();
        unchanged();
    }

    @Test void aStaleSlotSnapshotIsNotProofOfTheSource() {
        at = At.UNOBSERVED;
        click(InventoryAction.MOVE_TO_OTHER_INVENTORY, 0, false);
        tickWith(At.PLAYER);
        unchanged();
    }

    @Test void aCursorDragDoesNotIdentifyTheOriginalContainer() {
        at = At.CURSOR;
        drag();
        tickWith(At.PLAYER);
        unchanged();
    }

    @Test void aCursorClickDoesNotIdentifyTheOriginalContainer() {
        at = At.CURSOR;
        click(InventoryAction.PLACE_ALL, 27, true);
        tickWith(At.PLAYER);
        unchanged();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void holderWithoutASingleBlockDoesNotReplaceTheLastKnownLocation(boolean doubleChest) {
        var holder = doubleChest ? mock(DoubleChest.class) : null;
        var firstWorld = mock(World.class);
        when(firstWorld.getName()).thenReturn("first-world");
        bukkit.when(Bukkit::getWorlds).thenReturn(List.of(firstWorld));
        when(top.getHolder()).thenReturn(holder);
        at = At.PLAYER;
        when(tracker.getCurrent()).thenReturn(new PlayerInventoryLocation(id));

        click(InventoryAction.MOVE_TO_OTHER_INVENTORY, 27, false);
        tickWith(At.CONTAINER);
        unchanged();
        bukkit.verify(Bukkit::getWorlds, never());
    }

    @Test void observationOfAnUnplacedDestinationDoesNotReadOrRecordItsCoordinates() {
        when(chest.isPlaced()).thenReturn(false);
        at = At.PLAYER;
        when(tracker.getCurrent()).thenReturn(new PlayerInventoryLocation(id));

        click(InventoryAction.MOVE_TO_OTHER_INVENTORY, 27, false);
        tickWith(At.CONTAINER);
        unchanged();
        verify(chest, never()).getWorld();
    }

    @Test void existingPlayerToContainerObservationStillWorks() {
        at = At.PLAYER;
        when(tracker.getCurrent()).thenReturn(new PlayerInventoryLocation(id));
        click(InventoryAction.MOVE_TO_OTHER_INVENTORY, 27, false);
        tickWith(At.CONTAINER);
        verify(tracker).set(source);
    }

    private void swapIntoOffhand(Material previous) {
        var before = mock(ItemStack.class);
        when(before.getType()).thenReturn(previous);
        when(bag.getItemInOffHand()).thenAnswer(call -> at == At.OFFHAND ? egg : before);
        when(view.getItem(2)).thenReturn(egg);
        listener.onInventoryClick(new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                2, ClickType.SWAP_OFFHAND, InventoryAction.HOTBAR_SWAP));
    }

    @ParameterizedTest @EnumSource(value = Material.class, names = {"AIR", "STONE"})
    void confirmsOffhandWithdrawalOnlyAfterTheSwap(Material previous) {
        swapIntoOffhand(previous);
        tickWith(At.OFFHAND);
        verify(tracker).set(new PlayerInventoryLocation(id));
        verify(tracker, never()).clear();
    }

    @Test void offhandWithdrawalCannotBeConfirmedByAStorageSlot() {
        swapIntoOffhand(Material.AIR);
        tickWith(At.PLAYER);
        unchanged();
    }

    @Test void offhandWithdrawalCannotTransferToAReconnectedPlayer() {
        swapIntoOffhand(Material.AIR);
        when(player.isConnected()).thenReturn(false);
        tickWith(At.OFFHAND);
        unchanged();
    }

    @Test void offhandWithdrawalWaitsForAnObservableSource() {
        swapIntoOffhand(Material.STONE);
        var world = chest.getWorld();
        when(world.isChunkLoaded(0, 0)).thenReturn(false);
        tickWith(At.OFFHAND);
        verify(world, never()).getBlockAt(anyInt(), anyInt(), anyInt());
        unchanged();
    }

    private void swapFromOffhand() {
        at = At.OFFHAND;
        var air = mock(ItemStack.class);
        when(air.getType()).thenReturn(Material.AIR);
        when(bag.getItemInOffHand()).thenAnswer(call -> at == At.OFFHAND ? egg : air);
        when(top.getItem(2)).thenAnswer(call -> at == At.CONTAINER ? egg : null);
        // Leaf uses the constructor without a numeric hotbar button for this action.
        listener.onInventoryClick(new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                2, ClickType.SWAP_OFFHAND, InventoryAction.HOTBAR_SWAP));
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void confirmsOffhandDepositInTheSameLoadedSlot(boolean airCursor) {
        if (airCursor) {
            var air = mock(ItemStack.class);
            when(air.getType()).thenReturn(Material.AIR);
            when(view.getCursor()).thenReturn(air);
        }
        when(tracker.getCurrent()).thenReturn(new PlayerInventoryLocation(id));
        swapFromOffhand();
        tickWith(At.CONTAINER);
        verify(tracker).set(source);
        verify(tracker, never()).clear();
    }

    @Test void offhandDepositMustComeFromTheRecordedPlayer() {
        when(tracker.getCurrent()).thenReturn(new PlayerInventoryLocation(new UUID(0, 94)));
        swapFromOffhand();
        tickWith(At.CONTAINER);
        unchanged();
    }

    @Test void offhandDepositDoesNotSupersedeAFreshRecordForTheSamePlayer() {
        when(tracker.getCurrent()).thenReturn(new PlayerInventoryLocation(id));
        swapFromOffhand();
        when(tracker.getCurrent()).thenReturn(new PlayerInventoryLocation(id));
        tickWith(At.CONTAINER);
        unchanged();
    }

    @Test void offhandDepositDoesNotProbeAnUnloadedChunk() {
        when(tracker.getCurrent()).thenReturn(new PlayerInventoryLocation(id));
        swapFromOffhand();
        var world = chest.getWorld();
        when(world.isChunkLoaded(0, 0)).thenReturn(false);
        tickWith(At.CONTAINER);
        verify(world, never()).getBlockAt(anyInt(), anyInt(), anyInt());
        unchanged();
    }

    @Test void offhandDepositDoesNotTrustAReplacedContainer() {
        when(tracker.getCurrent()).thenReturn(new PlayerInventoryLocation(id));
        swapFromOffhand();
        var replacement = mock(Inventory.class);
        when(chest.getInventory()).thenReturn(replacement);
        tickWith(At.CONTAINER);
        unchanged();
    }

    @Test void offhandDepositDoesNotInferTheDestinationFromAnotherSlot() {
        when(tracker.getCurrent()).thenReturn(new PlayerInventoryLocation(id));
        swapFromOffhand();
        when(top.getItem(2)).thenReturn(null);
        tickWith(At.CONTAINER);
        unchanged();
    }

    @Test void offhandDepositDoesNotInferTheDestinationAfterDisconnect() {
        when(tracker.getCurrent()).thenReturn(new PlayerInventoryLocation(id));
        swapFromOffhand();
        when(player.isOnline()).thenReturn(false);
        when(player.isConnected()).thenReturn(false);
        tickWith(At.CONTAINER);
        unchanged();
    }
}
