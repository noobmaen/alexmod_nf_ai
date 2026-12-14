package dev.alex.mobai.worker;

import com.google.common.collect.ImmutableList;
import dev.alex.mobai.AlexAI;
import dev.alex.mobai.ai.FieldNotes;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.ActivityData;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.behavior.InteractWithDoor;
import net.minecraft.world.entity.ai.behavior.LookAtTargetSink;
import net.minecraft.world.entity.ai.behavior.MoveToTargetSink;
import net.minecraft.world.entity.ai.behavior.Swim;
import net.minecraft.world.entity.ai.sensing.SensorType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.InventoryCarrier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.DynamicGameEventListener;
import net.minecraft.world.level.gameevent.EntityPositionSource;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gameevent.GameEventListener;
import net.minecraft.world.level.gameevent.PositionSource;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

public final class Worker extends PathfinderMob implements InventoryCarrier {
    private final SimpleContainer inventory = new SimpleContainer(12);
    private final DynamicGameEventListener<Hearing> hearing = new DynamicGameEventListener<>(new Hearing());
    final FieldNotes notes = new FieldNotes();
    List<Vec3> threats = List.of();
    int hunger = 35;
    int jobsDone;
    String status = "Surveying";
    private UUID observer;

    public Worker(EntityType<? extends Worker> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        setCanPickUpLoot(true);
        getNavigation().setCanOpenDoors(true);
    }

    public static AttributeSupplier.Builder attributes() {
        return createMobAttributes().add(Attributes.MAX_HEALTH, 12).add(Attributes.MOVEMENT_SPEED, 0.27)
                .add(Attributes.FOLLOW_RANGE, 16);
    }

    @Override
    protected Brain<Worker> makeBrain(Brain.Packed packed) {
        return Brain.<Worker>provider(List.of(SensorType.NEAREST_LIVING_ENTITIES, SensorType.NEAREST_ITEMS,
                SensorType.HURT_BY, AlexAI.SURVEY.get()), _ -> List.of(
                ActivityData.create(Activity.CORE, 0, ImmutableList.of(new Swim<Worker>(0.8F),
                        new LookAtTargetSink(40, 80), new MoveToTargetSink(), InteractWithDoor.create())),
                ActivityData.create(Activity.IDLE, 10, ImmutableList.of(new WorkBehavior()))
        )).makeBrain(this, packed);
    }

    @SuppressWarnings("unchecked")
    @Override public Brain<Worker> getBrain() { return (Brain<Worker>) super.getBrain(); }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        if (!hasHome()) setHomeTo(blockPosition(), 16);
        if (tickCount % 100 == 0) hunger = Math.min(100, hunger + 1);
        getBrain().tick(level, this);
        if (observer != null && tickCount % 10 == 0) {
            Player player = level.getPlayerByUUID(observer);
            if (player == null || !closerThan(player, 48)) observer = null;
            else player.sendOverlayMessage(Component.literal(status + " | hunger " + hunger + " | sites "
                    + notes.sites().size() + " | jobs " + jobsDone));
        }
        super.customServerAiStep(level);
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (!player.getItemInHand(hand).isEmpty()) return super.mobInteract(player, hand);
        if (level() instanceof ServerLevel server) {
            if (player.isShiftKeyDown()) {
                for (ItemStack stack : inventory.removeAllItems()) {
                    player.addItem(stack);
                    if (!stack.isEmpty()) collect(server, stack);
                }
            } else {
                observer = player.getUUID().equals(observer) ? null : player.getUUID();
                player.sendSystemMessage(Component.literal("Worker #" + getId() + " | " + status + " | " + inventory
                        + " | home " + getHomePosition().toShortString() + " | tracking " + (observer == null ? "off" : "on")));
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override public SimpleContainer getInventory() { return inventory; }

    @Override
    public boolean wantsToPickUp(ServerLevel level, ItemStack stack) {
        return (stack.is(Items.WHEAT) || stack.is(Items.WHEAT_SEEDS) || stack.is(Items.BREAD)
                || stack.is(Items.OAK_LOG) || stack.is(Items.OAK_PLANKS) || stack.is(Items.STICK)
                || stack.is(Items.WOODEN_PICKAXE)) && inventory.canAddItem(stack);
    }

    @Override
    protected void pickUpItem(ServerLevel level, ItemEntity item) {
        InventoryCarrier.pickUpItem(level, this, this, item);
    }

    void collect(ServerLevel level, ItemStack stack) {
        ItemStack leftover = inventory.addItem(stack);
        if (!leftover.isEmpty()) spawnAtLocation(level, leftover);
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean killedByPlayer) {
        super.dropCustomDeathLoot(level, source, killedByPlayer);
        for (ItemStack stack : inventory.removeAllItems()) spawnAtLocation(level, stack);
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        writeInventoryToTag(out);
        notes.save(out);
        out.putInt("Hunger", hunger);
        out.putInt("JobsDone", jobsDone);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        // /summon supplies sparse data; Mob's deserializer defaults both flags to false.
        if (in.getBooleanOr("PersistenceRequired", true)) setPersistenceRequired();
        setCanPickUpLoot(in.getBooleanOr("CanPickUpLoot", true));
        readInventoryFromTag(in);
        notes.load(in);
        hunger = Math.clamp(in.getIntOr("Hunger", 35), 0, 100);
        jobsDone = in.getIntOr("JobsDone", 0);
    }

    @Override
    public void updateDynamicGameEventListener(BiConsumer<DynamicGameEventListener<?>, ServerLevel> action) {
        if (level() instanceof ServerLevel server) action.accept(hearing, server);
    }

    private final class Hearing implements GameEventListener {
        private final PositionSource source = new EntityPositionSource(Worker.this, getEyeHeight());
        @Override public PositionSource getListenerSource() { return source; }
        @Override public int getListenerRadius() { return 12; }

        @Override
        public boolean handleGameEvent(ServerLevel level, Holder<GameEvent> event, GameEvent.Context context, Vec3 pos) {
            if (context.sourceEntity() instanceof Worker || !(event == GameEvent.BLOCK_DESTROY || event == GameEvent.BLOCK_PLACE
                    || event == GameEvent.CONTAINER_OPEN || event == GameEvent.STEP && context.sourceEntity() instanceof Player)) return false;
            BlockPos estimate = BlockPos.containing(pos).offset(random.nextInt(5) - 2, 0, random.nextInt(5) - 2);
            getBrain().setMemoryWithExpiry(AlexAI.NOISE.get(), estimate, 30);
            return true;
        }
    }
}
