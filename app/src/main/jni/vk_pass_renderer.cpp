#include "vk_pass_renderer.h"

#include <cstdio>

// ─────────────────────────── helpers ───────────────────────────

static VkFormat formatForComponents(uint32_t count) {
    switch (count) {
        case 1: return VK_FORMAT_R32_SFLOAT;
        case 2: return VK_FORMAT_R32G32_SFLOAT;
        case 3: return VK_FORMAT_R32G32B32_SFLOAT;
        default: return VK_FORMAT_R32G32B32A32_SFLOAT;
    }
}

static std::string jstringToStd(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string out(chars != nullptr ? chars : "");
    if (chars != nullptr) env->ReleaseStringUTFChars(value, chars);
    return out;
}

static VkPassRenderer* asRenderer(jlong handle) {
    return reinterpret_cast<VkPassRenderer*>(handle);
}

static VkSampler createSampler(VkDevice device, VkFilter minFilter, VkFilter magFilter,
                               VkSamplerAddressMode addressMode) {
    VkSamplerCreateInfo sci{};
    sci.sType = VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO;
    sci.magFilter = magFilter;
    sci.minFilter = minFilter;
    sci.addressModeU = addressMode;
    sci.addressModeV = addressMode;
    sci.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    VkSampler sampler = VK_NULL_HANDLE;
    if (vkCreateSampler(device, &sci, nullptr, &sampler) != VK_SUCCESS) return VK_NULL_HANDLE;
    return sampler;
}

// ─────────────────────────── scene building ───────────────────────────

void VkPassRenderer::registerShader(std::string path, std::vector<uint32_t> code) {
    std::lock_guard<std::mutex> lock(mutex_);
    shaderCode_.emplace(std::move(path), std::move(code));
}

int VkPassRenderer::addPass(VkPassDesc desc) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (desc.depthTest || desc.depthWrite) {
        enableDepthBuffer();
    }
    passes_.push_back(std::move(desc));
    return static_cast<int>(passes_.size()) - 1;
}

void VkPassRenderer::setClearColor(float r, float g, float b, float a) {
    std::lock_guard<std::mutex> lock(mutex_);
    clearColor_[0] = r;
    clearColor_[1] = g;
    clearColor_[2] = b;
    clearColor_[3] = a;
}

void VkPassRenderer::createBuffer(const std::string& name, uint32_t strideBytes,
                                  uint32_t capacityVertices, bool dynamic,
                                  VkBufferUsageFlags usage) {
    std::lock_guard<std::mutex> lock(mutex_);
    BufferEntry entry;
    entry.strideBytes = strideBytes;
    entry.capacityVertices = capacityVertices;
    entry.size = static_cast<VkDeviceSize>(strideBytes) * capacityVertices;
    entry.dynamic = dynamic;
    entry.usage = usage;
    bool ok = true;
    if (device_ != VK_NULL_HANDLE) {
        ok = createBufferLocked(name, entry);
    }
    if (ok) buffers_[name] = std::move(entry);
}

void VkPassRenderer::bindBuffers(int passIndex, std::string indices, std::string uniforms) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (passIndex < 0 || static_cast<size_t>(passIndex) >= passes_.size()) return;
    passes_[passIndex].indexBufferName = std::move(indices);
    passes_[passIndex].uniformBufferName = std::move(uniforms);
}

void VkPassRenderer::createRenderTarget(const std::string& name, float scale) {
    std::lock_guard<std::mutex> lock(mutex_);
    targets_[name].scale = scale;
}

void VkPassRenderer::configurePostProcess(int passIndex, std::string target) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (passIndex < 0 || static_cast<size_t>(passIndex) >= passes_.size()) return;
    passes_[passIndex].postProcess = true;
    passes_[passIndex].outputTarget = std::move(target);
}

bool VkPassRenderer::setPostProcessing(const std::string& scene, bool enabled) {
    std::lock_guard<std::mutex> lock(mutex_);
    const bool wasActive = !sceneTarget_.empty();
    if (enabled && postProcessReady_ && targets_.count(scene) != 0) {
        sceneTarget_ = scene;
    } else {
        sceneTarget_.clear();
    }
    const bool active = !sceneTarget_.empty();
    if (active != wasActive) LOGI("Offscreen post-processing %s", active ? "enabled" : "disabled");
    return active;
}

void VkPassRenderer::beginDraws() {
    std::lock_guard<std::mutex> lock(mutex_);
    useQueuedDraws_ = true;
    queuedDrawCount_ = 0;
}

void VkPassRenderer::queueDraw(int passIndex, uint32_t first, uint32_t count,
                               const float* push, size_t floats) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (passIndex < 0 || static_cast<size_t>(passIndex) >= passes_.size()) return;
    Draw entry{passIndex, first, count};
    entry.pushFloats = std::min(floats, entry.push.size());
    if (entry.pushFloats != 0) std::copy_n(push, entry.pushFloats, entry.push.begin());
    if (queuedDrawCount_ == queuedDraws_.size()) {
        queuedDraws_.push_back(entry);
    } else {
        queuedDraws_[queuedDrawCount_] = entry;
    }
    ++queuedDrawCount_;
}

void VkPassRenderer::createTexture(const std::string& name) {
    std::lock_guard<std::mutex> lock(mutex_);
    textures_[name]; // 建一个空条目，像素后到
}

void VkPassRenderer::setTextureSampler(const std::string& name, uint32_t minFilter,
                                       uint32_t magFilter, uint32_t addressMode) {
    std::lock_guard<std::mutex> lock(mutex_);
    TextureEntry& tex = textures_[name];
    tex.minFilter = static_cast<VkFilter>(minFilter);
    tex.magFilter = static_cast<VkFilter>(magFilter);
    tex.addressMode = static_cast<VkSamplerAddressMode>(addressMode);
    // 已经传过图的话只换 sampler，图像和像素都不动
    if (device_ != VK_NULL_HANDLE && tex.sampler != VK_NULL_HANDLE) {
        vkDestroySampler(device_, tex.sampler, nullptr);
        tex.sampler = createSampler(device_, tex.minFilter, tex.magFilter, tex.addressMode);
        refreshDescriptorsLocked();
    }
}

void VkPassRenderer::bindTexture(int passIndex, uint32_t binding,
                                 const std::string& name) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (passIndex < 0 || static_cast<size_t>(passIndex) >= passes_.size()) return;
    passes_[passIndex].textures.emplace_back(binding, name);
    if (device_ != VK_NULL_HANDLE) refreshDescriptorsLocked();
}

void VkPassRenderer::setTexturePixels(const std::string& name, const int32_t* argb,
                                      uint32_t width, uint32_t height) {
    if (argb == nullptr || width == 0 || height == 0) return;
    std::lock_guard<std::mutex> lock(mutex_);
    TextureEntry& tex = textures_[name];
    const size_t count = static_cast<size_t>(width) * height;
    tex.pending.resize(count * 4);
    for (size_t i = 0; i < count; ++i) {
        const uint32_t pixel = static_cast<uint32_t>(argb[i]);
        tex.pending[i * 4] = pixel >> 16;
        tex.pending[i * 4 + 1] = pixel >> 8;
        tex.pending[i * 4 + 2] = pixel;
        tex.pending[i * 4 + 3] = pixel >> 24;
    }
    tex.format = VK_FORMAT_R8G8B8A8_UNORM;
    tex.pendingWidth = width;
    tex.pendingHeight = height;
    tex.dirty = true;
    pendingTextureUpload_ = true;
}

void VkPassRenderer::setTextureBytes(const std::string& name, const void* pixels, size_t length,
        uint32_t width, uint32_t height, VkFormat format) {
    std::lock_guard<std::mutex> lock(mutex_);
    TextureEntry& tex = textures_[name];
    auto* bytes = static_cast<const uint8_t*>(pixels);
    tex.pending.assign(bytes, bytes + length);
    tex.format = format;
    tex.pendingWidth = width;
    tex.pendingHeight = height;
    tex.dirty = true;
    pendingTextureUpload_ = true;
}

bool VkPassRenderer::hasTexture(const std::string& name) {
    std::lock_guard<std::mutex> lock(mutex_);
    auto tex = textures_.find(name);
    return tex != textures_.end() && tex->second.view != VK_NULL_HANDLE;
}

void VkPassRenderer::uploadBuffer(const std::string& name, const void* data, size_t bytes) {
    if (data == nullptr) return;
    std::lock_guard<std::mutex> lock(mutex_);
    auto it = buffers_.find(name);
    if (it == buffers_.end()) return;
    BufferEntry& entry = it->second;
    const size_t copy = std::min(bytes, static_cast<size_t>(entry.size));
    if (copy == 0) return;
    if (entry.contents.size() < copy) entry.contents.resize(copy);
    std::memcpy(entry.contents.data(), data, copy);
    entry.dirtyBytes = std::max(entry.dirtyBytes, copy);
}

