cmake_minimum_required(VERSION 3.18.1)
project(hakarian)

# ONNX Runtime נבנה ב-CI ומועתק לכאן (ort/include, ort/lib/<abi>)
set(ORT_DIR ${CMAKE_CURRENT_SOURCE_DIR}/ort)

add_library(onnxruntime SHARED IMPORTED)
set_target_properties(onnxruntime PROPERTIES
        IMPORTED_LOCATION ${ORT_DIR}/lib/${ANDROID_ABI}/libonnxruntime.so)

add_library(hakarian SHARED hakarian_jni.cpp asr_jni.cpp)
target_include_directories(hakarian PRIVATE ${ORT_DIR}/include)
target_link_libraries(hakarian onnxruntime log)

# ספריות 64 ביט: עמודי 16KB (אנדרואיד 15 ומעלה, דרישת גוגל פליי). NDK r25c עדיין מיישר ל-4KB כברירת מחדל.
# 32 ביט (המכשיר, אנדרואיד 4.4) נשאר בלי שינוי.
if(ANDROID_ABI STREQUAL "arm64-v8a" OR ANDROID_ABI STREQUAL "x86_64")
    target_link_options(hakarian PRIVATE "-Wl,-z,max-page-size=16384")
endif()
