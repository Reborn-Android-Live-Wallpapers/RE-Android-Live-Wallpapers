#pragma once

#ifndef LOG_TAG
#define LOG_TAG "VkPass"
#endif

#include "vk_common.h"

#include <array>
#include <chrono>
#include <map>
#include <unordered_map>
#include <utility>

/*
 * 通用 Vulkan pass 渲染器。
 *
 * 原来每个壁纸的 *vk_jni.cpp 都各写一遍帧循环、纹理上传、pipeline/descriptor 创建与
 * 命令录制。这里把这些收进一份实现，壁纸只声明“几个 pass + 顶点布局 + 每帧数据”。
 *
 */

struct VkPassDesc {
    std::string vsPath;
    std::string fsPath;
    std::vector<uint32_t> attribSizes; // location 0..n-1 的分量数（float）
    uint32_t strideBytes = 0;
    bool triangleStrip = true;
    /** 0 = strip, 1 = triangle list, 2 = point list, 3 = line list, 4 = fan（与 Java 常量一致）。 */
    uint32_t primitive = 0;
    bool blendEnable = false;
    uint32_t srcColor = 0; // VkBlendFactor
    uint32_t dstColor = 0;
    uint32_t srcAlpha = 0;
    uint32_t dstAlpha = 0;
    uint32_t pushConstantBytes = 0; // <= 128
    std::string bufferName;
    std::string indexBufferName;
    std::string uniformBufferName;
    bool postProcess = false;
    std::string outputTarget;
    uint32_t vertexCount = 0;
    bool clear = true;
    /** 深度测试/写入；任一为 true 时渲染器会申请深度缓冲。 */
    bool depthTest = false;
    bool depthWrite = false;
    float clearColor[4] = {0.0f, 0.0f, 0.0f, 0.0f};
    std::vector<std::pair<uint32_t, std::string>> textures; // binding -> texture name
};

class VkPassRenderer : public VkRendererBase<VkPassRenderer> {
public:
    ~VkPassRenderer() override = default;

    void registerShader(std::string path, std::vector<uint32_t> code);
    int addPass(VkPassDesc desc);
    void setClearColor(float r, float g, float b, float a);
    void createBuffer(const std::string& name, uint32_t strideBytes,
                      uint32_t capacityVertices, bool dynamic,
                      VkBufferUsageFlags usage = VK_BUFFER_USAGE_VERTEX_BUFFER_BIT);
    void bindBuffers(int passIndex, std::string indices, std::string uniforms);
    void createRenderTarget(const std::string& name, float scale);
    void configurePostProcess(int passIndex, std::string target);
    bool setPostProcessing(const std::string& scene, bool enabled);
    void beginDraws();
    void queueDraw(int passIndex, uint32_t first, uint32_t count, const float* push, size_t floats);
    void createTexture(const std::string& name);
    /** 采样器配置；数值是 Vulkan 的 VkFilter / VkSamplerAddressMode。 */
    void setTextureSampler(const std::string& name, uint32_t minFilter, uint32_t magFilter,
                           uint32_t addressMode);
    void bindTexture(int passIndex, uint32_t binding, const std::string& name);
    void setTexturePixels(const std::string& name, const int32_t* argb,
                          uint32_t width, uint32_t height);
    void setTextureBytes(const std::string& name, const void* pixels, size_t length,
                         uint32_t width, uint32_t height, VkFormat format);
    bool hasTexture(const std::string& name);
    void uploadBuffer(const std::string& name, const void* data, size_t bytes);
    void setPushConstants(int passIndex, const float* values, size_t floatCount);
    void setVertexCount(int passIndex, uint32_t vertexCount);

    void drawFrame();
    /** Whether the swapchain is currently ready to receive a normally rendered frame. */
    bool isDrawable();

    bool createOrUpdateSurface(JNIEnv* env, jobject surface, int width, int height);
    void onSurfaceDestroyed();
    void destroy();

    // ── VkRendererBase CRTP hooks（基类要求 public）──
    bool onDeviceCreated();
    bool createPipelinesLocked();
    bool onSwapchainCreated();
    bool isSceneReadyLocked() const;
    void destroyTexturesLocked();
    void destroyPipelinesLocked();
    void recordCommandBuffersLocked(int /*w*/, int /*h*/) {}

private:
    struct BufferEntry {
        VkBuffer buffer = VK_NULL_HANDLE;
        VkDeviceMemory memory = VK_NULL_HANDLE;
        VkDeviceSize size = 0;
        uint32_t strideBytes = 0;
        uint32_t capacityVertices = 0;
        bool dynamic = false;
        VkBufferUsageFlags usage = VK_BUFFER_USAGE_VERTEX_BUFFER_BIT;
        void* mapped = nullptr;
        // Keep the last upload so device recreation can restore the buffer.
        std::vector<uint8_t> contents;
        size_t dirtyBytes = 0;
    };

