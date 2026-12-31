cmake_minimum_required(VERSION 3.18)
project(espeakjni C CXX)

set(ES ${CMAKE_CURRENT_SOURCE_DIR}/espeak-ng)

# eSpeak NG (GPL-3.0) built as a static library; only the phonemizer is used, no audio output.
add_library(espeak-ng STATIC
    ${ES}/src/common.c ${ES}/src/mnemonics.c ${ES}/src/error.c ${ES}/src/ieee80.c
    ${ES}/src/compiledata.c ${ES}/src/compiledict.c ${ES}/src/dictionary.c ${ES}/src/encoding.c
    ${ES}/src/intonation.c ${ES}/src/langopts.c ${ES}/src/numbers.c ${ES}/src/phoneme.c
    ${ES}/src/phonemelist.c ${ES}/src/readclause.c ${ES}/src/setlengths.c ${ES}/src/soundicon.c
    ${ES}/src/spect.c ${ES}/src/ssml.c ${ES}/src/synthdata.c ${ES}/src/synthesize.c
    ${ES}/src/tr_languages.c ${ES}/src/translate.c ${ES}/src/translateword.c ${ES}/src/voices.c
    ${ES}/src/wavegen.c ${ES}/src/speech.c ${ES}/src/espeak_api.c
    ${ES}/ucd/src/case.c ${ES}/ucd/src/categories.c ${ES}/ucd/src/ctype.c
    ${ES}/ucd/src/proplist.c ${ES}/ucd/src/scripts.c ${ES}/ucd/src/tostring.c
)
target_include_directories(espeak-ng PUBLIC
    ${ES}/src ${ES}/include ${ES}/include/espeak-ng ${ES}/include/espeak ${ES}/ucd/src/include)
target_compile_definitions(espeak-ng PRIVATE LIBESPEAK_NG_EXPORT=1 "PATH_ESPEAK_DATA=\"/nonexistent\"")
target_compile_options(espeak-ng PRIVATE -fPIC -w -fwrapv)
set_target_properties(espeak-ng PROPERTIES POSITION_INDEPENDENT_CODE ON)

add_library(espeakjni SHARED espeak_jni.cpp)
target_link_libraries(espeakjni espeak-ng log m)
# Android 15+ devices use 16 KB memory pages
target_link_options(espeakjni PRIVATE -Wl,-z,max-page-size=16384)

# ---------------------------------------------------------------- LFM3-Audio (llama.cpp v0.8.0)
# Downloaded at configure time, so the build needs internet.
include(FetchContent)
set(BUILD_SHARED_LIBS OFF)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(LLAMA_BUILD_COMMON OFF)
set(LLAMA_BUILD_TESTS OFF)
set(LLAMA_BUILD_TOOLS OFF)
set(LLAMA_BUILD_EXAMPLES OFF)
set(LLAMA_BUILD_SERVER OFF)
set(LLAMA_BUILD_APP OFF)
set(LLAMA_BUILD_MTMD ON)
set(MTMD_VIDEO OFF)
set(LLAMA_OPENSSL OFF)
set(GGML_NATIVE OFF)
set(GGML_OPENMP OFF)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    # Needs a 2018-or-newer CPU; the app checks before loading this library (Lfm3.supported).
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
endif()
# A debug APK would otherwise compile the model code without optimisation (far too slow).
add_compile_options(-O3 -DNDEBUG)
FetchContent_Declare(llamacpp
    URL https://github.com/ggml-org/llama.cpp/archive/8642541b255bfb5dc39cd351a178be09013a55d6.tar.gz)
FetchContent_MakeAvailable(llamacpp)

add_library(lfmjni SHARED lfm_jni.cpp)
target_link_libraries(lfmjni mtmd llama ggml log)
target_link_options(lfmjni PRIVATE -Wl,-z,max-page-size=16384)
