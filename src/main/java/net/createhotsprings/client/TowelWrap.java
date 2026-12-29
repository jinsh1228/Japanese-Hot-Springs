package net.createhotsprings.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.createhotsprings.CreateHotSprings;
import net.createhotsprings.item.TowelItem;
import net.createhotsprings.registry.HSItems;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ArmorStandRenderer;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/**
 * The towel wrapped around a body: from under the arms to the hips in the chest slot, from the waist to above the knees in the leggings slot.
 * The game draws only armour in these slots, so this is a layer of its own. Below the hips the towel is a front and a back half that follow
 * the legs, as in {@link YukataModel}. The texture is laid out in {@code art/towel/generate.py}.
 */
final class TowelWrap<T extends LivingEntity, M extends HumanoidModel<T>> extends RenderLayer<T, M> {
    private static final ModelLayerLocation LAYER = new ModelLayerLocation(CreateHotSprings.id("towel"), "main");
    private static final ResourceLocation DRY = CreateHotSprings.id("textures/entity/clothing/towel.png");
    private static final ResourceLocation WET = CreateHotSprings.id("textures/entity/clothing/wet_towel.png");

    private final Wrap chest;
    private final Wrap waist;

    private TowelWrap(RenderLayerParent<T, M> parent, EntityModelSet models) {
        super(parent);
        var root = models.bakeLayer(LAYER);
        chest = new Wrap(root.getChild("chest"));
        waist = new Wrap(root.getChild("waist"));
    }

    static void register(IEventBus modEventBus) {
        modEventBus.addListener((EntityRenderersEvent.RegisterLayerDefinitions event) -> event.registerLayerDefinition(LAYER, TowelWrap::layer));
        modEventBus.addListener((EntityRenderersEvent.AddLayers event) -> addLayers(event));
    }

    private static void addLayers(EntityRenderersEvent.AddLayers event) {
        for (var skin : event.getSkins()) {
            if (event.getSkin(skin) instanceof PlayerRenderer renderer) {
                renderer.addLayer(new TowelWrap<>(renderer, event.getEntityModels()));
            }
        }
        if (event.getRenderer(EntityType.ARMOR_STAND) instanceof ArmorStandRenderer renderer) {
            renderer.addLayer(new TowelWrap<>(renderer, event.getEntityModels()));
        }
    }

    private static LayerDefinition layer() {
        var mesh = new MeshDefinition();
        // Around the chest: over leggings (.5) and a towel around the waist, under nothing.
        var chest = mesh.getRoot().addOrReplaceChild("chest", CubeListBuilder.create(), PartPose.ZERO);
        chest.addOrReplaceChild("body", CubeListBuilder.create()
            .texOffs(0, 0).addBox(-4, 2, -2, 8, 10, 4, new CubeDeformation(.7f, .1f, .7f)), PartPose.ZERO);
        chest.addOrReplaceChild("hem", CubeListBuilder.create()
            .texOffs(24, 0).addBox(-4, 2, -2, 8, 1, 4, new CubeDeformation(.85f, .2f, .9f)), PartPose.ZERO);
        skirt(chest, 4, .75f, 24, 5, 44, 5, 24, 11);
        // Around the waist: over the second layer of a skin (.25), under a yukata (.6) and its obi (.85).
        var waist = mesh.getRoot().addOrReplaceChild("waist", CubeListBuilder.create(), PartPose.ZERO);
        waist.addOrReplaceChild("body", CubeListBuilder.create()
            .texOffs(0, 24).addBox(-4, 9, -2, 8, 3, 4, new CubeDeformation(.5f, .1f, .5f)), PartPose.ZERO);
        waist.addOrReplaceChild("hem", CubeListBuilder.create()
            .texOffs(24, 24).addBox(-4, 9, -2, 8, 1, 4, new CubeDeformation(.65f, .2f, .75f)), PartPose.ZERO);
        skirt(waist, 8, .55f, 0, 32, 20, 32, 40, 32);
        return LayerDefinition.create(mesh, 64, 64);
    }

    /** The halves that hang from the hips, and cloth close around each leg that closes the gap between them at a stride. */
    private static void skirt(PartDefinition wrap, int length, float out, int frontU, int frontV, int backU, int backV, int legU, int legV) {
        // Two halves of two pixels that meet in the middle and reach as far out as the cloth is thick.
        float half = out / 2;
        var cloth = new CubeDeformation(out, .1f, half);
        wrap.addOrReplaceChild("front", CubeListBuilder.create()
            .texOffs(frontU, frontV).addBox(-4, 0, -2 - half, 8, length, 2, cloth), PartPose.offset(0, 12, 0));
        wrap.addOrReplaceChild("back", CubeListBuilder.create()
            .texOffs(backU, backV).addBox(-4, 0, half, 8, length, 2, cloth), PartPose.offset(0, 12, 0));
        var inner = new CubeDeformation(out - .15f, 0, out - .15f);
        wrap.addOrReplaceChild("right_leg", CubeListBuilder.create()
            .texOffs(legU, legV).addBox(-2, 0, -2, 4, length, 4, inner), PartPose.offset(-1.9f, 12, 0));
        wrap.addOrReplaceChild("left_leg", CubeListBuilder.create().mirror()
            .texOffs(legU, legV).addBox(-2, 0, -2, 4, length, 4, inner), PartPose.offset(1.9f, 12, 0));
    }

    @Override
    public void render(PoseStack stack, MultiBufferSource buffers, int light, T wearer, float limbSwing, float limbSwingAmount, float partial,
            float age, float headYaw, float headPitch) {
        var onChest = wearer.getItemBySlot(EquipmentSlot.CHEST);
        var onWaist = wearer.getItemBySlot(EquipmentSlot.LEGS);
        boolean both = onChest.getItem() instanceof TowelItem;
        if (onWaist.getItem() instanceof TowelItem) {
            // The rolled edge would show through the towel above it.
            waist.hem.visible = !both;
            draw(waist, onWaist, stack, buffers, light);
        }
        if (both) {
            draw(chest, onChest, stack, buffers, light);
        }
    }

    private void draw(Wrap wrap, ItemStack towel, PoseStack stack, MultiBufferSource buffers, int light) {
        wrap.drape(getParentModel());
        var texture = towel.is(HSItems.WET_TOWEL.get()) ? WET : DRY;
        wrap.render(stack, ItemRenderer.getArmorFoilBuffer(buffers, RenderType.armorCutoutNoCull(texture), towel.hasFoil()), light);
    }

    /** One of the two ways to wear it. */
    private static final class Wrap {
        private final ModelPart root;
        private final ModelPart body;
        private final ModelPart hem;
        private final ModelPart front;
        private final ModelPart back;
        private final ModelPart rightLeg;
        private final ModelPart leftLeg;

        private Wrap(ModelPart root) {
            this.root = root;
            body = root.getChild("body");
            hem = root.getChild("hem");
            front = root.getChild("front");
            back = root.getChild("back");
            rightLeg = root.getChild("right_leg");
            leftLeg = root.getChild("left_leg");
        }

        private void drape(HumanoidModel<?> wearer) {
            body.copyFrom(wearer.body);
            hem.copyFrom(wearer.body);
            rightLeg.copyFrom(wearer.rightLeg);
            leftLeg.copyFrom(wearer.leftLeg);
            YukataModel.hang(front, back, rightLeg, leftLeg);
        }

        private void render(PoseStack stack, VertexConsumer out, int light) {
            root.render(stack, out, light, OverlayTexture.NO_OVERLAY);
        }
    }
}
