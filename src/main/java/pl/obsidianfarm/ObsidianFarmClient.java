package pl.obsidianfarm;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.Set;

public class ObsidianFarmClient implements ClientModInitializer {

    // ===== USTAWIENIA STALE =====
    private static final String HOME_COMMAND = "home";   // komenda bez "/"
    private static final int MINE_RADIUS = 4;            // zasieg szukania obsydianu (bloki)
    private static final int ARRIVAL_DELAY = 30;         // ticki czekania po wejsciu do Netheru
    private static final int PICKUP_DELAY = 40;          // ticki czekania na zebranie dropu
    private static final int HOME_RETRY = 200;           // po tylu tickach ponawia /home
    private static final int PORTAL_SEARCH_RADIUS = 12;  // szukanie portalu w overworldzie
    private static final int NO_PORTAL_TIMEOUT = 300;    // ticki bez portalu -> wylaczenie moda

    private enum OwPhase { INIT, DEPOSIT_FIND, DEPOSIT_WALK, DEPOSIT_OPEN, DEPOSIT_TRANSFER, PORTAL }

    private static KeyBinding toggleKey;
    private static KeyBinding menuKey;
    private boolean enabled = false;
    private RegistryKey<World> lastDim = null;

    private int timer = 0;
    private int idleAfterMining = 0;
    private boolean homeSent = false;
    private boolean homeClicked = false;
    private int homeMenuTicks = 0;
    private BlockPos portalTarget = null;
    private int portalSearchCooldown = 0;
    private int noPortalTicks = 0;

    // overworld / skrzynka
    private OwPhase owPhase = OwPhase.INIT;
    private int phaseTimer = 0;
    private BlockPos chestTarget = null;
    private final Set<BlockPos> failedChests = new HashSet<>();
    private final Set<Integer> triedSlots = new HashSet<>();
    private int doneWait = 0;

