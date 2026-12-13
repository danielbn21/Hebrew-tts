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
