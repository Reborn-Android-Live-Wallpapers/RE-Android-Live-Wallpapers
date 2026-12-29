package com.reandroid.plugin;

import java.nio.ByteBuffer;

/** 每帧数据入口：动态 buffer 与 push constant。 */
public final class VkPassFrame {

    private final long handle;

    VkPassFrame(long handle) {
        this.handle = handle;
    }

    public void upload(String bufferName, ByteBuffer vertices) {
        upload(bufferName, vertices, vertices.capacity());
    }

    public void upload(String bufferName, ByteBuffer vertices, int bytes) {
        VkPassNative.nUploadBuffer(handle, bufferName, vertices, bytes);
    }

    public void pushConstants(VkPass pass, float[] values) {
        if (pass.index >= 0) {
            VkPassNative.nSetPushConstants(handle, pass.index, values);
        }
    }

    public void setVertexCount(VkPass pass, int vertexCount) {
        if (pass.index >= 0) {
            VkPassNative.nSetVertexCount(handle, pass.index, vertexCount);
        }
    }

    /** Returns whether post-processing can run for this frame. */
    public boolean setPostProcessing(String sceneTarget, boolean enabled) {
        return VkPassNative.nSetPostProcessing(handle, sceneTarget, enabled);
    }

    /** Uses the draw order supplied by the scene for this frame. */
    public void beginDraws() {
        VkPassNative.nBeginDraws(handle);
    }

    public void draw(VkPass pass, int first, int count, float[] pushConstants) {
        if (pass.index >= 0 && count > 0) {
            VkPassNative.nQueueDraw(handle, pass.index, first, count, pushConstants);
        }
    }

    public boolean hasTexture(String name) {
        return VkPassNative.nHasTexture(handle, name);
    }
}
