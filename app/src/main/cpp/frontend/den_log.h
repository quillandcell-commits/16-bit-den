// 16-Bit Den - logging that works on Android (logcat) and on a desktop (stderr, for host tests).
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 (see LICENSE).
#pragma once

#if defined(__ANDROID__)
#include <android/log.h>
#define DEN_LOG_TAG "16BitDen"
#if defined(NDEBUG)
// Release builds: only warnings and errors reach logcat (no paths or game names in logs).
#define DEN_LOGD(...) ((void)0)
#define DEN_LOGI(...) ((void)0)
#else
#define DEN_LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, DEN_LOG_TAG, __VA_ARGS__)
#define DEN_LOGI(...) __android_log_print(ANDROID_LOG_INFO, DEN_LOG_TAG, __VA_ARGS__)
#endif
#define DEN_LOGW(...) __android_log_print(ANDROID_LOG_WARN, DEN_LOG_TAG, __VA_ARGS__)
#define DEN_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, DEN_LOG_TAG, __VA_ARGS__)
#else
#include <cstdio>
#define DEN_LOG_PRINT(lvl, ...) (std::fprintf(stderr, "[%s] ", lvl), std::fprintf(stderr, __VA_ARGS__), std::fprintf(stderr, "\n"))
#define DEN_LOGD(...) ((void)0)
#define DEN_LOGI(...) DEN_LOG_PRINT("I", __VA_ARGS__)
#define DEN_LOGW(...) DEN_LOG_PRINT("W", __VA_ARGS__)
#define DEN_LOGE(...) DEN_LOG_PRINT("E", __VA_ARGS__)
#endif