void VkPassRenderer::setPushConstants(int passIndex, const float* values, size_t floatCount) {
    if (values == nullptr || passIndex < 0) return;
    std::lock_guard<std::mutex> lock(mutex_);
    if (static_cast<size_t>(passIndex) >= runtime_.size()) return;
    std::vector<float>& dst = runtime_[passIndex].push;
    dst.assign(values, values + floatCount);
}

void VkPassRenderer::setVertexCount(int passIndex, uint32_t vertexCount) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (passIndex < 0 || static_cast<size_t>(passIndex) >= passes_.size()) return;
    passes_[passIndex].vertexCount = vertexCount;
}

// ─────────────────────────── CRTP hooks ───────────────────────────

bool VkPassRenderer::onDeviceCreated() {
    // descriptor 资源可能在 surface 重建时被销毁过，这里与 createPipelinesLocked 共用
    if (descriptorSetLayout_ == VK_NULL_HANDLE) {
        VkDescriptorSetLayoutBinding bindings[kMaxTextures + 1]{};
        for (uint32_t i = 0; i < kMaxTextures; ++i) {
            bindings[i].binding = i;
            bindings[i].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
            bindings[i].descriptorCount = 1;
            bindings[i].stageFlags =
                    VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT;
        }
        bindings[kMaxTextures] = {kMaxTextures, VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, 1,
                VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, nullptr};
        VkDescriptorSetLayoutCreateInfo li{};
        li.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
        li.bindingCount = kMaxTextures + 1;
        li.pBindings = bindings;
        if (vkCreateDescriptorSetLayout(device_, &li, nullptr, &descriptorSetLayout_) != VK_SUCCESS) {
            LOGE("vkCreateDescriptorSetLayout failed");
            return false;
        }
    }
    if (descriptorPool_ == VK_NULL_HANDLE) {
        VkDescriptorPoolSize sizes[] = {
            {VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, kMaxTextures * 256},
            {VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, 256},
        };
        VkDescriptorPoolCreateInfo pi{};
        pi.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
        pi.maxSets = 256;
        pi.poolSizeCount = 2;
        pi.pPoolSizes = sizes;
        if (vkCreateDescriptorPool(device_, &pi, nullptr, &descriptorPool_) != VK_SUCCESS) {
            LOGE("vkCreateDescriptorPool failed");
            return false;
        }
    }

    for (auto& entry : buffers_) {
        if (entry.second.buffer == VK_NULL_HANDLE) {
            if (!createBufferLocked(entry.first, entry.second)) return false;
        }
    }

    if (commandPool_ != VK_NULL_HANDLE) {
        uploadPendingTexturesLocked(true);
    }
    return true;
}

bool VkPassRenderer::createPipelinesLocked() {
    if (device_ == VK_NULL_HANDLE || renderPass_ == VK_NULL_HANDLE) return false;
    if (descriptorSetLayout_ == VK_NULL_HANDLE || descriptorPool_ == VK_NULL_HANDLE) {
        LOGE("descriptor resources missing");
        return false;
    }

    if (!targets_.empty()) {
        postProcessReady_ = createRenderTargetsLocked();
        if (!postProcessReady_) destroyRenderTargetsLocked();
    }
    vkResetDescriptorPool(device_, descriptorPool_, 0);
    runtime_.clear();
    runtime_.resize(passes_.size());

    for (size_t i = 0; i < passes_.size(); ++i) {
        const VkPassDesc& pass = passes_[i];
        PassRuntime& rt = runtime_[i];
        if (pass.postProcess && offscreenRenderPass_ == VK_NULL_HANDLE) continue;

        VkPipelineLayout& layout = layoutCache_[pass.pushConstantBytes];
        if (layout == VK_NULL_HANDLE) {
            VkPushConstantRange pushRange{};
            pushRange.stageFlags = VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT;
            pushRange.size = pass.pushConstantBytes;
            VkPipelineLayoutCreateInfo layoutInfo{};
            layoutInfo.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
            layoutInfo.setLayoutCount = 1;
            layoutInfo.pSetLayouts = &descriptorSetLayout_;
            if (pass.pushConstantBytes > 0) {
                layoutInfo.pushConstantRangeCount = 1;
                layoutInfo.pPushConstantRanges = &pushRange;
            }
            if (vkCreatePipelineLayout(device_, &layoutInfo, nullptr, &layout) != VK_SUCCESS) {
                LOGE("vkCreatePipelineLayout failed");
                postProcessReady_ = false;
                continue;
            }
        }
        rt.layout = layout;
        const bool outputOffscreen = pass.postProcess && !pass.outputTarget.empty();
        rt.pipeline = createPipelineLocked(pass, layout, outputOffscreen);
        if (!pass.postProcess && offscreenRenderPass_ != VK_NULL_HANDLE) {
            rt.offscreenPipeline = createPipelineLocked(pass, layout, true);
        }

        VkDescriptorSetAllocateInfo alloc{};
        alloc.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
        alloc.descriptorPool = descriptorPool_;
        alloc.descriptorSetCount = 1;
        alloc.pSetLayouts = &descriptorSetLayout_;
        if (vkAllocateDescriptorSets(device_, &alloc, &rt.descriptors) != VK_SUCCESS) {
            LOGE("vkAllocateDescriptorSets failed");
        }
        if (pass.postProcess ? rt.pipeline == VK_NULL_HANDLE
                            : rt.offscreenPipeline == VK_NULL_HANDLE) {
            postProcessReady_ = false;
        }
        if (rt.descriptors == VK_NULL_HANDLE) postProcessReady_ = false;
    }
    refreshDescriptorsLocked();
    return true;
}

VkShaderModule VkPassRenderer::createShaderModuleLocked(const std::string& path) {
    auto shader = shaderCode_.find(path);
    if (shader == shaderCode_.end()) return VK_NULL_HANDLE;

    const auto& code = shader->second;
    VkShaderModuleCreateInfo ci{};
    ci.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
    ci.codeSize = code.size() * sizeof(uint32_t);
    ci.pCode = code.data();
    VkShaderModule module = VK_NULL_HANDLE;
    VkResult result = vkCreateShaderModule(device_, &ci, nullptr, &module);
    if (result != VK_SUCCESS) {
        LOGE("vkCreateShaderModule(%s) failed: %d", path.c_str(), result);
        return VK_NULL_HANDLE;
    }
    return module;
}

