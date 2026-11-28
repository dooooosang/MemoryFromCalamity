package com.kun.memorycraft.client;

import com.kun.memorycraft.MemoryCraftMod;
import com.kun.memorycraft.entity.BeamEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * 光束的渲染器。
 *
 * <p>画法：把 {@code +Z} 轴旋转到光束方向，沿 Z 轴铺两组互相垂直的面片，
 * 每组再叠一层「外晕 + 内核」，两个端点用顶点 alpha 做淡出。</p>
 *
 * <p><b>为什么不用 {@code RenderType.lightning()}</b>：它的 composite state 里
 * output 是 {@code WEATHER_TARGET}——顶点会被画进「天气」的独立帧缓冲，
 * 而不是主画面。模组在实体渲染阶段用它，结果基本等于把东西画进一个会被清空/覆盖的离屏缓冲，
 * 表现就是「有时看得见、有时什么都看不到」。它不是给你做光束用的。</p>
 *
 * <p>现在用的是 {@link RenderType#entityTranslucentEmissive}：写主画面、不写深度、关闭背面剔除、
 * 不受光照影响，正好适合做发光体。</p>
 */
@Mod.EventBusSubscriber(modid = MemoryCraftMod.MOD_ID,
        bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class BeamRenderer extends EntityRenderer<BeamEntity> {

    /** 光束外晕半径（格） */
    private static final float RADIUS = 0.14F;
    /** 内核半径占外晕的比例 */
    private static final float CORE_SCALE = 0.35F;
    /** 未经混合的基础色：青蓝色 */
    private static final float RED = 0.55F;
    private static final float GREEN = 0.9F;
    private static final float BLUE = 1.0F;
    /** 不透明度上限 */
    private static final float MAX_ALPHA = 0.9F;

    /** 光束贴图：横向是柔和的高斯衰减，纵向均匀 */
    private static final ResourceLocation BEAM_TEXTURE =
            new ResourceLocation(MemoryCraftMod.MOD_ID, "textures/entity/beam.png");

    public BeamRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(BeamEntity.BEAM.get(), BeamRenderer::new);
    }

    @Override
    public void render(BeamEntity beam, float entityYaw, float partialTick, PoseStack pose,
                       MultiBufferSource buffer, int packedLight) {
        Vec3 direction = beam.getBeamDirection();
        float length = beam.getBeamLength();
        // 同步数据还没到客户端时长度是 0，直接跳过，避免画出退化图元
        if (length <= 0.0F || direction.lengthSqr() < 1.0E-6D) {
            return;
        }

        // 生命进度 0 → 1，用来整体淡出
        float progress = Math.min(1.0F, (beam.tickCount + partialTick) / (float) BeamEntity.LIFE_TICKS);
        float alpha = MAX_ALPHA * (1.0F - progress);

        pose.pushPose();
        // 把 +Z 轴转到光束方向，之后的几何体就沿 Z 轴铺开
        pose.mulPose(new Quaternionf().rotateTo(0.0F, 0.0F, 1.0F,
                (float) direction.x, (float) direction.y, (float) direction.z));

        VertexConsumer vertices = buffer.getBuffer(RenderType.entityTranslucentEmissive(BEAM_TEXTURE));
        Matrix4f matrix = pose.last().pose();

        // 两组互相垂直的面片：0° 和 90°
        for (int i = 0; i < 2; i++) {
            float angle = i * 90.0F * Mth.DEG_TO_RAD;
            float dirX = Mth.cos(angle);
            float dirY = Mth.sin(angle);

            // 外层：宽、暗，负责光晕
            emitQuad(vertices, matrix, dirX, dirY, RADIUS, length, alpha * 0.6F);
            // 内层：窄、亮，负责「核心」
            emitQuad(vertices, matrix, dirX, dirY, RADIUS * CORE_SCALE, length, alpha);
        }

        pose.popPose();
    }

    /**
     * 画一张从 z=0 延伸到 z=length 的面片。
     *
     * <p>{@code entityTranslucentEmissive} 关闭了背面剔除，所以每张只需要画一次，
     * 从正反两面都能看到。</p>
     *
     * <p><b>顶点必须填满格式里的所有元素</b>：{@code NEW_ENTITY} 是
     * Position / Color / UV0 / UV1(overlay) / UV2(light) / <b>Normal</b> / Padding。
     * 少填一个，{@code endVertex()} 就会抛「Not filled all elements of the vertex」。
     * 发光 shader 虽然不用法线，格式里要求了就必须给。</p>
     */
    private static void emitQuad(VertexConsumer vertices, Matrix4f matrix,
                                 float dirX, float dirY, float radius,
                                 float length, float alpha) {
        float offsetX = dirX * radius;
        float offsetY = dirY * radius;
        // 面片所在平面是「Z 轴 + 偏移方向」，法线就是偏移方向在 XY 平面里转 90°
        float normalX = -dirY;
        float normalY = dirX;

        // u 横跨宽度（贴图的柔边），v 沿长度方向（贴图纵向均匀，所以 0~1 即可）
        vertices.vertex(matrix, offsetX, offsetY, 0.0F)
                .color(RED, GREEN, BLUE, alpha)
                .uv(1.0F, 0.0F)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT)
                .normal(normalX, normalY, 0.0F)
                .endVertex();
        vertices.vertex(matrix, -offsetX, -offsetY, 0.0F)
                .color(RED, GREEN, BLUE, alpha)
                .uv(0.0F, 0.0F)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT)
                .normal(normalX, normalY, 0.0F)
                .endVertex();
        vertices.vertex(matrix, -offsetX, -offsetY, length)
                .color(RED, GREEN, BLUE, 0.0F)
                .uv(0.0F, 1.0F)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT)
                .normal(normalX, normalY, 0.0F)
                .endVertex();
        vertices.vertex(matrix, offsetX, offsetY, length)
                .color(RED, GREEN, BLUE, 0.0F)
                .uv(1.0F, 1.0F)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT)
                .normal(normalX, normalY, 0.0F)
                .endVertex();
    }

    @Override
    public ResourceLocation getTextureLocation(BeamEntity entity) {
        return BEAM_TEXTURE;
    }
}
