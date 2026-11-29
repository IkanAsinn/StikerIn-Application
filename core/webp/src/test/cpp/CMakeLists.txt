# Host build of the portable encoder, so it is tested on the build machine (CI step
# "Native tests"). The Android JNI wrapper is not part of this build.
cmake_minimum_required(VERSION 3.22)
project(stikerin_webp_test C)

set(WEBP_BUILD_ANIM_UTILS OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_CWEBP OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_DWEBP OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_GIF2WEBP OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_IMG2WEBP OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_VWEBP OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_WEBPINFO OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_WEBPMUX OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_EXTRAS OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_LIBWEBPMUX ON CACHE BOOL "" FORCE)
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../libwebp libwebp EXCLUDE_FROM_ALL)

enable_testing()
add_executable(anim_encoder_test anim_encoder_test.c ../../main/cpp/anim_encoder.c)
target_include_directories(anim_encoder_test PRIVATE ../../main/cpp)
target_link_libraries(anim_encoder_test PRIVATE libwebpmux webpdemux webp)
add_test(NAME anim_encoder_test COMMAND anim_encoder_test)
