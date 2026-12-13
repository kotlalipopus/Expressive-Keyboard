LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := materialboard_quickjs
LOCAL_SRC_FILES := plugin_quickjs.c quickjs/quickjs.c quickjs/cutils.c quickjs/dtoa.c \
    quickjs/libregexp.c quickjs/libunicode.c
LOCAL_CFLAGS := -D_GNU_SOURCE -DCONFIG_VERSION=\"2026-06-04\" -fvisibility=hidden
LOCAL_LDLIBS := -lm
include $(BUILD_SHARED_LIBRARY)

include $(CLEAR_VARS)
LOCAL_MODULE := materialboard_swipe
LOCAL_SRC_FILES := neural_swipe_jni.cpp swipekb/swipe_net.cpp swipekb/swipe_layout.cpp
LOCAL_C_INCLUDES := $(LOCAL_PATH)
LOCAL_CPPFLAGS := -std=c++17 -O3 -ffast-math -fvisibility=hidden
LOCAL_LDLIBS := -lm
include $(BUILD_SHARED_LIBRARY)
