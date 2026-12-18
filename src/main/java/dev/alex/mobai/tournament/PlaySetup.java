package dev.alex.mobai.tournament;

import dev.alex.mobai.AlexAI;
import dev.alex.mobai.melee.Melee;
import dev.alex.mobai.melee.MeleeProfile;
import dev.alex.mobai.ranger.Ranger;
import dev.alex.mobai.ranger.RangerProfile;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;

/**
 * A normal server for human play. Joining does not change the game mode; the
 * player picks a loadout with {@code /alexai kit} and summons an opponent with
 * {@code /alexai fight}.
 */
final class PlaySetup {
    static final String DEFAULT_KIT = "standard";
    private static final String[] KITS = {"standard", "diamond", "archer", "brawler", "potions", "builder"};
    private final MinecraftServer server;
    private final ServerLevel level;
    private final List<Arena> arenas;
    private final List<Mob> active = new ArrayList<>();
    private PlaySeries series;
    private ServerPlayer player;
    private String selectedKit;

    PlaySetup(MinecraftServer server, ServerLevel level) {
        this.server = server;
        this.level = level;
        selectedKit = System.getProperty("alexai.play.kit", DEFAULT_KIT).trim().toLowerCase(java.util.Locale.ROOT);
        if (!List.of(KITS).contains(selectedKit)) throw new IllegalArgumentException("Unknown play kit: " + selectedKit);
        var maps = ArenaBuilder.build(level, Integer.getInteger("alexai.play.arenas", 16),
                System.getProperty("alexai.play.mapset", "standard"));
        String map = System.getProperty("alexai.play.map", "").trim();
        String prefix = map.toLowerCase(java.util.Locale.ROOT);
        this.arenas = maps.stream().filter(a -> prefix.isEmpty()
                || a.name().equalsIgnoreCase(map)
                || a.name().toLowerCase(java.util.Locale.ROOT).startsWith(prefix + "-")
                || a.name().toLowerCase(java.util.Locale.ROOT).startsWith(prefix + "_")).toList();
        if (arenas.isEmpty()) throw new IllegalArgumentException("Unknown play map: " + map);
        // Duels are repeatable; a death should not cost the player their kit.
        level.getGameRules().set(GameRules.KEEP_INVENTORY, true, server);
        level.getGameRules().set(GameRules.RANDOM_TICK_SPEED, 3, server);
        System.out.println("[alexai-play] ready; " + arenas.size() + " arenas");
    }

    void join(ServerPlayer player) {
        this.player = player;
        if (!server.getPlayerList().isOp(player.nameAndId())) server.getPlayerList().op(player.nameAndId());
        if (player.getInventory().isEmpty() && player.getItemBySlot(EquipmentSlot.CHEST).isEmpty()) {
            applyKit(player, selectedKit);
        }
        player.sendSystemMessage(Component.literal("/alexai fight <profile>").withStyle(ChatFormatting.AQUA)
                .append(Component.literal(" for a single opponent; /alexai clear to remove one.")
                        .withStyle(ChatFormatting.WHITE)));
        player.sendSystemMessage(Component.literal("/alexai next").withStyle(ChatFormatting.AQUA)
                .append(Component.literal(" skips a round; /alexai stop ends the series.")
                        .withStyle(ChatFormatting.WHITE)));
        player.sendSystemMessage(Component.literal("/alexai kit " + String.join("|", KITS))
                .withStyle(ChatFormatting.GRAY));
        if (series != null) series.stop();
        series = new PlaySeries(level, player, arenas, Tournament.root(), this::refreshKit);
    }

    void tick() {
        if (series != null) {
            series.tick();
            if (series.finished()) series = null;
        }
        if (player != null) {
            for (Mob mob : active) updateTag(player, mob);
        }
    }

    /**
     * Name tags carry information through walls and at long range. In player
     * fights only show one when the player can actually see the opponent and
     * is close enough to have noticed the mob body.
     */
    static void updateTag(ServerPlayer player, Mob mob) {
        if (mob == null || mob.isRemoved()) return;
        // A little hysteresis keeps the tag from flickering at the boundary.
        double range = mob.isCustomNameVisible() ? 26 : 24;
        boolean visible = player.distanceToSqr(mob) <= range * range && player.hasLineOfSight(mob);
        if (mob.isCustomNameVisible() != visible) mob.setCustomNameVisible(visible);
    }

    void next() {
        if (series != null) series.skip();
    }

    void stop() {
        if (series != null) {
            series.stop();
            series = null;
        }
    }

    void respawn(ServerPlayer player) {
        this.player = player;
        if (series != null && series.owns(player)) series.respawn(player);
    }