    @Override
    public void onInitializeClient() {
        ObsidianConfig.load();

        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.obsidianfarm.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, "category.obsidianfarm"));
        menuKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.obsidianfarm.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, "category.obsidianfarm"));

        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(MinecraftClient client) {
        while (menuKey.wasPressed()) {
            client.setScreen(new ObsidianConfigScreen(client.currentScreen));
        }

        while (toggleKey.wasPressed()) {
            enabled = !enabled;
            resetPhase();
            if (!enabled) releaseKeys(client);
            msg(client, enabled ? "Farma obsydianu: WLACZONA" : "Farma obsydianu: WYLACZONA");
        }

        if (!enabled || client.player == null || client.world == null || client.interactionManager == null) {
            return;
        }

        ClientPlayerEntity player = client.player;
        RegistryKey<World> dim = client.world.getRegistryKey();

        if (lastDim != dim) {
            lastDim = dim;
            resetPhase();
            releaseKeys(client);
        }

        timer++;

        if (dim == World.NETHER) {
            tickNether(client, player);
        } else if (dim == World.OVERWORLD) {
            tickOverworld(client, player);
        }
    }

    // ===== NETHER =====
    private void tickNether(MinecraftClient client, ClientPlayerEntity player) {
        if (timer < ARRIVAL_DELAY) return;

        if (homeSent) {
            // serwer anarchiczny: /home otwiera menu z wyborem home
            if (client.currentScreen instanceof GenericContainerScreen
                    && player.currentScreenHandler instanceof GenericContainerScreenHandler h) {
                homeMenuTicks++;
                if (!homeClicked) {
                    if (homeMenuTicks >= 10) {
                        int slot = pickHomeSlot(h);
                        if (slot >= 0) {
                            client.interactionManager.clickSlot(h.syncId, slot, 0, SlotActionType.PICKUP, player);
                            homeClicked = true;
                            homeMenuTicks = 0;
                        } else if (homeMenuTicks > 40) {
                            player.closeHandledScreen();
                            enabled = false;
                            releaseKeys(client);
                            msg(client, "Nie znalazlem home w menu. Ustaw slot w menu (J). Wylaczam.");
                        }
                    }
                } else if (homeMenuTicks > 60) {
                    // menu nadal otwarte po kliknieciu -> sprobuj od nowa
                    player.closeHandledScreen();
                    sendHome(player);
                }
                return;
            }
            homeMenuTicks = 0;
            if (timer % HOME_RETRY == 0) sendHome(player);
            return;
        }

        BlockPos target = findNearestObsidian(client, player);

        if (target != null) {
            idleAfterMining = 0;
            if (!selectPickaxe(player)) {
                enabled = false;
                msg(client, "Brak diamentowego/netherytowego kilofa na pasku! Wylaczam.");
                return;
            }
            Vec3d eye = player.getEyePos();
            Vec3d c = Vec3d.ofCenter(target);
            Direction dir = Direction.getFacing(eye.x - c.x, eye.y - c.y, eye.z - c.z);
            client.interactionManager.updateBlockBreakingProgress(target, dir);
            player.swingHand(Hand.MAIN_HAND);
        } else {
            idleAfterMining++;
            if (idleAfterMining >= PICKUP_DELAY) sendHome(player);
        }
    }

    private void sendHome(ClientPlayerEntity player) {
        player.networkHandler.sendChatCommand(HOME_COMMAND);
        homeSent = true;
        homeClicked = false;
        homeMenuTicks = 0;
        timer = 1;
    }

    /** Wybiera slot home w menu: N-ty od lewej w pierwszym rzedzie z przedmiotami (lub stały slot z ustawien). */
    private int pickHomeSlot(GenericContainerScreenHandler h) {
        int size = h.getRows() * 9;
        if (ObsidianConfig.homeSlot >= 0) {
            return ObsidianConfig.homeSlot < size ? ObsidianConfig.homeSlot : -1;
        }
        for (int row = 0; row < h.getRows(); row++) {
            int count = 0;
            for (int col = 0; col < 9; col++) {
                int idx = row * 9 + col;
                ItemStack st = h.getSlot(idx).getStack();
                if (st.isEmpty()) continue;
                if (Registries.ITEM.getId(st.getItem()).getPath().endsWith("glass_pane")) continue; // wypelniacze
                count++;
                if (count == ObsidianConfig.homeFromLeft) return idx;
            }
            if (count > 0) return -1; // pierwszy rzad z home ma ich za malo
        }
        return -1;
    }

    private BlockPos findNearestObsidian(MinecraftClient client, ClientPlayerEntity player) {
        BlockPos center = player.getBlockPos();
        Vec3d eye = player.getEyePos();
        double best = Double.MAX_VALUE;
        BlockPos bestPos = null;
        double maxDist = player.getBlockInteractionRange() - 0.3;

        for (BlockPos p : BlockPos.iterate(
                center.add(-MINE_RADIUS, -MINE_RADIUS, -MINE_RADIUS),
                center.add(MINE_RADIUS, MINE_RADIUS, MINE_RADIUS))) {
            if (!client.world.getBlockState(p).isOf(Blocks.OBSIDIAN)) continue;
            double d = eye.distanceTo(Vec3d.ofCenter(p));
            if (d > maxDist) continue;
            if (d < best) {
                best = d;
                bestPos = p.toImmutable();
            }
        }
        return bestPos;
    }

    private boolean selectPickaxe(ClientPlayerEntity player) {
        for (int i = 0; i < 9; i++) {
            ItemStack s = player.getInventory().getStack(i);
            if (s.isOf(Items.NETHERITE_PICKAXE) || s.isOf(Items.DIAMOND_PICKAXE)) {
                player.getInventory().selectedSlot = i;
                return true;
            }
        }
        return false;
    }

    // ===== OVERWORLD =====
    private void tickOverworld(MinecraftClient client, ClientPlayerEntity player) {
        // czekaj na teleport po /home
        if (timer < 20) return;

        switch (owPhase) {
            case INIT -> {
                int need = ObsidianConfig.thresholdStacks * 64;
                if (ObsidianConfig.depositEnabled && countObsidian(player) >= need) {
                    failedChests.clear();
                    triedSlots.clear();
                    doneWait = 0;
                    owPhase = OwPhase.DEPOSIT_FIND;
                } else {
                    owPhase = OwPhase.PORTAL;
                }
            }

            case DEPOSIT_FIND -> {
                chestTarget = findChest(client, player);
                phaseTimer = 0;
                if (chestTarget == null) {
                    msg(client, "Brak wolnej skrzynki w poblizu - pomijam odkladanie.");
                    owPhase = OwPhase.PORTAL;
                } else {
                    owPhase = OwPhase.DEPOSIT_WALK;
                }
            }

            case DEPOSIT_WALK -> {
                phaseTimer++;
                double dist = player.getEyePos().distanceTo(Vec3d.ofCenter(chestTarget));
                if (dist <= 3.5) {
                    releaseKeys(client);
                    openChest(client, player, chestTarget);
                    owPhase = OwPhase.DEPOSIT_OPEN;
                    phaseTimer = 0;
                } else if (phaseTimer > 200) {
                    releaseKeys(client);
                    failedChests.add(chestTarget);
                    owPhase = OwPhase.DEPOSIT_FIND;
                } else {
                    walkTowards(client, player, chestTarget);
                }
            }

            case DEPOSIT_OPEN -> {
                phaseTimer++;
                if (client.currentScreen instanceof GenericContainerScreen) {
                    owPhase = OwPhase.DEPOSIT_TRANSFER;
                    phaseTimer = 0;
                    triedSlots.clear();
                    doneWait = 0;
                } else if (phaseTimer % 20 == 0) {
                    if (phaseTimer >= 60) {
                        failedChests.add(chestTarget);
                        owPhase = OwPhase.DEPOSIT_FIND;
                    } else {
                        openChest(client, player, chestTarget);
                    }
                }
            }

            case DEPOSIT_TRANSFER -> {
                phaseTimer++;
                if (!(player.currentScreenHandler instanceof GenericContainerScreenHandler h)) {
                    owPhase = OwPhase.DEPOSIT_OPEN;
                    phaseTimer = 0;
                    return;
                }
                if (phaseTimer < 5 || phaseTimer % 2 != 0) return;

                int containerSize = h.getRows() * 9;
                for (int i = containerSize; i < h.slots.size(); i++) {
                    Slot s = h.slots.get(i);
                    if (s.getStack().isOf(Items.OBSIDIAN) && triedSlots.add(i)) {
                        client.interactionManager.clickSlot(h.syncId, i, 0, SlotActionType.QUICK_MOVE, player);
                        return;
                    }
                }

                // wszystkie sloty z obsydianem obsluzone - poczekaj na synchronizacje
                if (++doneWait >= 3) {
                    int remaining = countObsidian(player);
                    player.closeHandledScreen();
                    triedSlots.clear();
                    doneWait = 0;
                    if (remaining > 0) {
                        // skrzynka pelna -> sprobuj nastepnej
                        failedChests.add(chestTarget);
                        owPhase = OwPhase.DEPOSIT_FIND;
                    } else {
                        owPhase = OwPhase.PORTAL;
                    }
                    phaseTimer = 0;
                }
            }

            case PORTAL -> tickPortal(client, player);
        }
    }

    private void tickPortal(MinecraftClient client, ClientPlayerEntity player) {
        // stoimy w portalu -> czekamy na teleport
        if (client.world.getBlockState(player.getBlockPos()).isOf(Blocks.NETHER_PORTAL)
                || client.world.getBlockState(player.getBlockPos().up()).isOf(Blocks.NETHER_PORTAL)) {
            releaseKeys(client);
            return;
        }

        if (portalSearchCooldown-- <= 0) {
            portalSearchCooldown = 10;
            portalTarget = findNearestPortal(client, player);
        }

        if (portalTarget == null) {
            releaseKeys(client);
            if (++noPortalTicks > NO_PORTAL_TIMEOUT) {
                enabled = false;
                msg(client, "Nie znaleziono portalu przy /home. Wylaczam. Ustaw /sethome przy portalu!");
            }
            return;
        }
        noPortalTicks = 0;
        walkTowards(client, player, portalTarget);
    }

    private BlockPos findNearestPortal(MinecraftClient client, ClientPlayerEntity player) {
        BlockPos center = player.getBlockPos();
        double best = Double.MAX_VALUE;
        BlockPos bestPos = null;
        int r = PORTAL_SEARCH_RADIUS;
        for (BlockPos p : BlockPos.iterate(center.add(-r, -3, -r), center.add(r, 4, r))) {
            if (!client.world.getBlockState(p).isOf(Blocks.NETHER_PORTAL)) continue;
            double d = p.getSquaredDistance(center);
            if (d < best) {
                best = d;
                bestPos = p.toImmutable();
            }
        }
        return bestPos;
    }

    // ===== SKRZYNKA =====
    private BlockPos findChest(MinecraftClient client, ClientPlayerEntity player) {
        BlockPos center = player.getBlockPos();
        int r = ObsidianConfig.chestRadius;
        double best = Double.MAX_VALUE;
        BlockPos bestPos = null;
        for (BlockPos p : BlockPos.iterate(center.add(-r, -3, -r), center.add(r, 3, r))) {
            BlockState st = client.world.getBlockState(p);
            if (!(st.getBlock() instanceof ChestBlock) && !(st.getBlock() instanceof BarrelBlock)) continue;
            if (failedChests.contains(p)) continue;
            double d = p.getSquaredDistance(center);
            if (d < best) {
                best = d;
                bestPos = p.toImmutable();
            }
        }
        return bestPos;
    }

    private void openChest(MinecraftClient client, ClientPlayerEntity player, BlockPos pos) {
        BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(pos), Direction.UP, pos, false);
        client.interactionManager.interactBlock(player, Hand.MAIN_HAND, hit);
        player.swingHand(Hand.MAIN_HAND);
    }

    private int countObsidian(ClientPlayerEntity player) {
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = player.getInventory().getStack(i);
            if (s.isOf(Items.OBSIDIAN)) total += s.getCount();
        }
        return total;
    }

    // ===== RUCH / POMOCNICZE =====
    private void walkTowards(MinecraftClient client, ClientPlayerEntity player, BlockPos target) {
        double dx = target.getX() + 0.5 - player.getX();
        double dz = target.getZ() + 0.5 - player.getZ();
        float yaw = (float) (MathHelper.atan2(dz, dx) * 180.0 / Math.PI) - 90.0f;
        player.setYaw(yaw);
        player.setPitch(20.0f);
        client.options.forwardKey.setPressed(true);
        client.options.jumpKey.setPressed(player.horizontalCollision);
    }

    private void resetPhase() {
        timer = 0;
        idleAfterMining = 0;
        homeSent = false;
        homeClicked = false;
        homeMenuTicks = 0;
        portalTarget = null;
        portalSearchCooldown = 0;
        noPortalTicks = 0;
        owPhase = OwPhase.INIT;
        phaseTimer = 0;
        chestTarget = null;
        triedSlots.clear();
        doneWait = 0;
    }

    private void releaseKeys(MinecraftClient client) {
        client.options.forwardKey.setPressed(false);
        client.options.jumpKey.setPressed(false);
    }

    private void msg(MinecraftClient client, String text) {
        if (client.player != null) {
            client.player.sendMessage(Text.literal(text), true);
        }
    }
}
