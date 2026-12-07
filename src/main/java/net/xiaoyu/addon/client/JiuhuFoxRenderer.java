package net.xiaoyu.addon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.xiaoyu.addon.entity.JiuhuFoxEntity;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.cache.object.GeoCube;
import software.bernie.geckolib.cache.object.GeoQuad;
import software.bernie.geckolib.cache.object.GeoVertex;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;
import software.bernie.geckolib.util.RenderUtil;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 酒狐 winefox 模型的实体渲染器。
 *
 * <p>缩放必须跟车万女仆一致：模型包 {@code geckolib/maid_model.json} 里给
 * {@code geckolib:winefox} 写的是 {@code "render_entity_scale": 0.65}，
 * {@code GeckoEntityMaidRenderer} 就是拿这个值去缩放的。我们固定成 0.65，
 * 否则模型会比女仆里看到的大 1/0.65 ≈ 1.54 倍。
 *
 * <p>GeckoLib 4 的 {@code GeoRenderer} 没有 {@code scaleWidth/scaleHeight/scaleDepth} 字段，
 * 缩放只能覆写 {@link #scaleModelForRender}。
 */
public class JiuhuFoxRenderer extends GeoEntityRenderer<JiuhuFoxEntity> {

    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath("xiaoyu", "textures/entity/jiuhu/jiuhu_fox.png");

    /** 与车万女仆模型包里的 {@code render_entity_scale} 保持一致。 */
    private static final float MODEL_SCALE = 0.65F;

    /**
     * 两个骨架各自的脑袋根骨：{@code AllHead} 是本体（女仆形），
     * {@code AllHead2} 是残留血量的 FOX 小狐狸那一套。藏头要把整棵子树都藏掉，
     * 否则头发（Hair → BaseHair/SideHair/LongHair…）和耳朵（Ear → Left_ear/Right_ear）
     * 还会挂在原地。
     */
    private static final String[] HEAD_ROOTS = {"AllHead", "AllHead2"};

    /**
     * 按骨骼实例缓存预烘焙后的静态 Cube 顶点与法线（模型资源重载后旧 GeoBone 自动随 WeakHashMap 回收）。
     * 消除 GeckoLib 默认每帧每 Cube 的 PoseStack.pushPose + 3 次 Quaternionf + Matrix4f + 6 次 Vector3f + 24 次 Vector4f 分配。
     */
    private static final Map<GeoBone, BakedBoneGeometry> BAKED_BONE_CACHE = new WeakHashMap<>();

    private final Quaternionf scratchQuat = new Quaternionf();
    private final Vector3f scratchNormal = new Vector3f();
    private final Vector4f scratchPos = new Vector4f();

    public JiuhuFoxRenderer(EntityRendererProvider.Context context) {
        super(context, new JiuhuFoxModel());
        this.shadowRadius = 0.4F;
        // 手持物：原版 PlayerRenderer 自带的那层被我们整只接管后不再执行，得自己补一层
        addRenderLayer(new JiuhuHeldItemLayer(this));
    }

    @Override
    public void scaleModelForRender(float widthScale, float heightScale, PoseStack poseStack,
            JiuhuFoxEntity animatable, BakedGeoModel model, boolean isReRender, float partialTick,
            int packedLight, int packedOverlay) {
        if (!isReRender) {
            poseStack.scale(MODEL_SCALE, MODEL_SCALE, MODEL_SCALE);
        }
        super.scaleModelForRender(widthScale, heightScale, poseStack, animatable, model, isReRender,
                partialTick, packedLight, packedOverlay);
    }

    /**
     * 第一人称藏头：相机就在头骨里，不藏的话头发糊满屏幕（小鱼 m03159）。
     *
     * <p>只藏**正在画的那一份**，画完立刻还原——模型实例是所有酒狐共用的，
     * 不还原的话旁边第三人称的酒狐也会缺头。
     */
    @Override
    public void preRender(PoseStack poseStack, JiuhuFoxEntity animatable, BakedGeoModel model,
            MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender, float partialTick,
            int packedLight, int packedOverlay, int colour) {
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick,
                packedLight, packedOverlay, colour);
        if (animatable.isHeadHidden()) {
            applyHeadHidden(model, true);
        }
    }

    @Override
    public void postRender(PoseStack poseStack, JiuhuFoxEntity animatable, BakedGeoModel model,
            MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender, float partialTick,
            int packedLight, int packedOverlay, int colour) {
        // 无条件还原：即使这一帧没藏，也把它当作上一次可能没还原的兜底
        applyHeadHidden(model, false);
        super.postRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick,
                packedLight, packedOverlay, colour);
    }

    private static void applyHeadHidden(BakedGeoModel model, boolean hidden) {
        for (String name : HEAD_ROOTS) {
            model.getBone(name).ifPresent(bone -> setTreeHidden(bone, hidden));
        }
    }

    private static void setTreeHidden(GeoBone bone, boolean hidden) {
        bone.setHidden(hidden);
        List<GeoBone> children = bone.getChildBones();
        for (int i = 0, n = children.size(); i < n; i++) {
            setTreeHidden(children.get(i), hidden);
        }
    }

    @Override
    public void renderRecursively(PoseStack poseStack, JiuhuFoxEntity animatable, GeoBone bone,
            RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
            boolean isReRender, float partialTick, int packedLight, int packedOverlay, int colour) {
        if (bone.isTrackingMatrices()) {
            super.renderRecursively(poseStack, animatable, bone, renderType, bufferSource, buffer,
                    isReRender, partialTick, packedLight, packedOverlay, colour);
            return;
        }
        poseStack.pushPose();
        RenderUtil.translateMatrixToBone(poseStack, bone);
        RenderUtil.translateToPivotPoint(poseStack, bone);

        float rotZ = bone.getRotZ();
        if (rotZ != 0.0F) {
            poseStack.mulPose(this.scratchQuat.rotationZ(rotZ));
        }
        float rotY = bone.getRotY();
        if (rotY != 0.0F) {
            poseStack.mulPose(this.scratchQuat.rotationY(rotY));
        }
        float rotX = bone.getRotX();
        if (rotX != 0.0F) {
            poseStack.mulPose(this.scratchQuat.rotationX(rotX));
        }

        float sx = bone.getScaleX();
        float sy = bone.getScaleY();
        float sz = bone.getScaleZ();
        if (sx == 0.0F && sy == 0.0F && sz == 0.0F && "FOX".equals(bone.getName())) {
            poseStack.popPose();
            return;
        }
        if (sx != 1.0F || sy != 1.0F || sz != 1.0F) {
            poseStack.scale(sx, sy, sz);
        }

        RenderUtil.translateAwayFromPivotPoint(poseStack, bone);
        buffer = checkAndRefreshBuffer(isReRender, buffer, bufferSource, renderType);
        renderCubesOfBone(poseStack, bone, buffer, packedLight, packedOverlay, colour);

        if (!isReRender) {
            List<GeoRenderLayer<JiuhuFoxEntity>> layers = getRenderLayers();
            for (int i = 0, n = layers.size(); i < n; i++) {
                layers.get(i).renderForBone(poseStack, animatable, bone, renderType,
                        bufferSource, buffer, partialTick, packedLight, packedOverlay);
            }
        }

        renderChildBones(poseStack, animatable, bone, renderType, bufferSource, buffer,
                isReRender, partialTick, packedLight, packedOverlay, colour);
        poseStack.popPose();
    }

    @Override
    public void renderChildBones(PoseStack poseStack, JiuhuFoxEntity animatable, GeoBone bone,
            RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
            boolean isReRender, float partialTick, int packedLight, int packedOverlay, int colour) {
        if (bone.isHidingChildren()) {
            return;
        }
        List<GeoBone> children = bone.getChildBones();
        for (int i = 0, n = children.size(); i < n; i++) {
            renderRecursively(poseStack, animatable, children.get(i), renderType, bufferSource, buffer,
                    isReRender, partialTick, packedLight, packedOverlay, colour);
        }
    }

    @Override
    public void renderCubesOfBone(PoseStack poseStack, GeoBone bone, VertexConsumer buffer,
            int packedLight, int packedOverlay, int colour) {
        if (bone.isHidden()) {
            return;
        }
        BakedBoneGeometry geometry = BAKED_BONE_CACHE.get(bone);
        if (geometry == null) {
            geometry = BakedBoneGeometry.bake(bone);
            BAKED_BONE_CACHE.put(bone, geometry);
        }
        int quadCount = geometry.quadCount;
        if (quadCount == 0) {
            return;
        }
        PoseStack.Pose pose = poseStack.last();
        Matrix4f poseMat = pose.pose();
        Matrix3f normalMat = pose.normal();
        float[] normals = geometry.normals;
        byte[] flatMasks = geometry.flatMasks;
        int[] vertexCounts = geometry.vertexCounts;
        float[] verts = geometry.vertices;
        Vector3f nOut = this.scratchNormal;
        Vector4f pOut = this.scratchPos;

        int vIdx = 0;
        for (int q = 0; q < quadCount; q++) {
            int nBase = q * 3;
            normalMat.transform(normals[nBase], normals[nBase + 1], normals[nBase + 2], nOut);
            float nx = nOut.x;
            float ny = nOut.y;
            float nz = nOut.z;
            int mask = flatMasks[q];
            if (mask != 0) {
                if ((mask & 1) != 0 && nx < 0.0F) {
                    nx = -nx;
                }
                if ((mask & 2) != 0 && ny < 0.0F) {
                    ny = -ny;
                }
                if ((mask & 4) != 0 && nz < 0.0F) {
                    nz = -nz;
                }
            }
            int vCount = vertexCounts[q];
            for (int v = 0; v < vCount; v++) {
                poseMat.transform(verts[vIdx], verts[vIdx + 1], verts[vIdx + 2], 1.0F, pOut);
                buffer.addVertex(pOut.x, pOut.y, pOut.z, colour,
                        verts[vIdx + 3], verts[vIdx + 4],
                        packedOverlay, packedLight, nx, ny, nz);
                vIdx += 5;
            }
        }
    }

    @Override
    public ResourceLocation getTextureLocation(JiuhuFoxEntity animatable) {
        return TEXTURE;
    }

    private static final class BakedBoneGeometry {
        static final BakedBoneGeometry EMPTY = new BakedBoneGeometry(0, new float[0], new byte[0], new int[0], new float[0]);

        final int quadCount;
        final float[] normals;
        final byte[] flatMasks;
        final int[] vertexCounts;
        final float[] vertices;

        private BakedBoneGeometry(int quadCount, float[] normals, byte[] flatMasks, int[] vertexCounts, float[] vertices) {
            this.quadCount = quadCount;
            this.normals = normals;
            this.flatMasks = flatMasks;
            this.vertexCounts = vertexCounts;
            this.vertices = vertices;
        }

        static BakedBoneGeometry bake(GeoBone bone) {
            List<GeoCube> cubes = bone.getCubes();
            if (cubes.isEmpty()) {
                return EMPTY;
            }
            int quadCount = 0;
            int totalVertices = 0;
            for (int i = 0, n = cubes.size(); i < n; i++) {
                GeoQuad[] quads = cubes.get(i).quads();
                for (GeoQuad quad : quads) {
                    if (quad != null && quad.vertices() != null && quad.vertices().length > 0) {
                        quadCount++;
                        totalVertices += quad.vertices().length;
                    }
                }
            }
            if (quadCount == 0) {
                return EMPTY;
            }
            float[] normals = new float[quadCount * 3];
            byte[] flatMasks = new byte[quadCount];
            int[] vertexCounts = new int[quadCount];
            float[] vertices = new float[totalVertices * 5];

            int qIdx = 0;
            int vIdx = 0;
            for (int i = 0, n = cubes.size(); i < n; i++) {
                GeoCube cube = cubes.get(i);
                PoseStack bakeStack = new PoseStack();
                RenderUtil.translateToPivotPoint(bakeStack, cube);
                RenderUtil.rotateMatrixAroundCube(bakeStack, cube);
                RenderUtil.translateAwayFromPivotPoint(bakeStack, cube);
                Matrix4f cubePose = bakeStack.last().pose();
                Matrix3f cubeNormal = bakeStack.last().normal();

                Vec3 size = cube.size();
                byte flatMask = (byte) (((size.y == 0.0D || size.z == 0.0D) ? 1 : 0)
                        | ((size.x == 0.0D || size.z == 0.0D) ? 2 : 0)
                        | ((size.x == 0.0D || size.y == 0.0D) ? 4 : 0));

                for (GeoQuad quad : cube.quads()) {
                    if (quad == null || quad.vertices() == null || quad.vertices().length == 0) {
                        continue;
                    }
                    Vector3f qn = cubeNormal.transform(new Vector3f(quad.normal()));
                    normals[qIdx * 3] = qn.x;
                    normals[qIdx * 3 + 1] = qn.y;
                    normals[qIdx * 3 + 2] = qn.z;
                    flatMasks[qIdx] = flatMask;

                    GeoVertex[] quadVerts = quad.vertices();
                    vertexCounts[qIdx] = quadVerts.length;
                    for (GeoVertex gv : quadVerts) {
                        Vector3f pos = gv.position();
                        Vector4f tp = cubePose.transform(new Vector4f(pos.x(), pos.y(), pos.z(), 1.0F));
                        vertices[vIdx] = tp.x;
                        vertices[vIdx + 1] = tp.y;
                        vertices[vIdx + 2] = tp.z;
                        vertices[vIdx + 3] = gv.texU();
                        vertices[vIdx + 4] = gv.texV();
                        vIdx += 5;
                    }
                    qIdx++;
                }
            }
            return new BakedBoneGeometry(quadCount, normals, flatMasks, vertexCounts, vertices);
        }
    }
}