VkPipeline VkPassRenderer::createPipelineLocked(
        const VkPassDesc& pass, VkPipelineLayout layout, bool offscreen) {
    std::string key = pass.vsPath + "|" + pass.fsPath + "|";
    for (uint32_t size : pass.attribSizes) key += std::to_string(size) + ",";
    key += std::to_string(pass.strideBytes) + "|" + std::to_string(pass.primitive) + "|"
         + std::to_string(pass.blendEnable ? 1 : 0) + ":"
         + std::to_string(pass.srcColor) + "," + std::to_string(pass.dstColor) + ","
         + std::to_string(pass.srcAlpha) + "," + std::to_string(pass.dstAlpha) + "|"
         + std::to_string(pass.pushConstantBytes) + "|"
         + std::to_string(pass.depthTest) + std::to_string(pass.depthWrite)
         + std::to_string(offscreen);

    auto cachedPipeline = pipelineCache_.find(key);
    if (cachedPipeline != pipelineCache_.end()) {
        return cachedPipeline->second;
    }

    VkShaderModule vs = createShaderModuleLocked(pass.vsPath);
    VkShaderModule fs = createShaderModuleLocked(pass.fsPath);
    if (vs == VK_NULL_HANDLE || fs == VK_NULL_HANDLE) {
        if (vs) vkDestroyShaderModule(device_, vs, nullptr);
        if (fs) vkDestroyShaderModule(device_, fs, nullptr);
        LOGE("missing shader %s / %s", pass.vsPath.c_str(), pass.fsPath.c_str());
        return VK_NULL_HANDLE;
    }

    VkPipelineShaderStageCreateInfo stages[2]{};
    stages[0].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    stages[0].stage = VK_SHADER_STAGE_VERTEX_BIT;
    stages[0].module = vs;
    stages[0].pName = "main";
    stages[1].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    stages[1].stage = VK_SHADER_STAGE_FRAGMENT_BIT;
    stages[1].module = fs;
    stages[1].pName = "main";

    VkVertexInputBindingDescription binding{};
    binding.binding = 0;
    binding.stride = pass.strideBytes;
    binding.inputRate = VK_VERTEX_INPUT_RATE_VERTEX;

    std::vector<VkVertexInputAttributeDescription> attributes;
    uint32_t offset = 0;
    for (size_t a = 0; a < pass.attribSizes.size(); ++a) {
        VkVertexInputAttributeDescription attr{};
        attr.location = static_cast<uint32_t>(a);
        attr.binding = 0;
        attr.format = formatForComponents(pass.attribSizes[a]);
        attr.offset = offset;
        offset += pass.attribSizes[a] * sizeof(float);
        attributes.push_back(attr);
    }

    VkPipelineVertexInputStateCreateInfo vertexInput{};
    vertexInput.sType = VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO;
    // 空属性 = 不给顶点缓冲，几何体由 gl_VertexIndex 生成（galaxy 的 bg/light 就是这样）
    vertexInput.vertexBindingDescriptionCount = attributes.empty() ? 0 : 1;
    vertexInput.pVertexBindingDescriptions = attributes.empty() ? nullptr : &binding;
    vertexInput.vertexAttributeDescriptionCount =
            static_cast<uint32_t>(attributes.size());
    vertexInput.pVertexAttributeDescriptions =
            attributes.empty() ? nullptr : attributes.data();

    VkPipelineInputAssemblyStateCreateInfo assembly{};
    assembly.sType = VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO;
    if (pass.primitive == 2) {
        assembly.topology = VK_PRIMITIVE_TOPOLOGY_POINT_LIST;
    } else if (pass.primitive == 3) {
        assembly.topology = VK_PRIMITIVE_TOPOLOGY_LINE_LIST;
    } else if (pass.primitive == 4) {
        assembly.topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_FAN;
    } else if (pass.triangleStrip) {
        assembly.topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP;
    } else {
        assembly.topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
    }

    VkPipelineViewportStateCreateInfo viewportState{};
    viewportState.sType = VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO;
    viewportState.viewportCount = 1;
    viewportState.scissorCount = 1;
    const VkDynamicState states[] = {VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR};
    VkPipelineDynamicStateCreateInfo dynamic{};
    dynamic.sType = VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO;
    dynamic.dynamicStateCount = 2;
    dynamic.pDynamicStates = states;

    VkPipelineRasterizationStateCreateInfo raster{};
    raster.sType = VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO;
    raster.lineWidth = 1.0f;

    VkPipelineMultisampleStateCreateInfo multisample{};
    multisample.sType = VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO;
    multisample.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;

    VkPipelineColorBlendAttachmentState blend{};
    blend.blendEnable = pass.blendEnable ? VK_TRUE : VK_FALSE;
    blend.srcColorBlendFactor = static_cast<VkBlendFactor>(pass.srcColor);
    blend.dstColorBlendFactor = static_cast<VkBlendFactor>(pass.dstColor);
    blend.srcAlphaBlendFactor = static_cast<VkBlendFactor>(pass.srcAlpha);
    blend.dstAlphaBlendFactor = static_cast<VkBlendFactor>(pass.dstAlpha);
    blend.colorWriteMask = 0xF;

    VkPipelineColorBlendStateCreateInfo blendState{};
    blendState.sType = VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO;
    blendState.attachmentCount = 1;
    blendState.pAttachments = &blend;

    VkPipelineDepthStencilStateCreateInfo depthState{};
    depthState.sType = VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO;
    if (depthEnabled_ && !offscreen) {
        depthState.depthTestEnable = pass.depthTest ? VK_TRUE : VK_FALSE;
        depthState.depthWriteEnable = pass.depthWrite ? VK_TRUE : VK_FALSE;
        depthState.depthCompareOp = VK_COMPARE_OP_LESS_OR_EQUAL;
        depthState.depthBoundsTestEnable = VK_FALSE;
        depthState.stencilTestEnable = VK_FALSE;
    }

    VkGraphicsPipelineCreateInfo pipelineInfo{};
    pipelineInfo.sType = VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO;
    pipelineInfo.stageCount = 2;
    pipelineInfo.pStages = stages;
    pipelineInfo.pVertexInputState = &vertexInput;
    pipelineInfo.pInputAssemblyState = &assembly;
    pipelineInfo.pViewportState = &viewportState;
    pipelineInfo.pRasterizationState = &raster;
    pipelineInfo.pMultisampleState = &multisample;
    pipelineInfo.pColorBlendState = &blendState;
    pipelineInfo.pDepthStencilState = depthEnabled_ && !offscreen ? &depthState : nullptr;
    pipelineInfo.pDynamicState = &dynamic;
    pipelineInfo.layout = layout;
    pipelineInfo.renderPass = offscreen ? offscreenRenderPass_ : renderPass_;
    pipelineInfo.subpass = 0;

    VkPipeline pipeline = VK_NULL_HANDLE;
    VkResult result = vkCreateGraphicsPipelines(
            device_, VK_NULL_HANDLE, 1, &pipelineInfo, nullptr, &pipeline);
    vkDestroyShaderModule(device_, vs, nullptr);
    vkDestroyShaderModule(device_, fs, nullptr);
    if (result != VK_SUCCESS) {
        LOGE("vkCreateGraphicsPipelines failed: %d", result);
        return VK_NULL_HANDLE;
    }
    pipelineCache_[key] = pipeline;
    return pipeline;
}

bool VkPassRenderer::onSwapchainCreated() {
    // The acquire of this image on a later frame guarantees its previous present wait is done.
    presentSemaphores_.resize(swapchainImages_.size(), VK_NULL_HANDLE);
    VkSemaphoreCreateInfo info{};
    info.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
    for (auto& semaphore : presentSemaphores_) {
        VkSemaphore created = VK_NULL_HANDLE;
        VkResult result = vkCreateSemaphore(device_, &info, nullptr, &created);
        if (result != VK_SUCCESS) {
            LOGE("Failed to create present semaphore: %d", result);
            destroyPresentSemaphoresLocked();
            return false;
        }
        semaphore = created;
    }
    if (commandPool_ != VK_NULL_HANDLE) {
        uploadPendingTexturesLocked(true);
    }
    refreshDescriptorsLocked();
    return true;
}

bool VkPassRenderer::isSceneReadyLocked() const {
    for (size_t i = 0; i < runtime_.size(); ++i) {
        if (!passes_[i].postProcess && runtime_[i].pipeline != VK_NULL_HANDLE) return true;
    }
    return false;
}