    struct TextureEntry {
        VkImage image = VK_NULL_HANDLE;
        VkDeviceMemory memory = VK_NULL_HANDLE;
        VkImageView view = VK_NULL_HANDLE;
        VkSampler sampler = VK_NULL_HANDLE;
        // 上传成功后**不清空**：surface 销毁时纹理要能重新上传
        std::vector<uint8_t> pending;
        VkFormat format = VK_FORMAT_R8G8B8A8_UNORM;
        uint32_t pendingWidth = 0;
        uint32_t pendingHeight = 0;
        /** 有新像素、还没上传。surface 重建时全部 pending 无条件重传。 */
        bool dirty = false;
        // 纹理图集/近景精灵要 NEAREST，重复平铺要 REPEAT；默认与旧行为一致
        VkFilter minFilter = VK_FILTER_LINEAR;
        VkFilter magFilter = VK_FILTER_LINEAR;
        VkSamplerAddressMode addressMode = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    };

    struct PassRuntime {
        VkPipeline pipeline = VK_NULL_HANDLE;
        VkPipeline offscreenPipeline = VK_NULL_HANDLE;
        VkPipelineLayout layout = VK_NULL_HANDLE;
        VkDescriptorSet descriptors = VK_NULL_HANDLE;
        std::vector<float> push;
    };

    struct RenderTarget {
        float scale = 1.0f;
        VkExtent2D extent{};
        VkImage image = VK_NULL_HANDLE;
        VkDeviceMemory memory = VK_NULL_HANDLE;
        VkImageView view = VK_NULL_HANDLE;
        VkFramebuffer framebuffer = VK_NULL_HANDLE;
    };

    struct Draw {
        int passIndex;
        uint32_t first;
        uint32_t count;
        std::array<float, 32> push{};
        size_t pushFloats = 0;
    };

    bool createBufferLocked(const std::string& name, BufferEntry& entry);
    void destroyBufferLocked(BufferEntry& entry);
    /** force=true：surface 重建后无条件重传所有 pending；false：只传有新像素的。 */
    bool uploadPendingTexturesLocked(bool force);
    void destroyTextureLocked(TextureEntry& texture);
    void refreshDescriptorsLocked();
    VkShaderModule createShaderModuleLocked(const std::string& path);
    VkPipeline createPipelineLocked(const VkPassDesc& pass, VkPipelineLayout layout,
                                    bool offscreen);
    bool createRenderTargetsLocked();
    void destroyRenderTargetsLocked();
    void beginTargetLocked(VkCommandBuffer cmd, uint32_t imageIndex, const RenderTarget* target);
    void recordDrawLocked(VkCommandBuffer cmd, size_t index, bool offscreen,
                          uint32_t first, uint32_t count, const float* push, size_t pushFloats);
    VkResult recordFrameLocked(VkCommandBuffer cmd, uint32_t imageIndex);
    void destroyPresentSemaphoresLocked();
    void noteWaitTimeoutLocked(VkResult recoveryResult);
    void requestRecoveryLocked(VkResult result, bool fromTimeout = false);
    void recoverFrameLoopLocked();
    void releaseDeviceResourcesLocked(bool waitIdle = true);

    static constexpr uint32_t kMaxTextures = 8;

    std::mutex mutex_;
    // Keep shader bytecode available for pipeline recreation after surface/device loss.
    std::unordered_map<std::string, std::vector<uint32_t>> shaderCode_;
    std::vector<VkPassDesc> passes_;
    std::vector<PassRuntime> runtime_;
    std::unordered_map<std::string, BufferEntry> buffers_;
    std::unordered_map<std::string, TextureEntry> textures_;
    bool pendingTextureUpload_ = false;
    std::unordered_map<std::string, RenderTarget> targets_;
    VkRenderPass offscreenRenderPass_ = VK_NULL_HANDLE;
    VkSampler offscreenSampler_ = VK_NULL_HANDLE;
    bool postProcessReady_ = false;
    std::string sceneTarget_;
    bool useQueuedDraws_ = false;
    std::vector<Draw> queuedDraws_;
    size_t queuedDrawCount_ = 0;
    VkDescriptorSetLayout descriptorSetLayout_ = VK_NULL_HANDLE;
    VkDescriptorPool descriptorPool_ = VK_NULL_HANDLE;
    // 同一壁纸的很多 pass 共用 shader/布局（例如每个精灵一个 pass），按描述去重
    std::map<std::string, VkPipeline> pipelineCache_;
    std::map<uint32_t, VkPipelineLayout> layoutCache_;
    std::vector<VkSemaphore> presentSemaphores_;
    VkResult recoveryResult_ = VK_SUCCESS;
    bool recoveryTimedOut_ = false;
    uint32_t recoveryAttempts_ = 0;
    VkResult waitStallResult_ = VK_SUCCESS;
    std::chrono::steady_clock::time_point waitStallStart_{};
    std::chrono::steady_clock::time_point nextRecoveryAttempt_{};
    ANativeWindow* window_ = nullptr;
    int width_ = 0;
    int height_ = 0;
    float clearColor_[4] = {0.0f, 0.0f, 0.0f, 1.0f};
};
