cmake_minimum_required(VERSION 3.22.1)
project("vaani_nmt" LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Prebuilt CTranslate2 + SentencePiece for arm64-v8a can be placed under:
#   app/src/main/cpp/third_party/ctranslate2/include
#   app/src/main/jniLibs/arm64-v8a/libctranslate2.so
set(CT2_INCLUDE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/ctranslate2/include")
set(SP_INCLUDE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/sentencepiece/include")
set(SP_LIB "${CMAKE_CURRENT_SOURCE_DIR}/third_party/sentencepiece/lib/libsentencepiece.a")
set(JNI_LIBS_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}")

add_library(vaani_nmt SHARED nmt_jni.cpp)

if(EXISTS "${CT2_INCLUDE_DIR}/ctranslate2/translator.h" AND EXISTS "${JNI_LIBS_DIR}/libctranslate2.so" AND EXISTS "${SP_LIB}")
    target_compile_definitions(vaani_nmt PRIVATE HAVE_CTRANSLATE2=1)
    target_include_directories(vaani_nmt PRIVATE "${CT2_INCLUDE_DIR}" "${SP_INCLUDE_DIR}")
    target_link_libraries(vaani_nmt
        "${JNI_LIBS_DIR}/libctranslate2.so"
        "${SP_LIB}"
        c++_shared
        log
        android
    )
else()
    message(STATUS "CTranslate2 prebuilt headers/libs not found; building stub vaani_nmt.")
    target_link_libraries(vaani_nmt c++_shared log android)
endif()