bool VkPassRenderer::createRenderTargetsLocked() {
    constexpr VkFormat format = VK_FORMAT_R16G16B16A16_SFLOAT;
    constexpr VkFormatFeatureFlags required = VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT
            | VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BLEND_BIT | VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT
            | VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT;
    VkFormatProperties properties{};
    vkGetPhysicalDeviceFormatProperties(physicalDevice_, format, &properties);
    if ((properties.optimalTilingFeatures & required) != required) return false;

    VkAttachmentDescription attachment{};
    attachment.format = format;
    attachment.samples = VK_SAMPLE_COUNT_1_BIT;
    attachment.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
    attachment.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
    attachment.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
    attachment.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
    attachment.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    attachment.finalLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    VkAttachmentReference color{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
    VkSubpassDescription subpass{};
    subpass.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
    subpass.colorAttachmentCount = 1;
    subpass.pColorAttachments = &color;
    // The blur passes can read a target that is overwritten by a later pass.
    VkSubpassDependency dependencies[] = {
        {VK_SUBPASS_EXTERNAL, 0, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
         VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK_ACCESS_SHADER_READ_BIT,
         VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT, 0},
        {0, VK_SUBPASS_EXTERNAL, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
         VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT,
         VK_ACCESS_SHADER_READ_BIT, 0},
    };
    VkRenderPassCreateInfo pass{};
    pass.sType = VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO;
    pass.attachmentCount = 1;
    pass.pAttachments = &attachment;
    pass.subpassCount = 1;
    pass.pSubpasses = &subpass;
    pass.dependencyCount = 2;
    pass.pDependencies = dependencies;
    if (vkCreateRenderPass(device_, &pass, nullptr, &offscreenRenderPass_) != VK_SUCCESS) return false;
    offscreenSampler_ = createSampler(device_, VK_FILTER_LINEAR, VK_FILTER_LINEAR,
            VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE);
    if (offscreenSampler_ == VK_NULL_HANDLE) return false;

    for (auto& entry : targets_) {
        RenderTarget& target = entry.second;
        target.extent = {
            std::max(1u, static_cast<uint32_t>(swapchainExtent_.width * target.scale)),
            std::max(1u, static_cast<uint32_t>(swapchainExtent_.height * target.scale)),
        };
        VkImageCreateInfo image{};
        image.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
        image.imageType = VK_IMAGE_TYPE_2D;
        image.format = format;
        image.extent = {target.extent.width, target.extent.height, 1};
        image.mipLevels = 1;
        image.arrayLayers = 1;
        image.samples = VK_SAMPLE_COUNT_1_BIT;
        image.tiling = VK_IMAGE_TILING_OPTIMAL;
        image.usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
        if (vkCreateImage(device_, &image, nullptr, &target.image) != VK_SUCCESS) return false;
        VkMemoryRequirements requirements{};
        vkGetImageMemoryRequirements(device_, target.image, &requirements);
        VkMemoryAllocateInfo allocation{};
        allocation.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
        allocation.allocationSize = requirements.size;
        allocation.memoryTypeIndex = vkFindMemoryType(physicalDevice_, requirements.memoryTypeBits,
                VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        if (vkAllocateMemory(device_, &allocation, nullptr, &target.memory) != VK_SUCCESS
                || vkBindImageMemory(device_, target.image, target.memory, 0) != VK_SUCCESS) return false;

        VkImageViewCreateInfo view{};
        view.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
        view.image = target.image;
        view.viewType = VK_IMAGE_VIEW_TYPE_2D;
        view.format = format;
        view.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        if (vkCreateImageView(device_, &view, nullptr, &target.view) != VK_SUCCESS) return false;

        VkFramebufferCreateInfo framebuffer{};
        framebuffer.sType = VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO;
        framebuffer.renderPass = offscreenRenderPass_;
        framebuffer.attachmentCount = 1;
        framebuffer.pAttachments = &target.view;
        framebuffer.width = target.extent.width;
        framebuffer.height = target.extent.height;
        framebuffer.layers = 1;
        if (vkCreateFramebuffer(device_, &framebuffer, nullptr, &target.framebuffer) != VK_SUCCESS) {
            return false;
        }
    }
    return true;
}

void VkPassRenderer::destroyRenderTargetsLocked() {
    postProcessReady_ = false;
    sceneTarget_.clear();
    for (auto& entry : targets_) {
        RenderTarget& target = entry.second;
        if (target.framebuffer) vkDestroyFramebuffer(device_, target.framebuffer, nullptr);
        if (target.view) vkDestroyImageView(device_, target.view, nullptr);
        if (target.image) vkDestroyImage(device_, target.image, nullptr);
        if (target.memory) vkFreeMemory(device_, target.memory, nullptr);
        target = RenderTarget{target.scale};
    }
    if (offscreenSampler_) vkDestroySampler(device_, offscreenSampler_, nullptr);
    if (offscreenRenderPass_) vkDestroyRenderPass(device_, offscreenRenderPass_, nullptr);
    offscreenSampler_ = VK_NULL_HANDLE;
    offscreenRenderPass_ = VK_NULL_HANDLE;
}

void VkPassRenderer::destroyTexturesLocked() {
    if (device_ == VK_NULL_HANDLE) return;
    // 只销毁 GPU 资源；pending 像素保留，surface 重建后可以重新上传
    for (auto& entry : textures_) {
        destroyTextureLocked(entry.second);
    }
}

void VkPassRenderer::destroyTextureLocked(TextureEntry& tex) {
    if (tex.view != VK_NULL_HANDLE) { vkDestroyImageView(device_, tex.view, nullptr); tex.view = VK_NULL_HANDLE; }
    if (tex.sampler != VK_NULL_HANDLE) { vkDestroySampler(device_, tex.sampler, nullptr); tex.sampler = VK_NULL_HANDLE; }
    if (tex.image != VK_NULL_HANDLE) { vkDestroyImage(device_, tex.image, nullptr); tex.image = VK_NULL_HANDLE; }
    if (tex.memory != VK_NULL_HANDLE) { vkFreeMemory(device_, tex.memory, nullptr); tex.memory = VK_NULL_HANDLE; }
}

void VkPassRenderer::destroyPresentSemaphoresLocked() {
    if (device_ == VK_NULL_HANDLE) {
        presentSemaphores_.clear();
        return;
    }
    for (auto semaphore : presentSemaphores_) {
        if (semaphore != VK_NULL_HANDLE) vkDestroySemaphore(device_, semaphore, nullptr);
    }
    presentSemaphores_.clear();
}

void VkPassRenderer::destroyPipelinesLocked() {
    destroyPresentSemaphoresLocked();
    runtime_.clear();
    for (auto& entry : pipelineCache_) {
        if (entry.second != VK_NULL_HANDLE) vkDestroyPipeline(device_, entry.second, nullptr);
    }
    pipelineCache_.clear();
    destroyRenderTargetsLocked();
    for (auto& entry : layoutCache_) {
        if (entry.second != VK_NULL_HANDLE) vkDestroyPipelineLayout(device_, entry.second, nullptr);
    }
    layoutCache_.clear();
}

// ─────────────────────────── resources ───────────────────────────

bool VkPassRenderer::createBufferLocked(const std::string& name, BufferEntry& entry) {
    if (entry.buffer != VK_NULL_HANDLE) return true;
    if (entry.size == 0) return false;

    VkBufferCreateInfo bi{};
    bi.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
    bi.size = entry.size;
    bi.usage = entry.usage;
    bi.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    if (vkCreateBuffer(device_, &bi, nullptr, &entry.buffer) != VK_SUCCESS) {
        LOGE("vkCreateBuffer(%s) failed", name.c_str());
        return false;
    }

    VkMemoryRequirements req{};
    vkGetBufferMemoryRequirements(device_, entry.buffer, &req);
    VkMemoryAllocateInfo ai{};
    ai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
    ai.allocationSize = req.size;
    ai.memoryTypeIndex = vkFindMemoryType(
            physicalDevice_, req.memoryTypeBits,
            VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
    if (vkAllocateMemory(device_, &ai, nullptr, &entry.memory) != VK_SUCCESS) {
        LOGE("vkAllocateMemory(%s) failed", name.c_str());
        vkDestroyBuffer(device_, entry.buffer, nullptr);
        entry.buffer = VK_NULL_HANDLE;
        return false;
    }
    vkBindBufferMemory(device_, entry.buffer, entry.memory, 0);
    if (vkMapMemory(device_, entry.memory, 0, entry.size, 0, &entry.mapped) != VK_SUCCESS) {
        entry.mapped = nullptr;
        destroyBufferLocked(entry);
        return false;
    }
    if (!entry.contents.empty()) {
        std::memcpy(entry.mapped, entry.contents.data(), entry.contents.size());
        entry.dirtyBytes = 0;
    }
    return true;
}

void VkPassRenderer::destroyBufferLocked(BufferEntry& entry) {
    if (entry.mapped != nullptr) { vkUnmapMemory(device_, entry.memory); entry.mapped = nullptr; }
    if (entry.buffer != VK_NULL_HANDLE) { vkDestroyBuffer(device_, entry.buffer, nullptr); entry.buffer = VK_NULL_HANDLE; }
    if (entry.memory != VK_NULL_HANDLE) { vkFreeMemory(device_, entry.memory, nullptr); entry.memory = VK_NULL_HANDLE; }
}

bool VkPassRenderer::uploadPendingTexturesLocked(bool force) {
    if (device_ == VK_NULL_HANDLE || commandPool_ == VK_NULL_HANDLE) return false;
    pendingTextureUpload_ = false;
    bool allOk = true;
    for (auto& entry : textures_) {
        TextureEntry& tex = entry.second;
        if (tex.pending.empty()) continue;
        if (!force && !tex.dirty) continue;
        tex.dirty = false;
        if (tex.format == VK_FORMAT_ASTC_4x4_UNORM_BLOCK) {
            VkPhysicalDeviceFeatures features{};
            vkGetPhysicalDeviceFeatures(physicalDevice_, &features);
            VkFormatProperties props{};
            vkGetPhysicalDeviceFormatProperties(physicalDevice_, tex.format, &props);
            if (!features.textureCompressionASTC_LDR
                    || !(props.optimalTilingFeatures & VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT)) continue;
        }
        TextureEntry replacement;
        if (!uploadTextureLocked(
                    replacement.image, replacement.memory, replacement.view, replacement.sampler,
                    tex.pending.data(), tex.pending.size(), tex.format, tex.pendingWidth, tex.pendingHeight,
                    tex.magFilter, tex.addressMode, tex.minFilter)) {
            LOGE("uploadTexture(%s) failed", entry.first.c_str());
            destroyTextureLocked(replacement);
            allOk = false;
            continue;
        }
        destroyTextureLocked(tex);
        tex.image = replacement.image;
        tex.memory = replacement.memory;
        tex.view = replacement.view;
        tex.sampler = replacement.sampler;
    }
    return allOk;
}

void VkPassRenderer::refreshDescriptorsLocked() {
    if (device_ == VK_NULL_HANDLE) return;
    for (size_t i = 0; i < passes_.size() && i < runtime_.size(); ++i) {
        PassRuntime& rt = runtime_[i];
        if (rt.descriptors == VK_NULL_HANDLE) continue;
        for (const auto& binding : passes_[i].textures) {
            auto it = textures_.find(binding.second);
            VkDescriptorImageInfo info{};
            info.imageLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
            if (it != textures_.end() && it->second.view != VK_NULL_HANDLE) {
                info.imageView = it->second.view;
                info.sampler = it->second.sampler;
            } else {
                auto target = targets_.find(binding.second);
                if (target == targets_.end() || target->second.view == VK_NULL_HANDLE) continue;
                info.imageView = target->second.view;
                info.sampler = offscreenSampler_;
            }
            VkWriteDescriptorSet write{};
            write.sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
            write.dstSet = rt.descriptors;
            write.dstBinding = binding.first;
            write.descriptorCount = 1;
            write.descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
            write.pImageInfo = &info;
            vkUpdateDescriptorSets(device_, 1, &write, 0, nullptr);
        }
        auto uniforms = buffers_.find(passes_[i].uniformBufferName);
        if (uniforms != buffers_.end() && uniforms->second.buffer != VK_NULL_HANDLE) {
            VkDescriptorBufferInfo info{uniforms->second.buffer, 0, uniforms->second.size};
            VkWriteDescriptorSet write{};
            write.sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
            write.dstSet = rt.descriptors;
            write.dstBinding = kMaxTextures;
            write.descriptorCount = 1;
            write.descriptorType = VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER;
            write.pBufferInfo = &info;
            vkUpdateDescriptorSets(device_, 1, &write, 0, nullptr);
        }
    }
}

// ─────────────────────────── frame loop ───────────────────────────

VkResult VkPassRenderer::recordFrameLocked(VkCommandBuffer cmd, uint32_t imageIndex) {
    VkCommandBufferBeginInfo begin{};
    begin.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    VkResult result = vkBeginCommandBuffer(cmd, &begin);
    if (result != VK_SUCCESS) return result;

    const RenderTarget* scene = nullptr;
    if (!sceneTarget_.empty() && postProcessReady_) scene = &targets_.at(sceneTarget_);
    beginTargetLocked(cmd, imageIndex, scene);
    if (useQueuedDraws_) {
        for (size_t i = 0; i < queuedDrawCount_; ++i) {
            const Draw& draw = queuedDraws_[i];
            recordDrawLocked(cmd, draw.passIndex, scene != nullptr, draw.first, draw.count,
                    draw.push.data(), draw.pushFloats);
        }
    } else {
        for (size_t i = 0; i < passes_.size(); ++i) {
            if (passes_[i].postProcess) continue;
            recordDrawLocked(cmd, i, scene != nullptr, 0, passes_[i].vertexCount,
                    runtime_[i].push.data(), runtime_[i].push.size());
        }
    }
    vkCmdEndRenderPass(cmd);

    if (scene != nullptr) {
        for (size_t i = 0; i < passes_.size(); ++i) {
            const auto& pass = passes_[i];
            if (!pass.postProcess) continue;
            auto target = targets_.find(pass.outputTarget);
            beginTargetLocked(cmd, imageIndex, target == targets_.end() ? nullptr : &target->second);
            recordDrawLocked(cmd, i, false, 0, pass.vertexCount,
                    runtime_[i].push.data(), runtime_[i].push.size());
            vkCmdEndRenderPass(cmd);
        }
    }
    return vkEndCommandBuffer(cmd);
}

void VkPassRenderer::beginTargetLocked(
        VkCommandBuffer cmd, uint32_t imageIndex, const RenderTarget* target) {
    VkClearValue clear{};
    clear.color.float32[0] = clearColor_[0];
    clear.color.float32[1] = clearColor_[1];
    clear.color.float32[2] = clearColor_[2];
    clear.color.float32[3] = clearColor_[3];

    VkClearValue clears[2] = {clear, {}};
    clears[1].depthStencil.depth = 1.0f;

    VkRenderPassBeginInfo passBegin{};
    passBegin.sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;
    const VkExtent2D extent = target != nullptr ? target->extent : swapchainExtent_;
    passBegin.renderPass = target != nullptr ? offscreenRenderPass_ : renderPass_;
    passBegin.framebuffer = target != nullptr ? target->framebuffer : swapchainFramebuffers_[imageIndex];
    passBegin.renderArea = {{0, 0}, extent};
    passBegin.clearValueCount = depthEnabled_ && target == nullptr ? 2 : 1;
    passBegin.pClearValues = clears;
    vkCmdBeginRenderPass(cmd, &passBegin, VK_SUBPASS_CONTENTS_INLINE);
    VkViewport viewport{0.0f, 0.0f, static_cast<float>(extent.width),
                        static_cast<float>(extent.height), 0.0f, 1.0f};
    vkCmdSetViewport(cmd, 0, 1, &viewport);
    vkCmdSetScissor(cmd, 0, 1, &passBegin.renderArea);
}

void VkPassRenderer::recordDrawLocked(VkCommandBuffer cmd, size_t index, bool offscreen,
        uint32_t first, uint32_t count, const float* push, size_t pushFloats) {
    if (count == 0 || index >= runtime_.size()) return;
    const VkPassDesc& pass = passes_[index];
    const PassRuntime& rt = runtime_[index];
    const VkPipeline pipeline = offscreen ? rt.offscreenPipeline : rt.pipeline;
    if (pipeline == VK_NULL_HANDLE || rt.layout == VK_NULL_HANDLE) return;

    // bufferName 为空 = 不用顶点缓冲（几何体由 gl_VertexIndex 生成）
    VkBuffer vertexBuffer = VK_NULL_HANDLE;
    if (!pass.bufferName.empty()) {
        auto bufferIt = buffers_.find(pass.bufferName);
        if (bufferIt == buffers_.end() || bufferIt->second.buffer == VK_NULL_HANDLE) return;
        vertexBuffer = bufferIt->second.buffer;
    }

    vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);
    if (rt.descriptors != VK_NULL_HANDLE) {
        vkCmdBindDescriptorSets(
                cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, rt.layout, 0, 1,
                &rt.descriptors, 0, nullptr);
    }
    if (pass.pushConstantBytes > 0 && pushFloats > 0) {
        const uint32_t bytes = std::min<uint32_t>(
                pass.pushConstantBytes,
                static_cast<uint32_t>(pushFloats * sizeof(float)));
        vkCmdPushConstants(
                cmd, rt.layout,
                VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT,
                0, bytes, push);
    }
    if (vertexBuffer != VK_NULL_HANDLE) {
        VkDeviceSize offset = 0;
        vkCmdBindVertexBuffers(cmd, 0, 1, &vertexBuffer, &offset);
    }
    if (pass.indexBufferName.empty()) {
        vkCmdDraw(cmd, count, 1, first, 0);
    } else {
        auto indices = buffers_.find(pass.indexBufferName);
        if (indices == buffers_.end() || indices->second.buffer == VK_NULL_HANDLE) return;
        vkCmdBindIndexBuffer(cmd, indices->second.buffer, 0, VK_INDEX_TYPE_UINT16);
        vkCmdDrawIndexed(cmd, count, 1, first, 0, 0);
    }
}

void VkPassRenderer::drawFrame() {
    std::lock_guard<std::mutex> lock(mutex_);
    if (recoveryResult_ != VK_SUCCESS) {
        recoverFrameLoopLocked();
        return;
    }
    if (!isReadyLocked()) return;
    if (inFlightFence_ == VK_NULL_HANDLE || imageAvailableSemaphore_ == VK_NULL_HANDLE
            || presentSemaphores_.size() != swapchainImages_.size()) {
        requestRecoveryLocked(VK_ERROR_INITIALIZATION_FAILED);
        return;
    }

    constexpr uint64_t waitNs = 50'000'000; // Let the render thread observe a stop between waits.
    VkResult result = vkWaitForFences(device_, 1, &inFlightFence_, VK_TRUE, waitNs);
    if (result == VK_TIMEOUT) {
        noteWaitTimeoutLocked(VK_TIMEOUT);
        return;
    }
    if (result != VK_SUCCESS) {
        requestRecoveryLocked(result);
        return;
    }

    // The preceding frame can no longer read these buffers after its fence signals.
    if (pendingTextureUpload_) {
        uploadPendingTexturesLocked(false);
        refreshDescriptorsLocked();
    }
    for (auto& namedBuffer : buffers_) {
        BufferEntry& entry = namedBuffer.second;
        if (entry.mapped != nullptr && entry.dirtyBytes > 0) {
            std::memcpy(entry.mapped, entry.contents.data(), entry.dirtyBytes);
            entry.dirtyBytes = 0;
        }
    }

    uint32_t imageIndex = 0;
    VkResult acquire = vkAcquireNextImageKHR(
            device_, swapchain_, waitNs, imageAvailableSemaphore_,
            VK_NULL_HANDLE, &imageIndex);
    if (acquire == VK_TIMEOUT || acquire == VK_NOT_READY) {
        noteWaitTimeoutLocked(VK_ERROR_OUT_OF_DATE_KHR);
        return;
    }
    if (acquire != VK_SUCCESS && acquire != VK_SUBOPTIMAL_KHR) {
        requestRecoveryLocked(acquire);
        return;
    }
    waitStallResult_ = VK_SUCCESS;
    if (imageIndex >= presentSemaphores_.size()
            || presentSemaphores_[imageIndex] == VK_NULL_HANDLE
            || imageIndex >= swapchainCommandBuffers_.size()
            || imageIndex >= swapchainFramebuffers_.size()) {
        requestRecoveryLocked(VK_ERROR_INITIALIZATION_FAILED);
        return;
    }

    VkCommandBuffer cmd = swapchainCommandBuffers_[imageIndex];
    result = vkResetCommandBuffer(cmd, 0);
    if (result == VK_SUCCESS) result = recordFrameLocked(cmd, imageIndex);
    if (result != VK_SUCCESS) {
        requestRecoveryLocked(result);
        return;
    }

    VkSemaphore presentSemaphore = presentSemaphores_[imageIndex];
    VkPipelineStageFlags waitStages[] = {VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT};
    VkSubmitInfo submit{};
    submit.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    submit.waitSemaphoreCount = 1;
    submit.pWaitSemaphores = &imageAvailableSemaphore_;
    submit.pWaitDstStageMask = waitStages;
    submit.commandBufferCount = 1;
    submit.pCommandBuffers = &cmd;
    submit.signalSemaphoreCount = 1;
    submit.pSignalSemaphores = &presentSemaphore;

    result = vkResetFences(device_, 1, &inFlightFence_);
    if (result == VK_SUCCESS) result = vkQueueSubmit(graphicsQueue_, 1, &submit, inFlightFence_);
    if (result != VK_SUCCESS) {
        requestRecoveryLocked(result);
        return;
    }

    VkPresentInfoKHR present{};
    present.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
    present.waitSemaphoreCount = 1;
    present.pWaitSemaphores = &presentSemaphore;
    present.swapchainCount = 1;
    present.pSwapchains = &swapchain_;
    present.pImageIndices = &imageIndex;
    result = vkQueuePresentKHR(graphicsQueue_, &present);
    if (result != VK_SUCCESS) requestRecoveryLocked(result);
    else if (acquire == VK_SUBOPTIMAL_KHR) requestRecoveryLocked(acquire);
}

bool VkPassRenderer::isDrawable() {
    std::lock_guard<std::mutex> lock(mutex_);
    return recoveryResult_ == VK_SUCCESS && isReadyLocked();
}

// ─────────────────────────── lifecycle ───────────────────────────

void VkPassRenderer::noteWaitTimeoutLocked(VkResult recoveryResult) {
    const auto now = std::chrono::steady_clock::now();
    if (waitStallResult_ != recoveryResult) {
        waitStallResult_ = recoveryResult;
        waitStallStart_ = now;
    } else if (now - waitStallStart_ >= std::chrono::milliseconds(1500)) {
        LOGE("No Vulkan frame progress for 1.5 seconds");
        requestRecoveryLocked(recoveryResult, true);
    }
}

void VkPassRenderer::requestRecoveryLocked(VkResult result, bool fromTimeout) {
    recoveryResult_ = result;
    recoveryTimedOut_ = fromTimeout;
    recoveryAttempts_ = 0;
    waitStallResult_ = VK_SUCCESS;
    nextRecoveryAttempt_ = {};
    if (result != VK_SUBOPTIMAL_KHR && result != VK_ERROR_OUT_OF_DATE_KHR) {
        LOGE("Vulkan frame failed: %d; scheduling recovery", result);
    }
}

void VkPassRenderer::recoverFrameLoopLocked() {
    const auto now = std::chrono::steady_clock::now();
    if (window_ == nullptr || now < nextRecoveryAttempt_) return;

    const VkResult result = recoveryResult_;
    const bool timedOut = recoveryTimedOut_;
    // A timed-out fence or lost device may never answer an unbounded device wait.
    const bool skipWait = timedOut || result == VK_ERROR_DEVICE_LOST || result == VK_TIMEOUT;
    bool deviceReady = false;
    if (!skipWait && device_ != VK_NULL_HANDLE) {
        deviceReady = vkDeviceWaitIdle(device_) == VK_SUCCESS;
    }
    const bool swapchainIssue =
            result == VK_SUBOPTIMAL_KHR || result == VK_ERROR_OUT_OF_DATE_KHR;
    bool recovered = false;
    if (swapchainIssue && device_ != VK_NULL_HANDLE && (deviceReady || timedOut)) {
        destroySwapchainResourcesLocked(!timedOut);
        recovered = createSwapchainResourcesLocked(!timedOut);
    } else if (deviceReady) {
        // An acquired image may have left this semaphore signaled and the fence unsignaled.
        if (imageAvailableSemaphore_ != VK_NULL_HANDLE) {
            vkDestroySemaphore(device_, imageAvailableSemaphore_, nullptr);
        }
        imageAvailableSemaphore_ = VK_NULL_HANDLE;
        VkSemaphoreCreateInfo info{};
        info.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
        if (vkCreateSemaphore(device_, &info, nullptr, &imageAvailableSemaphore_) == VK_SUCCESS) {
            recreateInFlightFenceLocked();
            if (inFlightFence_ != VK_NULL_HANDLE) {
                if (result == VK_ERROR_SURFACE_LOST_KHR) {
                    recovered = createOrUpdateSurfaceLocked(window_, width_, height_);
                } else {
                    destroySwapchainResourcesLocked();
                    recovered = createSwapchainResourcesLocked();
                }
            }
        }
    } else {
        releaseDeviceResourcesLocked(false);
        recovered = createInstanceLocked("VkPass")
                && createOrUpdateSurfaceLocked(window_, width_, height_)
                && imageAvailableSemaphore_ != VK_NULL_HANDLE
                && inFlightFence_ != VK_NULL_HANDLE;
    }

    if (recovered) {
        recoveryResult_ = VK_SUCCESS;
        recoveryTimedOut_ = false;
        recoveryAttempts_ = 0;
        nextRecoveryAttempt_ = {};
    } else {
        destroySwapchainResourcesLocked(false);
        // Escalate an unsuccessful surface/swapchain rebuild to a fresh device.
        recoveryResult_ = VK_ERROR_DEVICE_LOST;
        recoveryTimedOut_ = false;
        ++recoveryAttempts_;
        const uint32_t shift = std::min<uint32_t>(recoveryAttempts_ - 1, 5);
        const uint32_t delayMs = std::min<uint32_t>(250u << shift, 5000u);
        nextRecoveryAttempt_ = now + std::chrono::milliseconds(delayMs);
    }
}

bool VkPassRenderer::createOrUpdateSurface(JNIEnv* env, jobject surface,
                                           int width, int height) {
    if (env == nullptr || surface == nullptr) return false;
    std::lock_guard<std::mutex> lock(mutex_);
    width_ = width;
    height_ = height;

    if (!createInstanceLocked("VkPass")) return false;
    ANativeWindow* window = ANativeWindow_fromSurface(env, surface);
    if (window == nullptr) return false;
    if (window_ != nullptr) ANativeWindow_release(window_);
    window_ = window;

    if (recoveryResult_ != VK_SUCCESS) {
        if (recoveryResult_ != VK_ERROR_DEVICE_LOST && recoveryResult_ != VK_TIMEOUT) {
            recoveryResult_ = VK_ERROR_SURFACE_LOST_KHR;
        }
        nextRecoveryAttempt_ = {};
        recoveryAttempts_ = 0;
        // The render thread owns recovery, which can wait on the device.
        return true;
    }
    waitStallResult_ = VK_SUCCESS;
    if (!createOrUpdateSurfaceLocked(window_, width, height)) {
        destroySwapchainResourcesLocked();
        requestRecoveryLocked(VK_ERROR_DEVICE_LOST);
        return true;
    }
    uploadPendingTexturesLocked(true);
    refreshDescriptorsLocked();
    return true;
}

void VkPassRenderer::onSurfaceDestroyed() {
    std::lock_guard<std::mutex> lock(mutex_);
    waitStallResult_ = VK_SUCCESS;
    if (recoveryResult_ != VK_SUCCESS) {
        const bool skipWait = recoveryTimedOut_ || recoveryResult_ == VK_ERROR_DEVICE_LOST
                || recoveryResult_ == VK_TIMEOUT;
        releaseDeviceResourcesLocked(!skipWait);
        recoveryResult_ = VK_SUCCESS;
        recoveryTimedOut_ = false;
        recoveryAttempts_ = 0;
        nextRecoveryAttempt_ = {};
    } else {
        destroySurfaceLocked();
    }
    if (window_ != nullptr) {
        ANativeWindow_release(window_);
        window_ = nullptr;
    }
}

void VkPassRenderer::releaseDeviceResourcesLocked(bool waitIdle) {
    if (device_ != VK_NULL_HANDLE) {
        destroySurfaceLocked(waitIdle);
        for (auto& entry : buffers_) destroyBufferLocked(entry.second);
        if (descriptorPool_ != VK_NULL_HANDLE) {
            vkDestroyDescriptorPool(device_, descriptorPool_, nullptr);
            descriptorPool_ = VK_NULL_HANDLE;
        }
        if (descriptorSetLayout_ != VK_NULL_HANDLE) {
            vkDestroyDescriptorSetLayout(device_, descriptorSetLayout_, nullptr);
            descriptorSetLayout_ = VK_NULL_HANDLE;
        }
    }
    destroyDeviceLocked(waitIdle);
    // Device creation can fail after the instance and surface have been created.
    if (instance_ != VK_NULL_HANDLE) {
        destroySurfaceLocked(waitIdle);
        vkDestroyInstance(instance_, nullptr);
        instance_ = VK_NULL_HANDLE;
        physicalDevice_ = VK_NULL_HANDLE;
    }
}

void VkPassRenderer::destroy() {
    std::lock_guard<std::mutex> lock(mutex_);
    const bool skipWait = recoveryResult_ != VK_SUCCESS
            && (recoveryTimedOut_ || recoveryResult_ == VK_ERROR_DEVICE_LOST
                || recoveryResult_ == VK_TIMEOUT);
    releaseDeviceResourcesLocked(!skipWait);
    if (window_ != nullptr) {
        ANativeWindow_release(window_);
        window_ = nullptr;
    }
}

// ─────────────────────────── JNI ───────────────────────────

static jlong JNICALL nCreate(JNIEnv*, jclass) {
    return reinterpret_cast<jlong>(new VkPassRenderer());
}

static void JNICALL nDestroy(JNIEnv*, jclass, jlong handle) {
    if (auto* renderer = asRenderer(handle)) {
        renderer->destroy();
        delete renderer;
    }
}

static void JNICALL nRegisterShader(
        JNIEnv* env, jclass, jlong handle, jstring path, jbyteArray shader) {
    auto* renderer = asRenderer(handle);
    if (renderer == nullptr || path == nullptr || shader == nullptr) return;

    const std::string name = jstringToStd(env, path);
    if (env->ExceptionCheck()) return;
    const jsize size = env->GetArrayLength(shader);
    constexpr jsize wordBytes = sizeof(uint32_t);
    constexpr jsize headerBytes = 5 * wordBytes;
    if (size < headerBytes || size % wordBytes != 0) {
        LOGE("Invalid SPIR-V size for %s: %d", name.c_str(), size);
        return;
    }
    std::vector<uint32_t> code(size / wordBytes);
    env->GetByteArrayRegion(shader, 0, size, reinterpret_cast<jbyte*>(code.data()));
    if (env->ExceptionCheck()) return;
    renderer->registerShader(name, std::move(code));
}

static void JNICALL nSetClearColor(
        JNIEnv*, jclass, jlong handle, jfloat r, jfloat g, jfloat b, jfloat a) {
    if (auto* renderer = asRenderer(handle)) renderer->setClearColor(r, g, b, a);
}

static jint JNICALL nAddPass(
        JNIEnv* env, jclass, jlong handle,
        jstring vs, jstring fs, jintArray attribSizes, jint stride, jint primitive,
        jboolean blend, jint srcColor, jint dstColor, jint srcAlpha, jint dstAlpha,
        jint pushBytes, jstring bufferName, jint vertexCount, jboolean clear,
        jboolean depthTest, jboolean depthWrite) {
    auto* renderer = asRenderer(handle);
    if (renderer == nullptr) return -1;

    VkPassDesc desc;
    desc.vsPath = jstringToStd(env, vs);
    desc.fsPath = jstringToStd(env, fs);
    desc.strideBytes = static_cast<uint32_t>(stride);
    desc.primitive = static_cast<uint32_t>(primitive);
    desc.triangleStrip = primitive == 0;
    desc.blendEnable = blend == JNI_TRUE;
    desc.srcColor = static_cast<uint32_t>(srcColor);
    desc.dstColor = static_cast<uint32_t>(dstColor);
    desc.srcAlpha = static_cast<uint32_t>(srcAlpha);
    desc.dstAlpha = static_cast<uint32_t>(dstAlpha);
    desc.pushConstantBytes = static_cast<uint32_t>(pushBytes);
    desc.bufferName = jstringToStd(env, bufferName);
    desc.vertexCount = static_cast<uint32_t>(vertexCount);
    desc.clear = clear == JNI_TRUE;
    desc.depthTest = depthTest == JNI_TRUE;
    desc.depthWrite = depthWrite == JNI_TRUE;

    if (attribSizes != nullptr) {
        const jsize count = env->GetArrayLength(attribSizes);
        jint* values = env->GetIntArrayElements(attribSizes, nullptr);
        for (jsize i = 0; i < count; ++i) {
            desc.attribSizes.push_back(static_cast<uint32_t>(values[i]));
        }
        env->ReleaseIntArrayElements(attribSizes, values, JNI_ABORT);
    }
    return renderer->addPass(std::move(desc));
}

static void JNICALL nCreateBuffer(
        JNIEnv* env, jclass, jlong handle, jstring name, jint stride, jint capacity,
        jboolean dynamic) {
    if (auto* renderer = asRenderer(handle)) {
        renderer->createBuffer(
                jstringToStd(env, name), static_cast<uint32_t>(stride),
                static_cast<uint32_t>(capacity), dynamic == JNI_TRUE);
    }
}

static void JNICALL nCreateDataBuffer(
        JNIEnv* env, jclass, jlong handle, jstring name, jint stride, jint capacity,
        jboolean indices) {
    auto* renderer = asRenderer(handle);
    if (renderer == nullptr || stride <= 0 || capacity <= 0) return;
    renderer->createBuffer(jstringToStd(env, name), static_cast<uint32_t>(stride),
            static_cast<uint32_t>(capacity), true,
            indices == JNI_TRUE ? VK_BUFFER_USAGE_INDEX_BUFFER_BIT : VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT);
}

static void JNICALL nBindBuffers(
        JNIEnv* env, jclass, jlong handle, jint passIndex, jstring indexBuffer,
        jstring uniformBuffer) {
    if (auto* renderer = asRenderer(handle)) {
        renderer->bindBuffers(passIndex, jstringToStd(env, indexBuffer), jstringToStd(env, uniformBuffer));
    }
}

static void JNICALL nCreateRenderTarget(
        JNIEnv* env, jclass, jlong handle, jstring name, jfloat scale) {
    auto* renderer = asRenderer(handle);
    if (renderer != nullptr && scale > 0.0f && scale <= 1.0f) {
        renderer->createRenderTarget(jstringToStd(env, name), scale);
    }
}

static void JNICALL nConfigurePostProcess(
        JNIEnv* env, jclass, jlong handle, jint index, jstring target) {
    if (auto* renderer = asRenderer(handle)) {
        renderer->configurePostProcess(index, jstringToStd(env, target));
    }
}

static jboolean JNICALL nSetPostProcessing(
        JNIEnv* env, jclass, jlong handle, jstring scene, jboolean enabled) {
    auto* renderer = asRenderer(handle);
    return renderer != nullptr && renderer->setPostProcessing(jstringToStd(env, scene), enabled)
            ? JNI_TRUE : JNI_FALSE;
}

static void JNICALL nBeginDraws(JNIEnv*, jclass, jlong handle) {
    if (auto* renderer = asRenderer(handle)) renderer->beginDraws();
}

static void JNICALL nQueueDraw(
        JNIEnv* env, jclass, jlong handle, jint pass, jint first, jint count, jfloatArray push) {
    auto* renderer = asRenderer(handle);
    if (renderer == nullptr || first < 0 || count <= 0) return;
    std::array<float, 32> constants{};
    const jsize length = push == nullptr ? 0
            : std::min<jsize>(env->GetArrayLength(push), constants.size());
    if (length != 0) env->GetFloatArrayRegion(push, 0, length, constants.data());
    renderer->queueDraw(pass, first, count, constants.data(), length);
}

static void JNICALL nCreateTexture(JNIEnv* env, jclass, jlong handle, jstring name) {
    if (auto* renderer = asRenderer(handle)) {
        renderer->createTexture(jstringToStd(env, name));
    }
}

static void JNICALL nSetTextureSampler(
        JNIEnv* env, jclass, jlong handle, jstring name, jint minFilter, jint magFilter,
        jint addressMode) {
    if (auto* renderer = asRenderer(handle)) {
        renderer->setTextureSampler(
                jstringToStd(env, name), static_cast<uint32_t>(minFilter),
                static_cast<uint32_t>(magFilter), static_cast<uint32_t>(addressMode));
    }
}

static void JNICALL nBindTexture(
        JNIEnv* env, jclass, jlong handle, jint passIndex, jint binding, jstring name) {
    if (auto* renderer = asRenderer(handle)) {
        renderer->bindTexture(
                passIndex, static_cast<uint32_t>(binding), jstringToStd(env, name));
    }
}

static void JNICALL nSetTexture(
        JNIEnv* env, jclass, jlong handle, jstring name, jintArray pixels,
        jint width, jint height) {
    auto* renderer = asRenderer(handle);
    if (renderer == nullptr || pixels == nullptr || width <= 0 || height <= 0) return;
    const jsize count = env->GetArrayLength(pixels);
    if (count < width * height) return;
    jint* data = env->GetIntArrayElements(pixels, nullptr);
    if (data == nullptr) return;
    renderer->setTexturePixels(
            jstringToStd(env, name), data,
            static_cast<uint32_t>(width), static_cast<uint32_t>(height));
    env->ReleaseIntArrayElements(pixels, data, JNI_ABORT);
}

static void JNICALL nSetTextureBytes(JNIEnv* env, jclass, jlong handle, jstring name,
        jbyteArray pixels, jint width, jint height, jboolean astc) {
    auto* renderer = asRenderer(handle);
    if (renderer == nullptr || pixels == nullptr || width <= 0 || height <= 0) return;
    const size_t w = static_cast<size_t>(width);
    const size_t h = static_cast<size_t>(height);
    const size_t length = astc ? ((w + 3) / 4) * ((h + 3) / 4) * 16 : w * h;
    if (length != static_cast<size_t>(env->GetArrayLength(pixels))) return;
    jbyte* data = env->GetByteArrayElements(pixels, nullptr);
    if (data == nullptr) return;
    renderer->setTextureBytes(jstringToStd(env, name), data, length, width, height,
            astc ? VK_FORMAT_ASTC_4x4_UNORM_BLOCK : VK_FORMAT_R8_UNORM);
    env->ReleaseByteArrayElements(pixels, data, JNI_ABORT);
}

static jboolean JNICALL nHasTexture(JNIEnv* env, jclass, jlong handle, jstring name) {
    auto* renderer = asRenderer(handle);
    return renderer != nullptr && renderer->hasTexture(jstringToStd(env, name)) ? JNI_TRUE : JNI_FALSE;
}

static void JNICALL nUploadBuffer(
        JNIEnv* env, jclass, jlong handle, jstring name, jobject data, jint bytes) {
    auto* renderer = asRenderer(handle);
    if (renderer == nullptr || data == nullptr || bytes <= 0) return;
    void* address = env->GetDirectBufferAddress(data);
    jlong capacity = env->GetDirectBufferCapacity(data);
    if (address == nullptr || capacity <= 0) return;
    const size_t length = std::min(static_cast<size_t>(bytes), static_cast<size_t>(capacity));
    renderer->uploadBuffer(jstringToStd(env, name), address, length);
}

static void JNICALL nSetPushConstants(
        JNIEnv* env, jclass, jlong handle, jint passIndex, jfloatArray values) {
    auto* renderer = asRenderer(handle);
    if (renderer == nullptr || values == nullptr) return;
    const jsize count = env->GetArrayLength(values);
    jfloat* data = env->GetFloatArrayElements(values, nullptr);
    if (data == nullptr) return;
    renderer->setPushConstants(passIndex, data, static_cast<size_t>(count));
    env->ReleaseFloatArrayElements(values, data, JNI_ABORT);
}

static void JNICALL nSetVertexCount(
        JNIEnv*, jclass, jlong handle, jint passIndex, jint vertexCount) {
    if (auto* renderer = asRenderer(handle)) {
        renderer->setVertexCount(passIndex, static_cast<uint32_t>(vertexCount));
    }
}

static jboolean JNICALL nSurfaceCreated(
        JNIEnv* env, jclass, jlong handle, jobject surface, jint width, jint height) {
    auto* renderer = asRenderer(handle);
    if (renderer == nullptr) return JNI_FALSE;
    return renderer->createOrUpdateSurface(env, surface, width, height)
            ? JNI_TRUE : JNI_FALSE;
}

static void JNICALL nSurfaceDestroyed(JNIEnv*, jclass, jlong handle) {
    if (auto* renderer = asRenderer(handle)) renderer->onSurfaceDestroyed();
}

static void JNICALL nRenderFrame(JNIEnv*, jclass, jlong handle) {
    if (auto* renderer = asRenderer(handle)) renderer->drawFrame();
}

static jboolean JNICALL nIsDrawable(JNIEnv*, jclass, jlong handle) {
    auto* renderer = asRenderer(handle);
    return renderer != nullptr && renderer->isDrawable() ? JNI_TRUE : JNI_FALSE;
}

static jboolean JNICALL nIsSupported(JNIEnv*, jclass) {
    return vkIsVulkanSupported() ? JNI_TRUE : JNI_FALSE;
}

static const JNINativeMethod kMethods[] = {
    {"nCreate", "()J", reinterpret_cast<void*>(nCreate)},
    {"nDestroy", "(J)V", reinterpret_cast<void*>(nDestroy)},
    {"nRegisterShader", "(JLjava/lang/String;[B)V", reinterpret_cast<void*>(nRegisterShader)},
    {"nSetClearColor", "(JFFFF)V", reinterpret_cast<void*>(nSetClearColor)},
    {"nAddPass",
     "(JLjava/lang/String;Ljava/lang/String;[IIIZIIIIILjava/lang/String;IZZZ)I",
     reinterpret_cast<void*>(nAddPass)},
    {"nCreateBuffer", "(JLjava/lang/String;IIZ)V", reinterpret_cast<void*>(nCreateBuffer)},
    {"nCreateDataBuffer", "(JLjava/lang/String;IIZ)V", reinterpret_cast<void*>(nCreateDataBuffer)},
    {"nBindBuffers", "(JILjava/lang/String;Ljava/lang/String;)V", reinterpret_cast<void*>(nBindBuffers)},
    {"nCreateRenderTarget", "(JLjava/lang/String;F)V", reinterpret_cast<void*>(nCreateRenderTarget)},
    {"nConfigurePostProcess", "(JILjava/lang/String;)V", reinterpret_cast<void*>(nConfigurePostProcess)},
    {"nSetPostProcessing", "(JLjava/lang/String;Z)Z", reinterpret_cast<void*>(nSetPostProcessing)},
    {"nBeginDraws", "(J)V", reinterpret_cast<void*>(nBeginDraws)},
    {"nQueueDraw", "(JIII[F)V", reinterpret_cast<void*>(nQueueDraw)},
    {"nCreateTexture", "(JLjava/lang/String;)V", reinterpret_cast<void*>(nCreateTexture)},
    {"nSetTextureSampler", "(JLjava/lang/String;III)V",
     reinterpret_cast<void*>(nSetTextureSampler)},
    {"nBindTexture", "(JIILjava/lang/String;)V", reinterpret_cast<void*>(nBindTexture)},
    {"nSetTexture", "(JLjava/lang/String;[III)V", reinterpret_cast<void*>(nSetTexture)},
    {"nSetTextureBytes", "(JLjava/lang/String;[BIIZ)V", reinterpret_cast<void*>(nSetTextureBytes)},
    {"nHasTexture", "(JLjava/lang/String;)Z", reinterpret_cast<void*>(nHasTexture)},
    {"nUploadBuffer", "(JLjava/lang/String;Ljava/nio/ByteBuffer;I)V",
     reinterpret_cast<void*>(nUploadBuffer)},
    {"nSetPushConstants", "(JI[F)V", reinterpret_cast<void*>(nSetPushConstants)},
    {"nSetVertexCount", "(JII)V", reinterpret_cast<void*>(nSetVertexCount)},
    {"nSurfaceCreated", "(JLandroid/view/Surface;II)Z",
     reinterpret_cast<void*>(nSurfaceCreated)},
    {"nSurfaceChanged", "(JLandroid/view/Surface;II)Z",
     reinterpret_cast<void*>(nSurfaceCreated)},
    {"nSurfaceDestroyed", "(J)V", reinterpret_cast<void*>(nSurfaceDestroyed)},
    {"nRenderFrame", "(J)V", reinterpret_cast<void*>(nRenderFrame)},
    {"nIsDrawable", "(J)Z", reinterpret_cast<void*>(nIsDrawable)},
    {"nIsSupported", "()Z", reinterpret_cast<void*>(nIsSupported)},
};

bool registerPassVk(JNIEnv* env) {
    jclass cls = env->FindClass("com/reandroid/plugin/VkPassNative");
    if (cls == nullptr) return false;
    const int count = sizeof(kMethods) / sizeof(kMethods[0]);
    return env->RegisterNatives(cls, kMethods, count) == JNI_OK;
}
