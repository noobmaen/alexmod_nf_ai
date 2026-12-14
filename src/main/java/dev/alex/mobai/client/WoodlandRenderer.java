package dev.alex.mobai.client;

import dev.alex.mobai.AlexAI;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.registries.DependentDeferredRegister;

public final class WoodlandRenderer<T extends Mob> extends HumanoidMobRenderer<T, HumanoidRenderState, HumanoidModel<HumanoidRenderState>> {
    private final Identifier skin;

    @Mod(value = AlexAI.ID, dist = Dist.CLIENT)
    public static final class Client {
        public Client(IEventBus bus) {
            var renderers = DependentDeferredRegister.createEntityRenderers(AlexAI.ID);
            renderers.registerRenderer(AlexAI.WORKER, context -> new WoodlandRenderer<>(context, "worker"));
            renderers.registerRenderer(AlexAI.RANGER, context -> new WoodlandRenderer<>(context, "ranger"));
            renderers.registerRenderer(AlexAI.MELEE, context -> new WoodlandRenderer<>(context, "melee"));
            renderers.register(bus);
        }
    }

    WoodlandRenderer(EntityRendererProvider.Context context, String name) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.ZOMBIE)), 0.45F);
        skin = Identifier.fromNamespaceAndPath(AlexAI.ID, "textures/entity/" + name + ".png");
    }

    @Override
    protected HumanoidModel.ArmPose getArmPose(T mob, HumanoidArm arm) {
        if (arm == mob.getMainArm() && mob.getMainHandItem().is(Items.BOW)) {
            return mob.isUsingItem() ? HumanoidModel.ArmPose.BOW_AND_ARROW : HumanoidModel.ArmPose.ITEM;
        }
        return super.getArmPose(mob, arm);
    }

    @Override public HumanoidRenderState createRenderState() { return new HumanoidRenderState(); }
    @Override public Identifier getTextureLocation(HumanoidRenderState state) { return skin; }
}
