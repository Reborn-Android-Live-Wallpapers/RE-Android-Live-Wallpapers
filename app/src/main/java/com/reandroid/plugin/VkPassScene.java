package com.reandroid.plugin;

import android.content.Context;
import android.util.Log;

import com.reandroid.utils.AssetLoader;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 场景描述：pass 列表 + 缓冲/纹理。
 *
 * <p>由 {@link VkPassRendererDelegate#buildScene} 填写，之后 {@link #commit()} 一次性交给 native。
 */
public final class VkPassScene {

    /** 采样器过滤方式，数值同 Vulkan 的 VkFilter。 */
    public static final int FILTER_NEAREST = 0;

    public static final int FILTER_LINEAR = 1;

    /** 采样器寻址方式，数值同 Vulkan 的 VkSamplerAddressMode。 */
    public static final int ADDRESS_REPEAT = 0;

    public static final int ADDRESS_MIRRORED_REPEAT = 1;
    public static final int ADDRESS_CLAMP_TO_EDGE = 2;

    private final long handle;
    private final Context context;
    private final List<VkPass> passes = new ArrayList<>();

    VkPassScene(long handle, Context context) {
        this.handle = handle;
        this.context = context;
    }

    public VkPass add(VkPass pass) {
        passes.add(pass);
        return pass;
    }

    public void setClearColor(float r, float g, float b, float a) {
        VkPassNative.nSetClearColor(handle, r, g, b, a);
    }

    public void createBuffer(String name, int strideBytes, int capacityVertices, boolean dynamic) {
        VkPassNative.nCreateBuffer(handle, name, strideBytes, capacityVertices, dynamic);
    }

    public void createIndexBuffer(String name, int capacityIndices) {
        VkPassNative.nCreateDataBuffer(handle, name, Short.BYTES, capacityIndices, true);
    }

    public void createUniformBuffer(String name, int capacityBytes) {
        VkPassNative.nCreateDataBuffer(handle, name, 1, capacityBytes, false);
    }

    public void createRenderTarget(String name, float scale) {
        VkPassNative.nCreateRenderTarget(handle, name, scale);
    }

    public void createTexture(String name) {
        VkPassNative.nCreateTexture(handle, name);
    }

    /**
     * 建纹理并指定采样方式。默认是 {@link #FILTER_LINEAR} + {@link #ADDRESS_CLAMP_TO_EDGE}。
     *
     * <p>纹理图集和不希望被平滑的近景精灵用 {@code NEAREST}；需要平铺的用 {@code REPEAT}
     * （GLES 侧对应 {@code GL_REPEAT}）。
     */
    public void createTexture(String name, int filter, int addressMode) {
        createTexture(name, filter, filter, addressMode);
    }

    /** 最小/放大用不同的过滤方式（GLES 的 {@code GL_TEXTURE_MIN_FILTER} / {@code MAG_FILTER}）。 */
    public void createTexture(String name, int minFilter, int magFilter, int addressMode) {
        VkPassNative.nCreateTexture(handle, name);
        VkPassNative.nSetTextureSampler(handle, name, minFilter, magFilter, addressMode);
    }

    /** 之后改采样方式：只换 sampler，已上传的像素不动。 */
    public void setTextureSampler(String name, int filter, int addressMode) {
        setTextureSampler(name, filter, filter, addressMode);
    }

    public void setTextureSampler(String name, int minFilter, int magFilter, int addressMode) {
        VkPassNative.nSetTextureSampler(handle, name, minFilter, magFilter, addressMode);
    }

    public void setTexture(String name, int[] argb, int width, int height) {
        VkPassNative.nSetTexture(handle, name, argb, width, height);
    }

    public void setMaskTexture(String name, byte[] red, int width, int height) {
        VkPassNative.nSetTextureBytes(handle, name, red, width, height, false);
    }

    public void setAstcTexture(String name, byte[] blocks, int width, int height) {
        VkPassNative.nSetTextureBytes(handle, name, blocks, width, height, true);
    }

    void commit() {
        Set<String> shaderPaths = new HashSet<>();
        for (VkPass pass : passes) {
            registerShader(shaderPaths, pass.vsAsset);
            registerShader(shaderPaths, pass.fsAsset);
            int[] factors = pass.resolveBlendFactors();
            pass.index = VkPassNative.nAddPass(
                    handle,
                    pass.vsAsset,
                    pass.fsAsset,
                    pass.attribSizes,
                    pass.strideBytes,
                    pass.topology,
                    pass.blendMode != VkPass.BLEND_NONE,
                    factors[0],
                    factors[1],
                    factors[2],
                    factors[3],
                    pass.pushConstantBytes,
                    pass.bufferName,
                    pass.vertexCount,
                    pass.clear,
                    pass.depthTest,
                    pass.depthWrite);
            for (VkPass.TextureBinding texture : pass.textures) {
                VkPassNative.nBindTexture(handle, pass.index, texture.binding, texture.name);
            }
            if (pass.indexBufferName != null || pass.uniformBufferName != null) {
                VkPassNative.nBindBuffers(
                        handle, pass.index, pass.indexBufferName, pass.uniformBufferName);
            }
            if (pass.postProcessTarget != null) {
                VkPassNative.nConfigurePostProcess(handle, pass.index, pass.postProcessTarget);
            }
        }
    }

    private void registerShader(Set<String> shaderPaths, String path) {
        if (path == null || path.isEmpty() || !shaderPaths.add(path)) return;
        byte[] code;
        try {
            code = AssetLoader.readBytes(context, path);
        } catch (IllegalStateException e) {
            Log.e("VkPassScene", "Cannot load Vulkan shader " + path, e);
            return;
        }
        VkPassNative.nRegisterShader(handle, path, code);
    }

    /** GLES 的四种混合模式翻译成 VkBlendFactor 数值。 */
    static int[] blendFactors(int blendMode) {
        switch (blendMode) {
            case VkPass.BLEND_ALPHA:
                return new int[] {6, 7, 1, 7}; // SRC_ALPHA, ONE_MINUS_SRC_ALPHA
            case VkPass.BLEND_ADDITIVE:
                return new int[] {6, 1, 1, 1}; // SRC_ALPHA, ONE
            case VkPass.BLEND_PREMULTIPLIED:
                return new int[] {1, 7, 1, 7}; // ONE, ONE_MINUS_SRC_ALPHA
            case VkPass.BLEND_NONE:
            default:
                return new int[] {0, 0, 0, 0};
        }
    }
}