    /** Replace the player's kit; the default is a bow, diamond sword, arrows, bread, iron armor and a shield. */
    void kit(ServerPlayer player, String name) {
        applyKit(player, name);
        player.sendSystemMessage(Component.literal("Kit: " + name).withStyle(ChatFormatting.GREEN));
    }

    /** Start a fresh player series against one named scenario setup. */
    void scenario(ServerPlayer player, String id) {
        Scenario.byId(id);
        System.setProperty("alexai.play.scenarios", id);
        System.setProperty("alexai.play.rounds", Integer.toString(
                Math.max(1, Integer.getInteger("alexai.play.scenarioRounds", 3))));
        join(player);
    }

    /** Reapply the selected kit at the start of each round. Arrows go to the main inventory, not the hotbar. */
    void refreshKit(ServerPlayer player) {
        applyKit(player, selectedKit);
    }

    private void applyKit(ServerPlayer player, String name) {
        if (!List.of(KITS).contains(name)) throw new IllegalArgumentException("Unknown kit: " + name);
        selectedKit = name;
        player.getInventory().clearContent();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot.isArmor() || slot == EquipmentSlot.OFFHAND) player.setItemSlot(slot, ItemStack.EMPTY);
        }
        switch (name) {
            case "diamond" -> {
                bow(player);
                give(player, Items.DIAMOND_SWORD);
                giveMain(player, Items.ARROW, 128);
                give(player, Items.COOKED_BEEF, 32);
                armor(player, Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE,
                        Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS);
                player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            }
            case "archer" -> {
                bow(player);
                give(player, Items.DIAMOND_SWORD);
                giveMain(player, Items.ARROW, 256);
                give(player, Items.BREAD, 32);
                armor(player, Items.IRON_HELMET, Items.LEATHER_CHESTPLATE,
                        Items.LEATHER_LEGGINGS, Items.IRON_BOOTS);
                potion(player, Items.POTION, Potions.SWIFTNESS, 2);
            }
            case "brawler" -> {
                give(player, Items.DIAMOND_SWORD);
                give(player, Items.BREAD, 32);
                give(player, Items.GOLDEN_APPLE, 8);
                armor(player, Items.IRON_HELMET, Items.IRON_CHESTPLATE,
                        Items.IRON_LEGGINGS, Items.IRON_BOOTS);
                player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            }
            case "potions" -> {
                bow(player);
                give(player, Items.DIAMOND_SWORD);
                giveMain(player, Items.ARROW, 128);
                give(player, Items.BREAD, 32);
                armor(player, Items.IRON_HELMET, Items.IRON_CHESTPLATE,
                        Items.AIR, Items.AIR);
                potion(player, Items.SPLASH_POTION, Potions.HEALING, 4);
                potion(player, Items.POTION, Potions.SWIFTNESS, 2);
            }
            case "builder" -> {
                bow(player);
                give(player, Items.DIAMOND_SWORD);
                giveMain(player, Items.ARROW, 128);
                give(player, Items.BREAD, 32);
                give(player, Items.COBBLESTONE, 128);
                give(player, Items.OAK_PLANKS, 64);
                give(player, Items.WATER_BUCKET);
                give(player, Items.LADDER, 16);
                armor(player, Items.IRON_HELMET, Items.IRON_BOOTS, Items.AIR, Items.AIR);
            }
            default -> {
                bow(player);
                give(player, Items.DIAMOND_SWORD);
                giveMain(player, Items.ARROW, 128);
                give(player, Items.BREAD, 32);
                armor(player, Items.IRON_HELMET, Items.IRON_CHESTPLATE,
                        Items.IRON_LEGGINGS, Items.IRON_BOOTS);
                player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            }
        }
        give(player, Items.LAVA_BUCKET);
    }

    static List<String> kits() {
        return List.of(KITS);
    }

    /** One live opponent keeps the arena readable and avoids stale fights. */
    void fight(ServerPlayer player, String spec) {
        this.player = player;
        String id = normalize(spec);
        if (id == null) throw new IllegalArgumentException("Unknown profile: " + spec);
        stop();
        discardActive();
        Vec3 direction = player.getViewVector(1.0F).horizontal();
        direction = direction.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : direction.normalize();
        BlockPos origin = player.blockPosition();
        Mob mob = null;
        for (int distance : new int[]{12, 9, 15, 6}) {
            BlockPos pos = origin.offset((int) Math.round(direction.x * distance), 0,
                    (int) Math.round(direction.z * distance));
            mob = spawn(level, pos, id);
            if (mob != null) break;
        }
        if (mob == null) throw new IllegalStateException("No room in front of you");
        mob.setHomeTo(player.blockPosition(), 48);
        mob.setPersistenceRequired();
        mob.setHealth(mob.getMaxHealth());
        mob.setCustomName(Component.literal(mob instanceof Melee ? "Melee " + id.substring(6) : "Ranger " + id)
                .withStyle(mob instanceof Melee ? ChatFormatting.RED : ChatFormatting.AQUA));
        mob.setCustomNameVisible(true);
        face(mob, player);
        active.add(mob);
        player.sendSystemMessage(Component.literal("Fighting " + id
                + ". /alexai fight for another, /alexai clear to stop.").withStyle(ChatFormatting.GRAY));
    }

    void clear() {
        stop();
        discardActive();
    }

    private void discardActive() {
        for (Mob mob : active) mob.discard();
        active.clear();
    }

    static Mob spawn(ServerLevel level, BlockPos pos, String id) {
        if (id.startsWith("melee")) {
            MeleeProfile profile = MeleeProfile.byId(id.length() > 6 ? id.substring(6) : MeleeProfile.DEFAULT.id());
            Melee melee = AlexAI.MELEE.get().spawn(level, pos, EntitySpawnReason.COMMAND);
            if (melee != null) melee.setProfile(profile);
            return melee;
        }
        Ranger ranger = AlexAI.RANGER.get().spawn(level, pos, EntitySpawnReason.COMMAND);
        if (ranger != null) ranger.setProfile(RangerProfile.byId(id));
        return ranger;
    }

    /** Ranger ids are used as-is; melee opponents use the {@code melee[:profile]} form. */
    static String normalize(String spec) {
        String id = spec.trim().toLowerCase(java.util.Locale.ROOT);
        if (id.equals("melee")) return "melee:" + MeleeProfile.DEFAULT.id();
        for (MeleeProfile profile : MeleeProfile.values()) {
            if (id.equals("melee:" + profile.id())) return id;
        }
        for (RangerProfile profile : RangerProfile.values()) {
            if (profile.id().equals(id)) return id;
        }
        return null;
    }

    static List<String> specs() {
        List<String> ids = new ArrayList<>();
        for (RangerProfile profile : RangerProfile.values()) {
            ids.add(profile.id());
        }
        ids.add("melee");
        for (MeleeProfile profile : MeleeProfile.values()) ids.add("melee:" + profile.id());
        return ids;
    }

    private static void bow(ServerPlayer player) {
        give(player, Items.BOW);
    }

    private static void give(ServerPlayer player, Item item) {
        give(player, item, 1);
    }

    private static void give(ServerPlayer player, Item item, int count) {
        if (count > 0) player.getInventory().add(new ItemStack(item, count));
    }

    /** Reserve the 27 main-inventory slots first so ammo does not crowd the hotbar. */
    private static void giveMain(ServerPlayer player, Item item, int count) {
        if (count <= 0) return;
        var inventory = player.getInventory();
        int max = new ItemStack(item).getMaxStackSize();
        int remaining = count;
        for (int i = 9; i < inventory.getContainerSize() && remaining > 0; i++) {
            ItemStack existing = inventory.getItem(i);
            if (!existing.is(item)) continue;
            int space = Math.min(max, existing.getMaxStackSize()) - existing.getCount();
            if (space <= 0) continue;
            int moved = Math.min(space, remaining);
            existing.grow(moved);
            remaining -= moved;
        }
        for (int i = 9; i < inventory.getContainerSize() && remaining > 0; i++) {
            if (!inventory.getItem(i).isEmpty()) continue;
            int moved = Math.min(max, remaining);
            inventory.setItem(i, new ItemStack(item, moved));
            remaining -= moved;
        }
        while (remaining > 0) {
            int moved = Math.min(max, remaining);
            inventory.add(new ItemStack(item, moved));
            remaining -= moved;
        }
    }

    private static void armor(ServerPlayer player, Item head, Item chest, Item legs, Item feet) {
        set(player, EquipmentSlot.HEAD, head);
        set(player, EquipmentSlot.CHEST, chest);
        set(player, EquipmentSlot.LEGS, legs);
        set(player, EquipmentSlot.FEET, feet);
    }

    private static void set(ServerPlayer player, EquipmentSlot slot, Item item) {
        if (item != Items.AIR) player.setItemSlot(slot, new ItemStack(item));
    }

    private static void potion(ServerPlayer player, Item type, net.minecraft.core.Holder<net.minecraft.world.item.alchemy.Potion> potion, int count) {
        ItemStack stack = new ItemStack(type, count);
        stack.set(DataComponents.POTION_CONTENTS, new PotionContents(potion));
        player.getInventory().add(stack);
    }

    private static void face(LivingEntity from, LivingEntity to) {
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        from.setYRot(yaw);
        from.setYHeadRot(yaw);
        from.setYBodyRot(yaw);
    }
}
