LOCAL_PATH := $(call my-dir)

# Vulkan 壁纸共用一个 pass 渲染器。
include $(CLEAR_VARS)
LOCAL_MODULE := rebornvk
LOCAL_SRC_FILES := \
    jni_bridge.cpp \
    vk_pass_renderer.cpp
LOCAL_CPPFLAGS := -std=c++17
LOCAL_LDLIBS := -landroid -llog -lvulkan
include $(BUILD_SHARED_LIBRARY)
