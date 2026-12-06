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
