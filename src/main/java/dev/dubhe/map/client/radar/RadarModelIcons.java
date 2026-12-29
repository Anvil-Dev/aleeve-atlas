package dev.dubhe.map.client.radar;

import dev.dubhe.map.AleeveAtlas;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.ItemFrameRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.entity.state.PaintingRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntitySpawnRequest;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientResourceLoadFinishedEvent;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;

/// 方块外观按完整方块状态缓存，其余实体使用固定姿势的类型预览。缓存不持有世界中的实体。
@EventBusSubscriber(modid = AleeveAtlas.MOD_ID, value = Dist.CLIENT)
public final class RadarModelIcons {
    private static final Logger LOGGER = LoggerFactory.getLogger("aleeve_atlas/radar");
    private static final EntitySpawnRequest PREVIEW = new EntitySpawnRequest(EntitySpawnReason.LOAD, true);
    private static final RadarIconCache<Object> CACHE = new RadarIconCache<>(RadarIconAtlas.CAPACITY);
    private static @Nullable RadarIconAtlas atlas;
    private static @Nullable Bake pending;

    private RadarModelIcons() {
    }

    static boolean draw(GuiGraphicsExtractor graphics, Entity entity, double x, double y, int size) {
        Object key = iconKey(entity);
        if (key == null) return false;
        RadarIconCache.Slot slot = CACHE.get(key);
        if (slot != null) {
            if (!slot.ready || atlas == null) return false;
            atlas.draw(graphics, slot.index, x, y, size);
            return true;
        }
        slot = CACHE.reserve(key);
        if (slot == null) return false;
        try {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.level == null) return false;
            if (key instanceof BlockState block) {
                pending = blockIcon(minecraft, slot, block);
                return false;
            }
            Entity preview = createPreview(entity.getType(), minecraft.level);
            if (preview == null) return false;
            if (key instanceof MinecartIcon cart && preview instanceof AbstractMinecart minecart) {
                minecart.setCustomDisplayBlockState(Optional.of(cart.block));
            }
            var renderer = minecraft.getEntityRenderDispatcher().getRenderer(preview);
            if (renderer == null) return false;
            EntityRenderState state = renderer.createRenderState(preview, 0.0F);
            preparePortrait(state);
            pending = new Bake(slot, key, state.boundingBoxWidth, state.boundingBoxHeight, (pose, nodes, camera) ->
                    minecraft.getEntityRenderDispatcher().submit(state, camera, 0, 0, 0, pose, nodes));
        } catch (RuntimeException exception) {
            LOGGER.warn("Could not extract radar icon for {}", key, exception);
        }
        return false;
    }

    /// 直接复用规范化的 BlockState 和 EntityType，避免为每个普通实体逐帧分配缓存键。
    private static @Nullable Object iconKey(Entity entity) {
        return switch (entity) {
            case FallingBlockEntity falling -> blockKey(falling.getBlockState());
            case PrimedTnt tnt -> blockKey(tnt.getBlockState());
            case Display.BlockDisplay display -> {
                var state = display.blockRenderState();
                yield blockKey(state == null ? null : state.blockState());
            }
            case AbstractMinecart cart -> new MinecartIcon(cart.getType(), cart.getDisplayBlockState());
            default -> entity.getType();
        };
    }

    /// 展示实体首次同步前还没有状态，空展示也不应消耗本帧的烘焙名额。
    static @Nullable BlockState blockKey(@Nullable BlockState block) {
        return block == null || block.isAir() ? null : block;
    }

    /// 使用展示用方块模型，避免把首个实体所在位置的光照、随机贴图或 TNT 闪烁烘进图集。
    private static @Nullable Bake blockIcon(Minecraft minecraft, RadarIconCache.Slot slot, BlockState block) {
        var model = new BlockModelRenderState();
        minecraft.getBlockModelResolver().update(model, block, DisplayRenderer.BLOCK_DISPLAY_CONTEXT);
        if (model.isEmpty()) return null;
        return new Bake(slot, block, 1.0F, 1.0F, (pose, nodes, camera) -> {
            pose.translate(-0.5F, 0.0F, -0.5F);
            model.submit(pose, nodes, LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
        });
    }

    /// 仅构造客户端样本，不加入世界、不 tick，也不调用会随机分配装备的 finalizeSpawn。
    private static @Nullable Entity createPreview(EntityType<?> type, ClientLevel level) {
        Entity preview = type.create(level, PREVIEW);
        if (preview == null || preview.isAddedToLevel()) return null;
        // 部分渲染器会按 ID 或 UUID 选择外观；未加入世界的实体也需要非零 ID。
        UUID id = UUID.nameUUIDFromBytes(("aleeve_atlas/radar/" + EntityType.getKey(type))
                .getBytes(StandardCharsets.UTF_8));
        preview.setId(id.hashCode() | Integer.MIN_VALUE);
        preview.setUUID(id);
        preview.getRandom().setSeed(id.getLeastSignificantBits());
        preview.setYRot(0.0F);
        preview.setXRot(0.0F);
        preview.setOldPosAndRot();
        return preview;
    }

    static void preparePortrait(EntityRenderState state) {
        state.lightCoords = LightCoordsUtil.FULL_BRIGHT;
        state.nameTag = null;
        state.scoreText = null;
        state.nameTagAttachment = null;
        state.shadowPieces.clear();
        state.leashStates = null;
        state.passengerOffset = null;
        state.displayFireAnimation = false;
        state.outlineColor = 0;
        state.isInvisible = false;
        if (state instanceof ItemFrameRenderState frame) {
            frame.direction = Direction.NORTH;
        } else if (state instanceof PaintingRenderState painting) {
            painting.direction = Direction.NORTH;
            Arrays.fill(painting.lightCoordsPerBlock, LightCoordsUtil.FULL_BRIGHT);
        }
        if (state instanceof LivingEntityRenderState living) {
            living.bodyRot = 180.0F;
            living.xRot = living.yRot = 0.0F;
            living.walkAnimationSpeed = living.walkAnimationPos = 0.0F;
            living.deathTime = 0.0F;
            living.hasRedOverlay = false;
            living.isUpsideDown = false;
            living.isInvisibleToPlayer = false;
        }
    }

    /// 在 GUI 光照生效、世界渲染结束后烘焙。下一帧起只需提交图集四边形。
    public static void prepareFrame() {
        CACHE.nextFrame();
        Bake bake = pending;
        if (bake == null) return;
        pending = null;
        try {
            if (atlas == null) atlas = new RadarIconAtlas();
            bake.slot.ready = atlas.bake(bake.slot.index, bake.width, bake.height, bake.model);
        } catch (RuntimeException exception) {
            LOGGER.warn("Could not bake radar icon for {}", bake.key, exception);
        }
    }

    @SubscribeEvent
    public static void onResourceReload(ClientResourceLoadFinishedEvent event) {
        clear();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    private static void clear() {
        pending = null;
        CACHE.clear();
        if (atlas != null) {
            atlas.close();
            atlas = null;
        }
    }

    record MinecartIcon(EntityType<?> type, BlockState block) {
    }

    private record Bake(RadarIconCache.Slot slot, Object key, float width, float height, RadarIconAtlas.Model model) {
    }
}
